// Generated from web.xml by WebXmlCodeGenerator. Do not edit.
package com.example.generated.tomcat;

/** web.xml (version 6.0) と同等の登録を行う。 */
public final class WebXml implements com.example.tomcat.runtime.WebXmlInitializer {

    @Override
    public void onStartup(jakarta.servlet.ServletContext servletContext) {
        // <context-param>
        servletContext.setInitParameter("di.config", "rest-boot.xml");
        servletContext.setInitParameter("di.duplicate-definition-policy", "OVERRIDE");
        // <listener>
        servletContext.addListener("nablarch.fw.web.servlet.NablarchServletContextListener");
        // <filter> entryPoint
        jakarta.servlet.FilterRegistration.Dynamic filter0 = servletContext.addFilter("entryPoint", "nablarch.fw.web.servlet.RepositoryBasedWebFrontController");
        filter0.setAsyncSupported(false);
        // <filter-mapping>（web.xml の記述順に追加する。順序がフィルタチェーンの順序になる）
        servletContext.getFilterRegistration("entryPoint").addMappingForUrlPatterns(java.util.EnumSet.of(jakarta.servlet.DispatcherType.REQUEST), true, "/*");
    }

    @Override
    public void customize(org.apache.catalina.Context context) {
        // <display-name>
        context.setDisplayName("RESTful Web Services Example");
    }
}
