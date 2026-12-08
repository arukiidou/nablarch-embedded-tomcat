# distroless で動かすサンプル（Jib 版 / Dockerfile 版 / compose）

提示された server.xml / web.xml をビルド時に Java へ変換し、`gcr.io/distroless/java21-debian12:nonroot` をベースにしたイメージを作ります。
作り方は2通りあり、どちらも同じ内容のイメージになります。

| | Jib 版 | Dockerfile 版 |
| --- | --- | --- |
| ビルド | `mvn package jib:dockerBuild`（Docker デーモンが無い環境では `jib:buildTar`） | `docker build -f examples/distroless/Dockerfile ../..`、または `docker compose build` |
| Maven / JDK | ホストに必要 | 不要（ビルドステージの `maven:3.9-eclipse-temurin-21` で行う） |
| アプリの配置 | `/app/classes`、`/app/resources`、`/app/libs` | `/app/classes`（リソースを含む）、`/app/libs` |
| 実行ユーザー | 65532（nonroot。ベースイメージを引き継ぐ） | 65532（`USER 65532:65532` を明示） |
| JVM オプション | `jvmFlags` に指定 | `ENTRYPOINT` に同じものを指定 |

## アプリの構成（RESTful ウェブサービス + Bean Validation）

`rest-boot.xml` は、Nablarch 公式の nablarch-example-rest の `rest-component-configuration.xml` から、DB・セッション・マルチパートを除いた最小構成です。

| パス | 内容 |
| --- | --- |
| `GET /hello` | `nablarch:GET /hello` を返す（起動確認） |
| `GET /slow` | 1.5 秒かけて応答する（グレースフルシャットダウンの確認用） |
| `POST /users` | JSON の `UserForm` を `@Valid` で検証する。正しければ 200 で入力を返し、エラーなら 400 で `{"errors":[{"field":...,"message":...}]}` を返す |

```
curl -X POST -H 'Content-Type: application/json' -d '{"name":"12345678901","email":"bad"}' localhost:8080/users
# 400 {"errors":[{"field":"email","message":"メールアドレスの形式で入力してください。"},{"field":"name","message":"10文字以内で入力してください。"}]}
```

| 部品 | 役割 |
| --- | --- |
| `PathOptionsProviderRoutesMapping` + `JaxRsPathOptionsProvider` | `com.example.app.action` の `@Path` からルーティングを作る（公式例と同じ） |
| `EmbeddedJaxRsHandlerListFactory` | 組み込み Tomcat には Jersey が無いため、`JerseyJaxRsHandlerListFactory` の代わりに作ったもの。`BodyConvertHandler`（`Jackson2BodyConverter`）と `JaxRsBeanValidationHandler` だけを組む。XML・form-urlencoded・multipart のコンバータは入れていない |
| `JaxRsResponseHandler` + `JsonErrorResponseBuilder` | バリデーションエラー（`ApplicationException`）を 400 と JSON のメッセージ一覧にする |
| `UserForm` | Nablarch のバリデータ（`@Required`、`@Length`）と標準の `@Email` を使う |
| `messages.properties` | エラーメッセージ。既定の `NablarchMessageInterpolator` がメッセージ管理（既定のパスは `classpath:messages.properties`）から読む |

Bean Validation の依存は次のとおりです。

| 依存 | 理由 |
| --- | --- |
| `nablarch-core-validation-ee`、`nablarch-core-message` | Nablarch の Bean Validation とメッセージ管理（公式ドキュメントのモジュール一覧どおり） |
| `org.hibernate.validator:hibernate-validator:8.0.6.Final`（runtime） | Jakarta Bean Validation 3.0 の実装 |
| `org.apache.tomcat.embed:tomcat-embed-el:10.1.62`（nablarch-embedded-tomcat から推移的に入る。サンプルの pom には書いていない） | **組み込み Tomcat で必要になる追加分。** Hibernate Validator は起動時に EL を初期化するので、無いと最初のバリデーションで `HV000183: Unable to initialize 'jakarta.el.ExpressionFactory'` になる（この環境で確認）。スタンドアロン Tomcat では `lib/` に EL が入っているが、`tomcat-embed-core` には無い。Tomcat 本体とバージョンを揃える |

## ビルドの流れ（両版共通の Maven 部分）

| フェーズ | プラグイン | 内容 |
| --- | --- | --- |
| generate-sources | exec-maven-plugin 3.8.0 | `TomcatXml2Java` を別 JVM で実行し、`src/main/tomcat/server.xml` と `src/main/webapp/WEB-INF/web.xml` から `ServerXml.java` / `WebXml.java` を `target/generated-sources/tomcat` に生成 |
| generate-sources | build-helper-maven-plugin 3.9.0 | 生成先をソースルートに追加 |
| package | maven-dependency-plugin 3.11.0 | 実行時の依存 jar を `target/libs` に集める（Dockerfile 版で使う） |
| （手動実行） | jib-maven-plugin 3.5.3 | Jib 版のイメージを作る |

`Main` は `EmbeddedTomcat.run` を呼ぶだけです。グレースフルシャットダウンの待ち時間は環境変数 `SHUTDOWN_TIMEOUT_SECONDS`（既定 20 秒）で変えられます。`docker stop -t`、compose の `stop_grace_period`、k8s の `terminationGracePeriodSeconds` より短くしてください。

JVM オプションは両版で同じです。

- `-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager`: JDK 既定のログマネージャのままだと、SIGTERM 後のシャットダウンフック中に出すログ（グレースフルシャットダウンの開始・完了など）が出力されません
- `--add-opens=...`: スタンドアロン Tomcat の起動スクリプトが付けているものと同じです。無いと停止時にメモリリーク検出の WARNING が出ます

## compose で動かす

```
cd examples/distroless
docker compose up --build      # http://localhost:8080/hello
docker compose stop            # SIGTERM → グレースフルシャットダウン（stop_grace_period: 30s）
```

`compose.yml` では、ルートファイルシステムを読み取り専用（`read_only: true`）にし、`/tmp` だけを tmpfs にしています。Tomcat の一時ディレクトリ（catalina.base と docBase）は `/tmp` に作られます。distroless にはシェルも curl も無いため、healthcheck は定義していません。ホスト側のポートは `HOST_PORT` で変えられます。

## 検証手順（Docker がある環境）

```
cd examples/distroless
./verify-docker.sh jib          # Jib 版
./verify-docker.sh dockerfile   # Dockerfile 版
./verify-docker.sh compose      # compose（Dockerfile 版）
```

スクリプトは次を順に確かめ、どれかが失敗すると `NG:` とコンテナのログを出して終了します。

1. イメージを作り、User と ENTRYPOINT を表示する。読み取り専用ルートと `/tmp` の tmpfs で起動する
2. `GET /hello` が `nablarch:GET /hello` を返す（Nablarch のハンドラキューまで届いている）。`POST /users` が、正しい入力で 200、不正な入力で 400 と email・name のエラーを返す（Bean Validation が動いている）
3. 1.5 秒かかる `GET /slow` の処理中に SIGTERM を送る（`docker stop -t 30` または `docker compose stop`）。停止中の新しい接続が失敗するかも見る
4. `/slow` が 200 で返ること、SIGKILL（終了コード 137）で止まっていないこと、ログに `Commencing graceful shutdown` と `Graceful shutdown complete` が出ていることを確認する

## この環境で確認したこと

Docker デーモンを起動できない環境のため、`verify-docker.sh` と `docker build` / `docker compose` はまだ実行していません。代わりに次を確認しました。

- **Jib 版:** `mvn package jib:buildTar` でイメージが作れること。設定は User=65532、ENTRYPOINT は `java`＋上記の JVM オプション＋`-cp @/app/jib-classpath-file com.example.app.Main`。イメージのレイヤーを展開し、distroless に入っている Temurin 21.0.10 の JRE で、ENTRYPOINT と同じ引数で起動した
- **Dockerfile 版:** ビルドステージの `RUN` と同じ Maven コマンドを、`.dockerignore` を適用したのと同じファイル構成で実行し、`/app` と同じ配置を作れること。その配置を、Dockerfile の ENTRYPOINT と同じ引数で distroless の JRE から起動した
- **compose.yml:** YAML として読み込めること（Docker Compose での実行は未確認）
- 両版とも、起動後に次のことを確認した
    - `GET /hello` が `nablarch:GET /hello` を返す
    - `POST /users` が、正しい入力で 200、不正な入力で 400 と項目ごとのメッセージを返す（Bean Validation 追加後は、distroless の JRE で直接起動する方法で確認。Jib 版は `jib:buildTar` が通ることまで確認）
    - `/slow` の処理中に SIGTERM を送ると、`/slow` は 200 で最後まで返り、停止中の新しい接続は接続拒否になり、プロセスは `/slow` の完了後に終了する
    - ログに `Commencing graceful shutdown` と `Graceful shutdown complete` が出る

コンテナとしての隔離（nonroot、読み取り専用ルート、Docker のポート転送）を含めた確認は、`verify-docker.sh` で行ってください。
