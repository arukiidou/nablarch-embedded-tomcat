package com.example.tomcat.codegen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebXmlCodeGeneratorTest {

    @TempDir
    Path tmp;

    @Test
    void generatesServletApiCallsForTheMvpWebXml() throws Exception {
        Path file = WebXmlCodeGenerator.generate(Path.of("src/test/resources/mvp/web.xml"), tmp, "gen.tomcat");

        assertThat(Files.readString(file)).contains(
                "servletContext.setInitParameter(\"di.config\", \"rest-boot.xml\");",
                "servletContext.setInitParameter(\"di.duplicate-definition-policy\", \"OVERRIDE\");",
                "servletContext.addListener(\"nablarch.fw.web.servlet.NablarchServletContextListener\");",
                "jakarta.servlet.FilterRegistration.Dynamic filter0 = servletContext.addFilter(\"entryPoint\", "
                        + "\"nablarch.fw.web.servlet.RepositoryBasedWebFrontController\");",
                "filter0.setAsyncSupported(false);",
                "servletContext.getFilterRegistration(\"entryPoint\").addMappingForUrlPatterns("
                        + "java.util.EnumSet.of(jakarta.servlet.DispatcherType.REQUEST), true, \"/*\");",
                "context.setDisplayName(\"RESTful Web Services Example\");");
        InMemoryCompiler.compile(tmp, Files.createDirectories(tmp.resolve("classes")));
    }

    @Test
    void keepsFilterMappingOrderAndOptions() throws Exception {
        Path xml = Files.writeString(tmp.resolve("web.xml"), """
                <web-app xmlns="https://jakarta.ee/xml/ns/jakartaee" version="6.0">
                  <filter>
                    <filter-name>webEntryPoint</filter-name>
                    <filter-class>nablarch.fw.web.servlet.RepositoryBasedWebFrontController</filter-class>
                  </filter>
                  <filter>
                    <filter-name>jaxrsEntryPoint</filter-name>
                    <filter-class>nablarch.fw.web.servlet.RepositoryBasedWebFrontController</filter-class>
                    <init-param><param-name>controllerName</param-name><param-value>jaxrsController</param-value></init-param>
                    <async-supported>true</async-supported>
                  </filter>
                  <filter-mapping>
                    <filter-name>jaxrsEntryPoint</filter-name>
                    <url-pattern>/api/*</url-pattern>
                  </filter-mapping>
                  <filter-mapping>
                    <filter-name>webEntryPoint</filter-name>
                    <url-pattern>/action/*</url-pattern>
                    <url-pattern>/</url-pattern>
                    <dispatcher>REQUEST</dispatcher>
                    <dispatcher>FORWARD</dispatcher>
                  </filter-mapping>
                </web-app>""");
        String src = Files.readString(WebXmlCodeGenerator.generate(xml, tmp.resolve("out"), "gen"));

        assertThat(src).contains("filter0.setAsyncSupported(false);",
                "filter1.setInitParameter(\"controllerName\", \"jaxrsController\");",
                "filter1.setAsyncSupported(true);");
        assertThat(src.indexOf("getFilterRegistration(\"jaxrsEntryPoint\")"))
                .isLessThan(src.indexOf("getFilterRegistration(\"webEntryPoint\")"));
        assertThat(src).contains("java.util.EnumSet.of(jakarta.servlet.DispatcherType.REQUEST, "
                + "jakarta.servlet.DispatcherType.FORWARD), true, \"/action/*\", \"/\");");
        InMemoryCompiler.compile(tmp.resolve("out"), Files.createDirectories(tmp.resolve("classes")));
    }

    @Test
    void rejectsResourceRef() throws Exception {
        assertRejected("""
                <web-app xmlns="https://jakarta.ee/xml/ns/jakartaee" version="6.0">
                  <resource-ref>
                    <res-ref-name>jdbc/sampleOracleDS</res-ref-name>
                    <res-type>javax.sql.DataSource</res-type>
                  </resource-ref>
                </web-app>""", "<resource-ref> under /web-app is outside the MVP scope");
    }

    @Test
    void rejectsServlet() throws Exception {
        assertRejected("""
                <web-app xmlns="https://jakarta.ee/xml/ns/jakartaee" version="6.0">
                  <servlet><servlet-name>s</servlet-name><servlet-class>x.S</servlet-class></servlet>
                </web-app>""", "<servlet> under /web-app is outside the MVP scope");
    }

    @Test
    void rejectsUnknownChildOfAllowedElement() throws Exception {
        assertRejected("""
                <web-app xmlns="https://jakarta.ee/xml/ns/jakartaee" version="6.0">
                  <listener><listener-class>x.L</listener-class><icon/></listener>
                </web-app>""", "<icon> under /web-app/listener is outside the MVP scope");
    }

    private void assertRejected(String xml, String message) throws Exception {
        Path file = Files.writeString(tmp.resolve("web.xml"), xml);
        assertThatThrownBy(() -> WebXmlCodeGenerator.generate(file, tmp.resolve("out"), "gen"))
                .isInstanceOf(UnsupportedConfigurationException.class)
                .hasMessageContaining(message);
        assertThat(tmp.resolve("out")).doesNotExist();
    }
}
