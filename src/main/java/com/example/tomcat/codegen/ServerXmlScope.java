package com.example.tomcat.codegen;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.catalina.connector.Connector;
import org.apache.catalina.core.StandardEngine;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.core.StandardServer;
import org.apache.catalina.core.StandardService;
import org.apache.tomcat.util.IntrospectionUtils;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * server.xml の MVP 変換範囲を検査する。
 *
 * <p>範囲は「提示された server.xml に含まれるクラス」に限る。属性は、Tomcat が server.xml を読むときと同じ
 * {@link IntrospectionUtils#setProperty(Object, String, String)} で対象クラスに設定できるものだけを許す。
 * 範囲外の要素・クラス・属性は {@link UnsupportedConfigurationException} にする（黙って捨てない）。</p>
 */
final class ServerXmlScope {

    static final Set<String> LISTENER_CLASSES = Set.of(
            "org.apache.catalina.startup.VersionLoggerListener",
            "org.apache.catalina.core.AprLifecycleListener",
            "org.apache.catalina.core.JreMemoryLeakPreventionListener",
            "org.apache.catalina.mbeans.GlobalResourcesLifecycleListener",
            "org.apache.catalina.core.ThreadLocalLeakPreventionListener");

    static final Set<String> VALVE_CLASSES = Set.of("org.apache.catalina.valves.AccessLogValve");

    static final Set<String> CONNECTOR_PROTOCOLS = Set.of("HTTP/1.1", "org.apache.coyote.http11.Http11NioProtocol");

    /** 子要素として許すもの。 */
    private static final Map<String, Set<String>> CHILDREN = Map.of(
            "Server", Set.of("Listener", "GlobalNamingResources", "Service"),
            "Listener", Set.of(),
            "GlobalNamingResources", Set.of(),
            "Service", Set.of("Connector", "Engine"),
            "Connector", Set.of(),
            "Engine", Set.of("Host"),
            "Host", Set.of("Valve"),
            "Valve", Set.of());

    private ServerXmlScope() {
    }

    static void check(Document document) {
        Element root = document.getDocumentElement();
        if (!"Server".equals(Xml.name(root))) {
            throw new UnsupportedConfigurationException("Root element must be <Server> but was <" + Xml.name(root) + ">");
        }
        check(root, "/Server");
    }

    private static void check(Element element, String path) {
        String name = Xml.name(element);
        Object target = target(element, path);
        for (Attr attr : Xml.attributes(element)) {
            checkAttribute(name, target, attr, path);
        }
        List<Element> children = Xml.children(element);
        Set<String> allowed = CHILDREN.getOrDefault(name, Set.of());
        int services = 0;
        int engines = 0;
        for (Element child : children) {
            String childName = Xml.name(child);
            if (!allowed.contains(childName)) {
                throw new UnsupportedConfigurationException(
                        "<" + childName + "> under " + path + " is outside the MVP scope");
            }
            services += "Service".equals(childName) ? 1 : 0;
            engines += "Engine".equals(childName) ? 1 : 0;
            check(child, path + "/" + childName);
        }
        if ("Server".equals(name) && services != 1) {
            throw new UnsupportedConfigurationException("Exactly one <Service> is supported, but found " + services);
        }
        if ("Service".equals(name) && engines != 1) {
            throw new UnsupportedConfigurationException("Exactly one <Engine> is supported, but found " + engines);
        }
    }

    /** 属性の検査に使う、その要素が作るオブジェクト。 */
    private static Object target(Element element, String path) {
        String name = Xml.name(element);
        return switch (name) {
            case "Server" -> new StandardServer();
            case "Service" -> new StandardService();
            case "Engine" -> new StandardEngine();
            case "Host" -> new StandardHost();
            case "GlobalNamingResources" -> new Object();
            case "Connector" -> {
                String protocol = element.hasAttribute("protocol") ? element.getAttribute("protocol") : "HTTP/1.1";
                if (!CONNECTOR_PROTOCOLS.contains(protocol)) {
                    throw new UnsupportedConfigurationException(
                            "Connector protocol [" + protocol + "] at " + path + " is outside the MVP scope");
                }
                yield new Connector(protocol);
            }
            case "Listener" -> instantiate(element, path, LISTENER_CLASSES);
            case "Valve" -> instantiate(element, path, VALVE_CLASSES);
            default -> throw new UnsupportedConfigurationException("<" + name + "> at " + path + " is outside the MVP scope");
        };
    }

    private static Object instantiate(Element element, String path, Set<String> allowedClasses) {
        String className = element.getAttribute("className");
        if (!allowedClasses.contains(className)) {
            throw new UnsupportedConfigurationException(
                    "className [" + className + "] at " + path + " is outside the MVP scope. Allowed: " + allowedClasses);
        }
        try {
            return Class.forName(className).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot instantiate " + className, e);
        }
    }

    private static void checkAttribute(String elementName, Object target, Attr attr, String path) {
        String name = attr.getName();
        String value = attr.getValue();
        if (value.contains("${")) {
            throw new UnsupportedConfigurationException(
                    "Property placeholder in " + path + "/@" + name + " is outside the MVP scope: " + value);
        }
        if ("className".equals(name) && ("Listener".equals(elementName) || "Valve".equals(elementName))) {
            return;
        }
        if ("protocol".equals(name) && "Connector".equals(elementName)) {
            return;
        }
        if ("GlobalNamingResources".equals(elementName)) {
            throw new UnsupportedConfigurationException("Attributes on " + path + " are outside the MVP scope");
        }
        if (!IntrospectionUtils.setProperty(target, name, value)) {
            throw new UnsupportedConfigurationException(
                    "Attribute " + path + "/@" + name + " cannot be set on " + target.getClass().getName());
        }
    }
}
