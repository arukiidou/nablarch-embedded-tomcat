package com.example.tomcat.runtime;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.LogManager;

import jakarta.servlet.ServletContainerInitializer;

import org.apache.catalina.Container;
import org.apache.catalina.Engine;
import org.apache.catalina.Host;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;
import org.apache.catalina.Service;
import org.apache.catalina.Wrapper;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.core.StandardWrapper;
import org.apache.catalina.startup.Catalina;
import org.apache.catalina.startup.Tomcat;
import org.apache.juli.ClassLoaderLogManager;
import org.apache.juli.logging.Log;
import org.apache.juli.logging.LogFactory;

/**
 * server.xml / web.xml から生成したコードで Tomcat を組み込み起動するランチャ。
 *
 * <p>参考にした実装:</p>
 * <ul>
 * <li>Server の組み立て: Tomcat 標準の {@code Catalina -generateCode} が出力する {@link Catalina.ServerXml}</li>
 * <li>Context の組み立て: Spring Boot 3.5 の {@code TomcatServletWebServerFactory#prepareContext}</li>
 * <li>起動失敗の扱い: Spring Boot 3.5 の {@code TomcatStarter} / {@code TomcatWebServer}</li>
 * <li>グレースフルシャットダウン: Spring Boot 3.5 の {@code GracefulShutdown}</li>
 * </ul>
 */
public final class EmbeddedTomcat implements AutoCloseable {

    private static final Log log = LogFactory.getLog(EmbeddedTomcat.class);

    private final Server server;
    private final StandardContext context;
    private final Duration shutdownTimeout;

    private EmbeddedTomcat(Server server, StandardContext context, Duration shutdownTimeout) {
        this.server = server;
        this.context = context;
        this.shutdownTimeout = shutdownTimeout;
    }

    /**
     * 起動の設定。
     *
     * @param catalinaBase catalina.base として使うディレクトリ（Host の appBase の基準）。null なら一時ディレクトリ
     * @param docBase      Context の docBase。null なら一時ディレクトリ
     * @param contextPath  コンテキストパス（ROOT は ""）
     * @param shutdownTimeout グレースフルシャットダウンで処理中のリクエストを待つ上限。{@link Duration#ZERO} なら待たない
     */
    public record Options(Path catalinaBase, Path docBase, String contextPath, Duration shutdownTimeout) {

        /** Spring Boot の spring.lifecycle.timeout-per-shutdown-phase と同じ既定値。 */
        public static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

        public Options {
            contextPath = (contextPath == null) ? "" : contextPath;
            shutdownTimeout = (shutdownTimeout == null) ? DEFAULT_SHUTDOWN_TIMEOUT : shutdownTimeout;
            if (shutdownTimeout.isNegative()) {
                throw new IllegalArgumentException("shutdownTimeout must not be negative: " + shutdownTimeout);
            }
        }

        public Options(Path catalinaBase, Path docBase, String contextPath) {
            this(catalinaBase, docBase, contextPath, DEFAULT_SHUTDOWN_TIMEOUT);
        }

        public static Options defaults() {
            return new Options(null, null, "", DEFAULT_SHUTDOWN_TIMEOUT);
        }

        public Options withShutdownTimeout(Duration timeout) {
            return new Options(catalinaBase, docBase, contextPath, timeout);
        }
    }

    /**
     * Tomcat を起動する。戻った時点で Connector は待ち受けを始めている。
     *
     * @param serverXml server.xml から生成したクラス
     * @param webXml    web.xml から生成したクラス
     * @param options   起動の設定
     * @return 起動した Tomcat
     * @throws Exception 起動に失敗した場合（失敗時は停止・破棄済み）
     */
    public static EmbeddedTomcat start(Catalina.ServerXml serverXml, WebXmlInitializer webXml, Options options)
            throws Exception {
        Objects.requireNonNull(serverXml, "serverXml");
        Objects.requireNonNull(webXml, "webXml");
        Objects.requireNonNull(options, "options");

        File catalinaBase = directory(options.catalinaBase(), "tomcat-base");
        File docBase = directory(options.docBase(), "tomcat-docbase");
        ClassLoader classLoader = EmbeddedTomcat.class.getClassLoader();

        // Catalina#load と同じ順序: 命名環境の初期化 → server.xml 相当の生成コード実行 → catalina.base/home の設定
        EmbeddedCatalina catalina = new EmbeddedCatalina();
        catalina.setParentClassLoader(classLoader);
        catalina.initNamingIfEnabled();
        serverXml.load(catalina);
        Server server = catalina.getServer();
        if (server == null) {
            throw new IllegalStateException("Generated ServerXml did not create a Server");
        }
        server.setCatalina(catalina);
        server.setCatalinaBase(catalinaBase);
        server.setCatalinaHome(catalinaBase);

        Host host = defaultHost(server);
        AtomicReference<Throwable> startupFailure = new AtomicReference<>();
        StandardContext context = createContext(options.contextPath(), docBase, classLoader, webXml, startupFailure);
        host.addChild(context);

        disableBindOnInit(server);

        EmbeddedTomcat tomcat = new EmbeddedTomcat(server, context, options.shutdownTimeout());
        try {
            server.init();
            server.start();
            tomcat.verifyStarted(startupFailure.get());
        } catch (Exception | Error e) {
            tomcat.close();
            throw e;
        }
        return tomcat;
    }

    /**
     * アプリの main から呼ぶ入口。起動し、停止要求（server.xml の shutdown ポートへの SHUTDOWN、
     * または SIGTERM 等によるシャットダウンフック）まで待ってから停止・破棄する。
     *
     * @param serverXml server.xml から生成したクラス
     * @param webXml    web.xml から生成したクラス
     * @param options   起動の設定
     * @throws Exception 起動に失敗した場合
     */
    public static void run(Catalina.ServerXml serverXml, WebXmlInitializer webXml, Options options) throws Exception {
        EmbeddedTomcat tomcat = start(serverXml, webXml, options);
        // Catalina#start と同じく、JULI のログマネージャが先に閉じてシャットダウン中のログが消えないようにする。
        // （-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager を指定した場合に効く）
        LogManager logManager = LogManager.getLogManager();
        ClassLoaderLogManager juli = (logManager instanceof ClassLoaderLogManager m) ? m : null;
        if (juli != null) {
            juli.setUseShutdownHook(false);
        }
        Thread hook = new Thread(() -> {
            try {
                tomcat.stopGracefully();
            } finally {
                if (juli != null) {
                    juli.shutdown();
                }
            }
        }, "embedded-tomcat-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
        tomcat.await();
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException alreadyShuttingDown) {
            return; // SIGTERM 等: シャットダウンフック側で停止する
        }
        tomcat.stopGracefully(); // shutdown ポートへの SHUTDOWN
        if (juli != null) {
            juli.setUseShutdownHook(true);
        }
    }

    /**
     * グレースフルシャットダウンしてから停止・破棄する。例外は投げずにログへ出す（シャットダウンフックから呼ぶため）。
     */
    public void stopGracefully() {
        try {
            shutDownGracefully();
        } finally {
            try {
                close();
            } catch (LifecycleException | RuntimeException e) {
                log.error("Failed to stop Tomcat", e);
            }
        }
    }

    /**
     * Spring Boot 3.5 の {@code GracefulShutdown} と同じ手順で、新しい接続の受け付けを止めて処理中のリクエストを待つ。
     * <ol>
     * <li>全 Connector を pause し、サーバソケットを閉じる（新しい接続は拒否される。処理中の接続はそのまま）</li>
     * <li>Context の非同期処理数と、サーブレットの割り当て数が 0 になるまで 50ms 間隔で待つ</li>
     * </ol>
     * Nablarch の RepositoryBasedWebFrontController はフィルタだが、フィルタチェーンの実行中も
     * マッピング先（default サーブレット）は割り当て中として数えられる。
     *
     * @return 上限時間内に処理中のリクエストがなくなった場合 true
     */
    public boolean shutDownGracefully() {
        if (!server.getState().isAvailable()) {
            return true;
        }
        if (shutdownTimeout.isZero()) {
            log.info("Graceful shutdown is disabled (shutdownTimeout=0)");
            return !isActive();
        }
        log.info("Commencing graceful shutdown. Waiting up to " + shutdownTimeout.toMillis()
                + " ms for active requests to complete");
        for (Connector connector : connectors()) {
            connector.pause();
            connector.getProtocolHandler().closeServerSocketGraceful();
        }
        long deadline = System.nanoTime() + shutdownTimeout.toNanos();
        try {
            while (isActive()) {
                if (System.nanoTime() - deadline >= 0) {
                    log.info("Graceful shutdown aborted with one or more requests still active");
                    return false;
                }
                Thread.sleep(50);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        log.info("Graceful shutdown complete");
        return true;
    }

    private boolean isActive() {
        if (context.getInProgressAsyncCount() > 0) {
            return true;
        }
        for (Container wrapper : context.findChildren()) {
            if (((StandardWrapper) wrapper).getCountAllocated() > 0) {
                return true;
            }
        }
        return false;
    }

    private List<Connector> connectors() {
        List<Connector> result = new ArrayList<>();
        for (Service service : server.findServices()) {
            result.addAll(List.of(service.findConnectors()));
        }
        return result;
    }

    /** 起動後、server.xml の Server port で SHUTDOWN を受けるか {@link #close()} まで待つ。 */
    public void await() {
        server.await();
    }

    public Server getServer() {
        return server;
    }

    public StandardContext getContext() {
        return context;
    }

    /** 最初の Connector の実際の待ち受けポート（port="0" のときに使う）。 */
    public int getLocalPort() {
        for (Service service : server.findServices()) {
            for (Connector connector : service.findConnectors()) {
                return connector.getLocalPort();
            }
        }
        return -1;
    }

    /** グレースフルシャットダウンせずに停止・破棄する。 */
    @Override
    public synchronized void close() throws LifecycleException {
        LifecycleState state = server.getState();
        if (state.isAvailable() || state == LifecycleState.STARTING_PREP || state == LifecycleState.FAILED) {
            server.stop();
        }
        if (server.getState() != LifecycleState.DESTROYED && server.getState() != LifecycleState.NEW) {
            server.destroy();
        }
    }

    private void verifyStarted(Throwable startupFailure) throws Exception {
        if (startupFailure instanceof Exception e) {
            throw e;
        }
        if (startupFailure instanceof Error e) {
            throw e;
        }
        // NablarchServletContextListener の初期化失敗などは Context が起動しない形で現れる
        if (context.getState() != LifecycleState.STARTED) {
            throw new IllegalStateException("Context [" + context.getPath() + "] failed to start: " + context.getState());
        }
        // Spring Boot の TomcatWebServer#checkThatConnectorsHaveStarted 相当（ポート使用中など）
        for (Service service : server.findServices()) {
            for (Connector connector : service.findConnectors()) {
                if (connector.getState() != LifecycleState.STARTED) {
                    throw new IllegalStateException("Connector on port " + connector.getPort() + " failed to start: "
                            + connector.getState());
                }
            }
        }
    }

    private static StandardContext createContext(String contextPath, File docBase, ClassLoader classLoader,
            WebXmlInitializer webXml, AtomicReference<Throwable> startupFailure) {
        StandardContext context = new StandardContext();
        context.setName(contextPath);
        context.setPath(contextPath);
        context.setDocBase(docBase.getAbsolutePath());
        // web.xml は読まない（生成コードで登録する）。Tomcat#addContext と同じく ContextConfig を使わない
        context.addLifecycleListener(new Tomcat.FixContextListener());
        context.setParentClassLoader(classLoader);

        // スタンドアロンでは conf/web.xml が登録する default サーブレットと MIME 対応表。
        // default サーブレットが無いと、フィルタだけをマップしたURLはフィルタに届く前に404になる。
        Wrapper defaultServlet = context.createWrapper();
        defaultServlet.setName("default");
        defaultServlet.setServletClass("org.apache.catalina.servlets.DefaultServlet");
        defaultServlet.addInitParameter("debug", "0");
        defaultServlet.addInitParameter("listings", "false");
        defaultServlet.setLoadOnStartup(1);
        defaultServlet.setOverridable(true);
        context.addChild(defaultServlet);
        context.addServletMapping("/", "default");
        Tomcat.addDefaultMimeTypeMappings(context);

        // Spring Boot の TomcatStarter / DeferredServletContainerInitializers 相当:
        // Tomcat に例外を握りつぶされないよう保持し、起動後に再送出する
        ServletContainerInitializer initializer = (classes, servletContext) -> {
            try {
                webXml.onStartup(servletContext);
            } catch (Exception | Error e) {
                startupFailure.set(e);
            }
        };
        context.addServletContainerInitializer(initializer, null);
        webXml.customize(context);
        return context;
    }

    /**
     * Spring Boot 3.5 の {@code TomcatWebServer#disableBindOnInit} と同じ処理。ポートを init ではなく start で
     * bind させる。Tomcat は start で bind したソケットだけを {@code closeServerSocketGraceful} で閉じるため、
     * これが無いとグレースフルシャットダウン中も新しい接続が OS の backlog に受け付けられてしまう。
     * server.xml で bindOnInit を明示した場合は（Connector から値が取れるので）変更しない。
     */
    private static void disableBindOnInit(Server server) {
        for (Service service : server.findServices()) {
            for (Connector connector : service.findConnectors()) {
                if (connector.getProperty("bindOnInit") == null) {
                    connector.setProperty("bindOnInit", "false");
                }
            }
        }
    }

    private static Host defaultHost(Server server) {
        Service[] services = server.findServices();
        if (services.length != 1) {
            throw new IllegalStateException("Exactly one <Service> is supported, but found " + services.length);
        }
        Engine engine = (Engine) services[0].getContainer();
        if (engine == null) {
            throw new IllegalStateException("<Service> has no <Engine>");
        }
        Container host = engine.findChild(engine.getDefaultHost());
        if (!(host instanceof Host h)) {
            throw new IllegalStateException("Default host [" + engine.getDefaultHost() + "] is not defined");
        }
        return h;
    }

    private static File directory(Path path, String tempPrefix) throws IOException {
        Path dir = (path != null) ? Files.createDirectories(path) : Files.createTempDirectory(tempPrefix);
        return dir.toAbsolutePath().toFile();
    }

    /** Catalina の protected メソッド（命名環境の初期化）を使うための派生クラス。 */
    private static final class EmbeddedCatalina extends Catalina {
        void initNamingIfEnabled() {
            // スタンドアロン Tomcat の Catalina#load と同じく JNDI の初期化を行う（Catalina の既定は useNaming=true）。
            // StandardServer はシステムプロパティ catalina.useNaming を見て NamingContextListener を登録し、
            // GlobalResourcesLifecycleListener は java:/ の参照にこの初期化を必要とする。
            initNaming();
        }
    }
}
