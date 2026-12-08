# syntax=docker/dockerfile:1
# Jib 版（mvn package jib:dockerBuild）と同じ内容のイメージを Dockerfile で作る。
# ビルドコンテキストはプロジェクトのルート（nablarch-embedded-tomcat/）:
#   docker build -f examples/distroless/Dockerfile -t nablarch-embedded-tomcat-example:dockerfile .

# ---- ビルド: 変換ツールを install し、server.xml / web.xml からの生成・コンパイル・依存 jar の収集まで行う
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q install -DskipTests
COPY examples/distroless ./examples/distroless
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -f examples/distroless/pom.xml package \
 && mkdir -p /app \
 && cp -r examples/distroless/target/classes /app/classes \
 && cp -r examples/distroless/target/libs /app/libs

# ---- 実行: シェルなし・nonroot の distroless。検証後はダイジェストで固定する（pom.xml の jib.from.image のコメント参照）
FROM gcr.io/distroless/java21-debian12:nonroot
WORKDIR /home/nonroot
COPY --from=build /app /app
USER 65532:65532
EXPOSE 8080
# Jib 版と同じ JVM オプション。-cp のワイルドカードはシェルではなく java 自身が展開する
ENTRYPOINT ["java", \
  "-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager", \
  "--add-opens=java.base/java.lang=ALL-UNNAMED", \
  "--add-opens=java.base/java.io=ALL-UNNAMED", \
  "--add-opens=java.base/java.util=ALL-UNNAMED", \
  "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED", \
  "--add-opens=java.rmi/sun.rmi.transport=ALL-UNNAMED", \
  "-cp", "/app/classes:/app/libs/*", \
  "com.example.app.Main"]
