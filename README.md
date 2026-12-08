# nablarch-embedded-tomcat（MVP）

> 方針の検討経緯は [docs/strategy.md](docs/strategy.md)（戦略ドキュメントの書き出し）を参照してください。戦略ドキュメントは MVP 実装前に書いたものです。server.xml を Tomcat 標準の `-generateCode` で変換する方針への変更は、その中の「変換ツール（webxml2java）設計」の節に追記しています。

Nablarch 6 のウェブアプリを、Spring Boot のような組み込み Tomcat で起動するための試作です。
`server.xml` と `web.xml` からビルド時に Java ソースを生成し、`EmbeddedTomcat` がそのコードで Tomcat を組み立てて起動します。

- Tomcat: `tomcat-embed-core` 10.1.62（Nablarch 6 の動作確認環境と同じ 10.1 系）
- Spring Boot は依存に入れていません。Spring Boot 3.5 系の実装は参考にしただけです
- WebSocket は対象外です。`tomcat-embed-websocket` は入れていません
- アノテーション API は spring-boot-starter-tomcat 3.5.x と同じく `jakarta.annotation-api` 2.1.1 に寄せ、`tomcat-annotations-api` は除外しています

## 仕組み

| 入力 | 生成方法 | 生成クラス |
| --- | --- | --- |
| `server.xml` | **Tomcat 標準の `Catalina -generateCode`** に任せる。このツールは生成前の範囲検査、Tomcat が警告ログだけで済ませる失敗の例外化、パッケージのディレクトリ展開だけを行う | `<package>.ServerXml`（`org.apache.catalina.startup.Catalina.ServerXml` を実装） |
| `web.xml` | Tomcat の `-generateCode` は web.xml を対象にしないため自作。ただし XML の解釈は Tomcat の `WebXmlParser` に任せ、`ServletContext` の標準 API 呼び出しを書き出す | `<package>.WebXml`（`com.example.tomcat.runtime.WebXmlInitializer` を実装） |

`EmbeddedTomcat` の起動処理は、スタンドアロン Tomcat（`Catalina#load`）と Spring Boot 3.5（`TomcatServletWebServerFactory#prepareContext`、`TomcatStarter`、`TomcatWebServer`）を参考にしています。

- `ServerXml` を実行して Server〜Host を組み立てる（JNDI 初期化は `Catalina#initNaming` をそのまま使う）
- default ホストに Context を1つ追加する。web.xml は読まず（`Tomcat.FixContextListener`）、`ServletContainerInitializer` 経由で `WebXml#onStartup` を呼ぶ
- スタンドアロンでは `conf/web.xml` が登録する default サーブレットと MIME 対応表を登録する（default サーブレットが無いと、フィルタだけをマップした URL が 404 になる）
- 起動後に、初期化中の例外・Context の起動失敗（`NablarchServletContextListener` の失敗を含む）・Connector の起動失敗を検査し、失敗したら停止・破棄して例外を投げる
- グレースフルシャットダウン（下記）

## グレースフルシャットダウン

Spring Boot 3.5 の `GracefulShutdown` と同じ手順です。`EmbeddedTomcat.run` は、SIGTERM などで動くシャットダウンフックと、shutdown ポートへの `SHUTDOWN` のどちらで止める場合もこれを通ります。

1. 全 Connector を pause し、サーバソケットを閉じる。新しい接続は拒否し、処理中の接続はそのまま処理を続ける
2. Context の非同期処理数とサーブレットの割り当て数が 0 になるまで、50ms 間隔で待つ。上限は `Options.shutdownTimeout` で、既定は 30 秒（Spring Boot の `spring.lifecycle.timeout-per-shutdown-phase` と同じ）。`Duration.ZERO` を指定すると待たない
3. Tomcat を停止・破棄する

実装上の注意が3つあります。

- **bindOnInit:** Tomcat は、start 時に bind したソケットだけを `closeServerSocketGraceful` で閉じます。そのため Spring Boot（`TomcatWebServer#disableBindOnInit`）と同じく、server.xml で明示されていない限り Connector の `bindOnInit` を false にしています。これが無いと、停止中も新しい接続が OS の backlog に受け付けられることをテストで確認しました
- **待つ対象:** Nablarch の `RepositoryBasedWebFrontController` はフィルタですが、フィルタチェーンの実行中もマッピング先の default サーブレットは割り当て中として数えられるので、処理中として検出できます（テストで確認）
- **ログ:** `-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager` を指定すると、`Catalina#start` と同じくシャットダウン中のログが失われないようにします。JDK 既定のログマネージャでは、SIGTERM 後のログが出力されないことを確認しました

## MVP の変換範囲

範囲外の要素・クラス・属性があると、生成は `UnsupportedConfigurationException` で失敗します（CLI は終了コード 2）。黙って捨てることはしません。

**server.xml**

| 要素 | 許すもの |
| --- | --- |
| `Server` | 属性は `StandardServer` に設定できるもの |
| `Listener` | `VersionLoggerListener`、`AprLifecycleListener`、`JreMemoryLeakPreventionListener`、`GlobalResourcesLifecycleListener`、`ThreadLocalLeakPreventionListener` |
| `GlobalNamingResources` | 空のみ |
| `Service` | 1つのみ |
| `Connector` | `protocol` は `HTTP/1.1` / `Http11NioProtocol` のみ。子要素（SSLHostConfig 等）は不可 |
| `Engine` | 1つのみ。子は `Host` のみ（Realm / Cluster / Valve は不可） |
| `Host` | 子は `Valve` のみ |
| `Valve` | `AccessLogValve` のみ |

属性は Tomcat が server.xml を読むときと同じ `IntrospectionUtils.setProperty` で設定できるものだけを許します（綴り間違いは失敗になります）。`${...}` のプロパティ置換は範囲外です。

**web.xml**

`context-param`、`listener`、`filter`（`init-param`、`async-supported`）、`filter-mapping`（`url-pattern`、`servlet-name`、`dispatcher`）、`display-name`、`description`。
`servlet`、`error-page`、`resource-ref`、`session-config` などは範囲外です。

## 使い方

```
mvn package
java -cp target/classes:<依存jar> com.example.tomcat.codegen.TomcatXml2Java \
    --server-xml src/main/tomcat/server.xml \
    --web-xml src/main/webapp/WEB-INF/web.xml \
    --package com.example.generated.tomcat \
    --output target/generated-sources/tomcat
```

アプリ側の main:

```java
public static void main(String[] args) throws Exception {
    EmbeddedTomcat.run(new ServerXml(), new WebXml(), EmbeddedTomcat.Options.defaults());
}
```

`run` は、server.xml の shutdown ポートへの `SHUTDOWN`、または SIGTERM などで動くシャットダウンフックまで待ってから停止します。
提示された server.xml / web.xml からの生成結果は [docs/generated-sample](docs/generated-sample) にあります。

Maven のビルドへの組み込み方（exec-maven-plugin と build-helper-maven-plugin）は [examples/distroless/pom.xml](examples/distroless/pom.xml) を参照してください（`mvn package` で動くことを確認済みです）。

## 検証したこと

`mvn test` で 17 件のテストがすべて通ります（JUnit 6.2.0-M1）。

| テスト | 内容 |
| --- | --- |
| `ServerXmlCodeGeneratorTest` | 提示された server.xml から生成したコードで組み立てた Server と、Tomcat が server.xml をそのまま読んで組み立てた Server を比べ、ポート、リスナーの順序、Connector、Engine、Host、AccessLogValve の設定が一致すること。範囲外の要素・クラス・プロトコル・属性・`${}` で失敗すること |
| `WebXmlCodeGeneratorTest` | 生成されるコード、filter-mapping の順序と dispatcher、範囲外要素（servlet、resource-ref 等）での失敗 |
| `GracefulShutdownTest` | 処理中のリクエストが最後まで処理されること、停止中の新しい接続が拒否されること、上限時間を過ぎたら待つのをやめること、処理中が無ければすぐ止まること |
| `EmbeddedTomcatE2ETest` | 本物の `NablarchServletContextListener` と `RepositoryBasedWebFrontController` を、生成コードで起動した Tomcat 上で動かし、HTTP リクエストが Nablarch のハンドラキューに届くこと。生成コードで起動した Context と、`WEB-INF/web.xml` を Tomcat に通常どおり読ませた Context で、登録内容が一致すること。Nablarch の初期化に失敗したら起動が失敗し、ポートが解放されること |

テストではポートの衝突を避けるため、生成コードを読み込んだ後にポートを差し替えています。別途、生成コードをそのまま使い、8080 番での応答、AccessLogValve の標準出力への出力（stdout がパイプの場合）、8005 番への `SHUTDOWN` による停止を手動で確認しました。

同値性テストで見つかった差分が1つあり、修正済みです。web.xml では `async-supported` を省略すると false になりますが（`ContextConfig` が false を設定する）、`ServletContext#addFilter` で登録したフィルタは未設定のままだと true として扱われます。そのため、生成コードでは `setAsyncSupported` を常に明示しています。

## コンテナ（distroless: Jib 版 / Dockerfile 版 / compose）

[examples/distroless](examples/distroless) に、ビルド時の生成からイメージ作成までを組み込んだサンプルがあります。Jib 版、同じ内容の Dockerfile 版、compose.yml、Docker での検証スクリプト `verify-docker.sh`（`jib` / `dockerfile` / `compose` の3モード）が入っています。

サンプルは Nablarch の RESTful ウェブサービス（`nablarch-fw-jaxrs` とルーティングアダプタ）と Bean Validation（Hibernate Validator 8.0.6.Final）の構成です。組み込み Tomcat で Bean Validation を使うときは、次の2点に注意してください（詳細はサンプルの README）。

- **EL の実装が要る:** `tomcat-embed-core` には Jakarta Expression Language の実装が入っていません。Hibernate Validator は起動時に EL を初期化するため、無いと `HV000183: Unable to initialize 'jakarta.el.ExpressionFactory'` で失敗します（Nablarch 既定の `NablarchMessageInterpolator` を使う場合もこの環境で同じエラーを確認）。このライブラリの pom.xml に `org.apache.tomcat.embed:tomcat-embed-el`（Tomcat と同じ `${tomcat.version}`）を入れてあるので、利用側で追加する必要はありません。spring-boot-starter-tomcat 3.5.x も同じく compile で含めています
- **JAX-RS の実装（Jersey）が無い:** Jersey 用の `JerseyJaxRsHandlerListFactory` の代わりに、JSON のボディ変換と `JaxRsBeanValidationHandler` だけを組む `JaxRsHandlerListFactory` をサンプルで実装しています

## 既知の制約・未確認事項

- JSP と JNDI の DataSource は範囲外で、未検証です（Bean Validation はサンプルで確認済み）
- `AprLifecycleListener` は server.xml のとおり生成します。ネイティブライブラリが無い環境では INFO ログを出すだけで、起動は続きます（この環境で確認）
- 生成コードの `Host` には、Tomcat の生成機能が `HostConfig` を付けます。appBase（`webapps`）は catalina.base（既定は一時ディレクトリ）からの相対パスになります
- JDK 17+ では `--add-opens` が無いと、停止時にメモリリーク検出の WARNING が出ます（スタンドアロン Tomcat では起動スクリプトが付けているオプション。サンプルでは Jib の jvmFlags と Dockerfile の ENTRYPOINT に入れています）
