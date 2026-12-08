package com.example.tomcat.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.catalina.Context;
import org.apache.catalina.Server;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Catalina;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.scan.StandardJarScanner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.tomcat.codegen.InMemoryCompiler;
import com.example.tomcat.codegen.ServerXmlCodeGenerator;
import com.example.tomcat.codegen.TomcatSnapshot;
import com.example.tomcat.codegen.WebXmlCodeGenerator;

import nablarch.fw.web.servlet.NablarchServletContextListener;

/**
 * 提示された server.xml / web.xml から生成したコードで、本物の Nablarch（NablarchServletContextListener と
 * RepositoryBasedWebFrontController）を組み込み Tomcat 上で動かす。
 */
class EmbeddedTomcatE2ETest {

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
        serverXml = (Catalina.ServerXml) loader.loadClass("gen.tomcat.ServerXml").getDeclaredConstructor()
                .newInstance();
        webXml = (WebXmlInitializer) loader.loadClass("gen.tomcat.WebXml").getDeclaredConstructor().newInstance();
    }

    @Test
    void servesRequestsThroughNablarchHandlerQueue() throws Exception {
        try (EmbeddedTomcat tomcat = EmbeddedTomcat.start(onFreePorts(serverXml), webXml, options())) {
            assertThat(NablarchServletContextListener.isInitializationCompleted()).isTrue();

            HttpResponse<String> response = get(tomcat.getLocalPort(), "/hello");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("nablarch:GET /hello");

            // filter-mapping が /* なので、静的リソースのパスも Nablarch に届く
            assertThat(get(tomcat.getLocalPort(), "/static/app.js").body()).isEqualTo("nablarch:GET /static/app.js");
        }
    }

    @Test
    void registersTheSameWebXmlSettingsAsTomcatReadingWebXml() throws Exception {
        java.util.List<String> fromGenerated;
        try (EmbeddedTomcat tomcat = EmbeddedTomcat.start(onFreePorts(serverXml), webXml, options())) {
            fromGenerated = TomcatSnapshot.of(tomcat.getContext());
        }

        // 比較対象: WEB-INF/web.xml を置いた docBase を Tomcat に通常どおり読ませる（ContextConfig が解釈する）
        Path docBase = Files.createDirectories(tmp.resolve("war/WEB-INF")).getParent();
        Files.copy(MVP.resolve("web.xml"), docBase.resolve("WEB-INF/web.xml"));
        Tomcat reference = new Tomcat();
        reference.setBaseDir(tmp.resolve("ref-base").toString());
        reference.setPort(0);
        reference.setAddDefaultWebXmlToWebapp(false);
        Context context = reference.addWebapp("", docBase.toString());
        ((StandardJarScanner) context.getJarScanner()).setScanClassPath(false);
        reference.getConnector();
        reference.start();
        try {
            assertThat(fromGenerated).containsExactlyElementsOf(TomcatSnapshot.of(context));
            assertThat(fromGenerated).contains(
                    "displayName=RESTful Web Services Example",
                    "contextParams={di.config=rest-boot.xml, di.duplicate-definition-policy=OVERRIDE}",
                    "listeners=[nablarch.fw.web.servlet.NablarchServletContextListener]",
                    "filterMap=entryPoint urls=[/*] servlets=[] dispatcher=8");
        } finally {
            reference.stop();
            reference.destroy();
        }
    }

    @Test
    void failsFastAndReleasesThePortWhenNablarchCannotInitialize() throws Exception {
        WebXmlInitializer missingConfig = new WebXmlInitializer() {
            @Override
            public void onStartup(jakarta.servlet.ServletContext servletContext) throws Exception {
                servletContext.setInitParameter("di.config", "missing-boot.xml");
                servletContext.addListener(NablarchServletContextListener.class);
            }
        };
        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }
        Catalina.ServerXml fixedPort = onPort(serverXml, port);
        assertThatThrownBy(() -> EmbeddedTomcat.start(fixedPort, missingConfig, options()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failed to start");

        // 失敗時に停止・破棄されているので、同じポートで正常に起動できる
        try (EmbeddedTomcat tomcat = EmbeddedTomcat.start(onPort(serverXml, port), webXml, options())) {
            assertThat(get(port, "/again").body()).isEqualTo("nablarch:GET /again");
        }
    }

    private EmbeddedTomcat.Options options() {
        return new EmbeddedTomcat.Options(tmp.resolve("base"), tmp.resolve("docbase"), "");
    }

    /** テストでは 8080 / 8005 を避ける（生成コードはそのまま使い、読み込み後にポートだけ差し替える）。 */
    private static Catalina.ServerXml onFreePorts(Catalina.ServerXml generated) {
        return onPort(generated, 0);
    }

    private static Catalina.ServerXml onPort(Catalina.ServerXml generated, int port) {
        return catalina -> {
            generated.load(catalina);
            Server server = catalina.getServer();
            server.setPort(-1); // シャットダウンポートを開かない
            for (Connector connector : server.findServices()[0].findConnectors()) {
                connector.setPort(port);
            }
        };
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
