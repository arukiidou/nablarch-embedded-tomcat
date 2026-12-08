package com.example.app;

import java.time.Duration;

import com.example.generated.tomcat.ServerXml;
import com.example.generated.tomcat.WebXml;
import com.example.tomcat.runtime.EmbeddedTomcat;

/** server.xml / web.xml からビルド時に生成した ServerXml / WebXml で Tomcat を起動する。 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        // グレースフルシャットダウンの待ち時間（既定 30 秒）。docker stop -t / terminationGracePeriodSeconds より短くする
        Duration shutdownTimeout = Duration.ofSeconds(
                Long.parseLong(System.getenv().getOrDefault("SHUTDOWN_TIMEOUT_SECONDS", "20")));
        EmbeddedTomcat.run(new ServerXml(), new WebXml(),
                EmbeddedTomcat.Options.defaults().withShutdownTimeout(shutdownTimeout));
    }
}
