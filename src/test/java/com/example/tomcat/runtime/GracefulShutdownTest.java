package com.example.tomcat.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ConnectException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Catalina;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.tomcat.codegen.InMemoryCompiler;
import com.example.tomcat.codegen.ServerXmlCodeGenerator;
import com.example.tomcat.codegen.WebXmlCodeGenerator;

/** 提示された server.xml / web.xml から生成したコードでのグレースフルシャットダウン。 */
class GracefulShutdownTest {

    private static final Path MVP = Path.of("src/test/resources/mvp");

    @TempDir
    Path tmp;

    private Catalina.ServerXml serverXml;
    private WebXmlInitializer webXml;

    @BeforeEach
    void generateAndCompile() throws Exception {
        Path src = tmp.resolve("generated");
        ServerXmlCodeGenerator.generate(MVP.resolve("server.xml"), src, "gen.tomcat");
        WebXmlCodeGenerator.generate(MVP.resolve("web.xml"), src, "gen.tomcat");
        ClassLoader loader = InMemoryCompiler.compile(src, Files.createDirectories(tmp.resolve("classes")));
        Catalina.ServerXml generated = (Catalina.ServerXml) loader.loadClass("gen.tomcat.ServerXml")
                .getDeclaredConstructor().newInstance();
        serverXml = catalina -> {
            generated.load(catalina);
            Server server = catalina.getServer();
            server.setPort(-1);
            for (Connector connector : server.findServices()[0].findConnectors()) {
                connector.setPort(0);
            }
        };
        webXml = (WebXmlInitializer) loader.loadClass("gen.tomcat.WebXml").getDeclaredConstructor().newInstance();
    }

    @Test
    void waitsForInFlightRequestAndRejectsNewConnections() throws Exception {
        EmbeddedTomcat tomcat = EmbeddedTomcat.start(serverXml, webXml, options(Duration.ofSeconds(10)));
        int port = tomcat.getLocalPort();
        try (HttpClient client = HttpClient.newHttpClient()) {
            CompletableFuture<HttpResponse<String>> inFlight = client.sendAsync(request(port, "/slow"),
                    HttpResponse.BodyHandlers.ofString());
            Thread.sleep(500); // /slow がハンドラ内で処理中になるのを待つ

            long started = System.nanoTime();
            CompletableFuture<Void> stopping = CompletableFuture.runAsync(tomcat::stopGracefully);
            Thread.sleep(200);

            // 停止中: 新しい接続は受け付けない
            assertThatThrownBy(() -> new Socket("localhost", port).close()).isInstanceOf(ConnectException.class);

            // 処理中のリクエストは最後まで処理される
            HttpResponse<String> response = inFlight.get(10, TimeUnit.SECONDS);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("nablarch:GET /slow");

            stopping.get(10, TimeUnit.SECONDS);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
            assertThat(tomcat.getServer().getState()).isEqualTo(LifecycleState.DESTROYED);
        }
    }

    @Test
    void returnsFalseWhenTimeoutExpiresWithActiveRequests() throws Exception {
        EmbeddedTomcat tomcat = EmbeddedTomcat.start(serverXml, webXml, options(Duration.ofMillis(200)));
        int port = tomcat.getLocalPort();
        try (HttpClient client = HttpClient.newHttpClient()) {
            CompletableFuture<HttpResponse<String>> inFlight = client.sendAsync(request(port, "/slow"),
                    HttpResponse.BodyHandlers.ofString());
            Thread.sleep(500);

            assertThat(tomcat.shutDownGracefully()).isFalse();
            tomcat.close();
            assertThat(tomcat.getServer().getState()).isEqualTo(LifecycleState.DESTROYED);
            inFlight.handle((r, e) -> null).get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void idleServerStopsImmediately() throws Exception {
        EmbeddedTomcat tomcat = EmbeddedTomcat.start(serverXml, webXml, options(Duration.ofSeconds(30)));
        long started = System.nanoTime();
        assertThat(tomcat.shutDownGracefully()).isTrue();
        tomcat.close();
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    private EmbeddedTomcat.Options options(Duration timeout) {
        return new EmbeddedTomcat.Options(tmp.resolve("base"), tmp.resolve("docbase"), "", timeout);
    }

    private static HttpRequest request(int port, String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
    }

}
