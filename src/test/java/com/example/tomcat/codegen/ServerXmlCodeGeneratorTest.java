package com.example.tomcat.codegen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.catalina.Server;
import org.apache.catalina.startup.Catalina;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerXmlCodeGeneratorTest {

    private static final Path MVP_SERVER_XML = Path.of("src/test/resources/mvp/server.xml");

    @TempDir
    Path tmp;

    @Test
    void generatedCodeBuildsTheSameServerAsTomcatReadingServerXml() throws Exception {
        Path src = tmp.resolve("src");
        Path file = ServerXmlCodeGenerator.generate(MVP_SERVER_XML, src, "gen.tomcat");
        assertThat(file).isEqualTo(src.resolve("gen/tomcat/ServerXml.java"));

        ClassLoader loader = InMemoryCompiler.compile(src, Files.createDirectories(tmp.resolve("classes")));
        Catalina.ServerXml generated = (Catalina.ServerXml) loader.loadClass("gen.tomcat.ServerXml")
                .getDeclaredConstructor().newInstance();
        Catalina fromCode = new Catalina();
        generated.load(fromCode);

        Server fromXml = ParsingCatalina.read(MVP_SERVER_XML);

        List<String> expected = TomcatSnapshot.of(fromXml);
        assertThat(TomcatSnapshot.of(fromCode.getServer())).containsExactlyElementsOf(expected);
        assertThat(expected).contains(
                "Server.port=8005",
                "Server.shutdown=SHUTDOWN",
                "Server.listeners=[org.apache.catalina.core.NamingContextListener, "
                        + "org.apache.catalina.startup.VersionLoggerListener, "
                        + "org.apache.catalina.core.AprLifecycleListener, "
                        + "org.apache.catalina.core.JreMemoryLeakPreventionListener, "
                        + "org.apache.catalina.mbeans.GlobalResourcesLifecycleListener, "
                        + "org.apache.catalina.core.ThreadLocalLeakPreventionListener]",
                "Service.name=Catalina",
                "Connector.port=8080",
                "Connector.protocolHandler=org.apache.coyote.http11.Http11NioProtocol",
                "Connector.redirectPort=8443",
                "Connector.connectionTimeout=20000",
                "Engine.name=Catalina",
                "Engine.defaultHost=localhost",
                "Host.appBase=webapps",
                "Host.unpackWARs=false",
                "Host.autoDeploy=false",
                "AccessLogValve.directory=/proc/self/fd",
                "AccessLogValve.prefix=1",
                "AccessLogValve.rotatable=false",
                "AccessLogValve.pattern=%h %l %u %t \"%r\" %s %b");
    }

    @Test
    void rejectsElementsOutsideTheMvpScope() throws Exception {
        assertRejected("""
                <Server port="8005" shutdown="SHUTDOWN">
                  <Service name="Catalina">
                    <Executor name="tomcatThreadPool" maxThreads="150"/>
                    <Connector port="8080" protocol="HTTP/1.1"/>
                    <Engine name="Catalina" defaultHost="localhost"><Host name="localhost" appBase="webapps"/></Engine>
                  </Service>
                </Server>""", "<Executor> under /Server/Service is outside the MVP scope");
    }

    @Test
    void rejectsListenerClassesOutsideTheMvpScope() throws Exception {
        assertRejected("""
                <Server port="8005" shutdown="SHUTDOWN">
                  <Listener className="org.apache.catalina.security.SecurityListener"/>
                  <Service name="Catalina">
                    <Connector port="8080" protocol="HTTP/1.1"/>
                    <Engine name="Catalina" defaultHost="localhost"><Host name="localhost" appBase="webapps"/></Engine>
                  </Service>
                </Server>""", "className [org.apache.catalina.security.SecurityListener]");
    }

    @Test
    void rejectsAjpConnector() throws Exception {
        assertRejected("""
                <Server port="8005" shutdown="SHUTDOWN">
                  <Service name="Catalina">
                    <Connector port="8009" protocol="AJP/1.3"/>
                    <Engine name="Catalina" defaultHost="localhost"><Host name="localhost" appBase="webapps"/></Engine>
                  </Service>
                </Server>""", "Connector protocol [AJP/1.3]");
    }

    @Test
    void rejectsAttributesThatTomcatCannotSet() throws Exception {
        assertRejected("""
                <Server port="8005" shutdown="SHUTDOWN">
                  <Service name="Catalina">
                    <Connector port="8080" protocol="HTTP/1.1" connectionTimout="20000"/>
                    <Engine name="Catalina" defaultHost="localhost"><Host name="localhost" appBase="webapps"/></Engine>
                  </Service>
                </Server>""", "Attribute /Server/Service/Connector/@connectionTimout cannot be set");
    }

    @Test
    void rejectsPropertyPlaceholders() throws Exception {
        assertRejected("""
                <Server port="${shutdown.port}" shutdown="SHUTDOWN">
                  <Service name="Catalina">
                    <Connector port="8080" protocol="HTTP/1.1"/>
                    <Engine name="Catalina" defaultHost="localhost"><Host name="localhost" appBase="webapps"/></Engine>
                  </Service>
                </Server>""", "Property placeholder in /Server/@port");
    }

    private void assertRejected(String xml, String message) throws Exception {
        Path file = Files.writeString(tmp.resolve("server.xml"), xml);
        assertThatThrownBy(() -> ServerXmlCodeGenerator.generate(file, tmp.resolve("out"), "gen"))
                .isInstanceOf(UnsupportedConfigurationException.class)
                .hasMessageContaining(message);
        assertThat(tmp.resolve("out")).doesNotExist();
    }

    /** 比較対象: Tomcat が server.xml をそのまま読んで作る Server。 */
    static final class ParsingCatalina extends Catalina {
        static Server read(Path serverXml) {
            ParsingCatalina catalina = new ParsingCatalina();
            catalina.setConfigFile(serverXml.toAbsolutePath().toString());
            catalina.parseServerXml(true);
            return catalina.getServer();
        }
    }
}
