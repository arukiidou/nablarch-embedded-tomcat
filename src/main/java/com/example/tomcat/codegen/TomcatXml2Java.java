package com.example.tomcat.codegen;

import java.nio.file.Path;

/**
 * コマンドライン入口。
 *
 * <pre>
 * java -cp ... com.example.tomcat.codegen.TomcatXml2Java \
 *     --server-xml src/main/tomcat/server.xml \
 *     --web-xml src/main/webapp/WEB-INF/web.xml \
 *     --package com.example.generated.tomcat \
 *     --output target/generated-sources/tomcat
 * </pre>
 * 範囲外の要素があると終了コード 2 で終わる。
 */
public final class TomcatXml2Java {

    private TomcatXml2Java() {
    }

    public static void main(String[] args) throws Exception {
        Path serverXml = null;
        Path webXml = null;
        String packageName = null;
        Path output = null;
        for (int i = 0; i < args.length; i++) {
            String value = (i + 1 < args.length) ? args[i + 1] : null;
            switch (args[i]) {
                case "--server-xml" -> serverXml = Path.of(require(args[i], value));
                case "--web-xml" -> webXml = Path.of(require(args[i], value));
                case "--package" -> packageName = require(args[i], value);
                case "--output" -> output = Path.of(require(args[i], value));
                default -> usage("Unknown argument: " + args[i]);
            }
            i++;
        }
        if (packageName == null || output == null || (serverXml == null && webXml == null)) {
            usage("--package, --output and at least one of --server-xml / --web-xml are required");
        }
        try {
            if (serverXml != null) {
                System.out.println("Generated " + ServerXmlCodeGenerator.generate(serverXml, output, packageName));
            }
            if (webXml != null) {
                System.out.println("Generated " + WebXmlCodeGenerator.generate(webXml, output, packageName));
            }
        } catch (UnsupportedConfigurationException e) {
            System.err.println("Unsupported configuration: " + e.getMessage());
            System.exit(2);
        }
    }

    private static String require(String option, String value) {
        if (value == null) {
            usage(option + " needs a value");
        }
        return value;
    }

    private static void usage(String message) {
        System.err.println(message);
        System.err.println("Usage: TomcatXml2Java [--server-xml <file>] [--web-xml <file>] --package <name> --output <dir>");
        System.exit(1);
    }
}
