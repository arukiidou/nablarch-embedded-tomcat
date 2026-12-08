package com.example.tomcat.codegen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.apache.tomcat.util.descriptor.web.WebXml;
import org.apache.tomcat.util.descriptor.web.WebXmlParser;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * web.xml から {@code com.example.tomcat.runtime.WebXmlInitializer} の実装クラスを生成する。
 *
 * <p>Tomcat の -generateCode は web.xml を対象にしないため、ここは自作する。ただし XML の解釈は自作せず、
 * Tomcat が war を起動するときと同じ {@link WebXmlParser} で {@link WebXml} モデルにしてから書き出す。
 * 登録は Servlet 標準 API（{@code ServletContext#addListener} / {@code addFilter} 等）で行い、
 * Servlet API で表せない display-name だけを Tomcat の {@code Context} に設定する。</p>
 */
public final class WebXmlCodeGenerator {

    static final String CLASS_NAME = "WebXml";

    private WebXmlCodeGenerator() {
    }

    /**
     * @param webXml      入力の web.xml
     * @param outputRoot  生成先のソースルート
     * @param packageName 生成クラスのパッケージ
     * @return 生成したファイル
     * @throws IOException 入出力に失敗した場合
     */
    public static Path generate(Path webXml, Path outputRoot, String packageName) throws IOException {
        Path input = webXml.toAbsolutePath().normalize();
        Document document = Xml.parse(input);
        WebXmlScope.check(document);

        // ContextConfig と同じ既定値（namespaceAware=false, validation=false, blockExternal=true）で読む
        WebXml model = new WebXml();
        WebXmlParser parser = new WebXmlParser(false, false, true);
        if (!parser.parseWebXml(input.toUri().toURL(), model, false)) {
            throw new IllegalStateException("Tomcat's WebXmlParser failed to parse " + input + " (see the log above)");
        }

        String source = render(input.getFileName().toString(), packageName, document, model);
        Path target = outputRoot.resolve(packageName.replace('.', '/')).resolve(CLASS_NAME + ".java");
        Files.createDirectories(target.getParent());
        Files.writeString(target, source, StandardCharsets.UTF_8);
        return target;
    }

    static String render(String inputName, String packageName, Document document, WebXml model) {
        JavaSource src = new JavaSource();
        src.line("// Generated from " + inputName + " by " + WebXmlCodeGenerator.class.getSimpleName() + ". Do not edit.");
        src.line("package " + packageName + ";");
        src.line("");
        src.line("/** " + inputName + " (version " + model.getVersion() + ") と同等の登録を行う。 */");
        src.open("public final class " + CLASS_NAME + " implements com.example.tomcat.runtime.WebXmlInitializer");
        src.line("");
        src.line("@Override");
        src.open("public void onStartup(jakarta.servlet.ServletContext servletContext)");

        List<String> paramNames = contextParamNamesInDocumentOrder(document);
        if (!paramNames.isEmpty()) {
            src.line("// <context-param>");
            for (String name : paramNames) {
                src.line("servletContext.setInitParameter(" + JavaSource.literal(name) + ", "
                        + JavaSource.literal(model.getContextParams().get(name)) + ");");
            }
        }

        if (!model.getListeners().isEmpty()) {
            src.line("// <listener>");
            for (String listener : model.getListeners()) {
                src.line("servletContext.addListener(" + JavaSource.literal(listener) + ");");
            }
        }

        int index = 0;
        for (FilterDef filter : model.getFilters().values()) {
            String var = "filter" + index++;
            src.line("// <filter> " + filter.getFilterName());
            src.line("jakarta.servlet.FilterRegistration.Dynamic " + var + " = servletContext.addFilter("
                    + JavaSource.literal(filter.getFilterName()) + ", " + JavaSource.literal(filter.getFilterClass())
                    + ");");
            for (Map.Entry<String, String> p : filter.getParameterMap().entrySet()) {
                src.line(var + ".setInitParameter(" + JavaSource.literal(p.getKey()) + ", "
                        + JavaSource.literal(p.getValue()) + ");");
            }
            // web.xml では async-supported 省略時は false（ContextConfig#configureContext が false を設定する）。
            // 一方 ServletContext#addFilter で作った FilterDef は未設定だと true 扱いになるため、常に明示する。
            boolean async = filter.getAsyncSupported() != null && filter.getAsyncSupportedBoolean();
            src.line(var + ".setAsyncSupported(" + async + ");");
        }

        if (!model.getFilterMappings().isEmpty()) {
            src.line("// <filter-mapping>（web.xml の記述順に追加する。順序がフィルタチェーンの順序になる）");
            for (FilterMap map : model.getFilterMappings()) {
                String registration = "servletContext.getFilterRegistration(" + JavaSource.literal(map.getFilterName())
                        + ")";
                String dispatchers = dispatcherTypes(map.getDispatcherMapping());
                if (map.getURLPatterns().length > 0) {
                    src.line(registration + ".addMappingForUrlPatterns(" + dispatchers + ", true, "
                            + literals(map.getURLPatterns()) + ");");
                }
                if (map.getServletNames().length > 0) {
                    src.line(registration + ".addMappingForServletNames(" + dispatchers + ", true, "
                            + literals(map.getServletNames()) + ");");
                }
            }
        }
        src.close();

        if (model.getDisplayName() != null) {
            src.line("");
            src.line("@Override");
            src.open("public void customize(org.apache.catalina.Context context)");
            src.line("// <display-name>");
            src.line("context.setDisplayName(" + JavaSource.literal(model.getDisplayName()) + ");");
            src.close();
        }
        src.close();
        return src.toString();
    }

    private static List<String> contextParamNamesInDocumentOrder(Document document) {
        List<String> names = new ArrayList<>();
        for (Element child : Xml.children(document.getDocumentElement())) {
            if ("context-param".equals(Xml.name(child))) {
                for (Element e : Xml.children(child)) {
                    if ("param-name".equals(Xml.name(e))) {
                        names.add(Xml.text(e));
                    }
                }
            }
        }
        return names;
    }

    private static String dispatcherTypes(int mapping) {
        List<String> types = new ArrayList<>();
        // FilterMap のビット値と DispatcherType の対応
        if ((mapping & FilterMap.REQUEST) != 0) {
            types.add("REQUEST");
        }
        if ((mapping & FilterMap.FORWARD) != 0) {
            types.add("FORWARD");
        }
        if ((mapping & FilterMap.INCLUDE) != 0) {
            types.add("INCLUDE");
        }
        if ((mapping & FilterMap.ERROR) != 0) {
            types.add("ERROR");
        }
        if ((mapping & FilterMap.ASYNC) != 0) {
            types.add("ASYNC");
        }
        return "java.util.EnumSet.of(" + String.join(", ",
                types.stream().map(t -> "jakarta.servlet.DispatcherType." + t).toList()) + ")";
    }

    private static String literals(String[] values) {
        return String.join(", ", java.util.Arrays.stream(values).map(JavaSource::literal).toList());
    }
}
