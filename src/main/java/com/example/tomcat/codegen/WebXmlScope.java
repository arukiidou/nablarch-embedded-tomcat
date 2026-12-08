package com.example.tomcat.codegen;

import java.util.Map;
import java.util.Set;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * web.xml の MVP 変換範囲を検査する。
 *
 * <p>範囲は提示された web.xml に含まれる要素（context-param / listener / filter / filter-mapping /
 * display-name / description）に限る。servlet、error-page、resource-ref などは
 * {@link UnsupportedConfigurationException} にする（Tomcat の WebXmlParser は知らない要素を黙って無視するため、
 * パース前に DOM で検査する）。</p>
 */
final class WebXmlScope {

    private static final Map<String, Set<String>> CHILDREN = Map.ofEntries(
            Map.entry("web-app", Set.of("context-param", "listener", "display-name", "description", "filter",
                    "filter-mapping")),
            Map.entry("context-param", Set.of("param-name", "param-value", "description")),
            Map.entry("listener", Set.of("listener-class", "description", "display-name")),
            Map.entry("filter", Set.of("filter-name", "filter-class", "init-param", "async-supported", "description",
                    "display-name")),
            Map.entry("init-param", Set.of("param-name", "param-value", "description")),
            Map.entry("filter-mapping", Set.of("filter-name", "url-pattern", "servlet-name", "dispatcher")));

    private static final Set<String> WEB_APP_ATTRIBUTES = Set.of("version", "metadata-complete", "id");

    private WebXmlScope() {
    }

    static void check(Document document) {
        Element root = document.getDocumentElement();
        if (!"web-app".equals(Xml.name(root))) {
            throw new UnsupportedConfigurationException("Root element must be <web-app> but was <" + Xml.name(root) + ">");
        }
        for (Attr attr : Xml.attributes(root)) {
            if (!WEB_APP_ATTRIBUTES.contains(attr.getName())) {
                throw new UnsupportedConfigurationException("Attribute /web-app/@" + attr.getName()
                        + " is outside the MVP scope");
            }
        }
        check(root, "/web-app");
    }

    private static void check(Element element, String path) {
        Set<String> allowed = CHILDREN.getOrDefault(Xml.name(element), Set.of());
        for (Element child : Xml.children(element)) {
            String name = Xml.name(child);
            String childPath = path + "/" + name;
            if (!allowed.contains(name)) {
                throw new UnsupportedConfigurationException("<" + name + "> under " + path + " is outside the MVP scope");
            }
            if (("url-pattern".equals(name) || "servlet-name".equals(name)) && "*".equals(Xml.text(child))) {
                throw new UnsupportedConfigurationException(childPath + " value '*' is outside the MVP scope");
            }
            check(child, childPath);
        }
    }
}
