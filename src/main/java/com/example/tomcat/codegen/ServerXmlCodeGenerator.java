package com.example.tomcat.codegen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import org.apache.catalina.startup.Catalina;

/**
 * server.xml から Java ソースを生成する。
 *
 * <p>生成そのものは Tomcat 標準の機能（{@code catalina -generateCode}。Digester が server.xml を読みながら
 * 同等の Java コードを書き出す）に任せる。このクラスが足すのは次の3点だけ。</p>
 * <ol>
 * <li>生成前に MVP の変換範囲を検査する（{@link ServerXmlScope}）</li>
 * <li>Tomcat が警告ログだけで済ませる失敗（読み込みエラー等）を例外にする</li>
 * <li>パッケージ名をディレクトリ階層に展開する（Tomcat はパッケージ名をそのまま1つのディレクトリ名にする）</li>
 * </ol>
 * <p>生成クラスは {@link Catalina.ServerXml} を実装する {@code <package>.ServerXml}。</p>
 */
public final class ServerXmlCodeGenerator {

    private ServerXmlCodeGenerator() {
    }

    /**
     * @param serverXml   入力の server.xml
     * @param outputRoot  生成先のソースルート（例: target/generated-sources/tomcat）
     * @param packageName 生成クラスのパッケージ
     * @return 生成したファイル
     * @throws IOException 入出力に失敗した場合
     */
    public static Path generate(Path serverXml, Path outputRoot, String packageName) throws IOException {
        Path input = serverXml.toAbsolutePath().normalize();
        ServerXmlScope.check(Xml.parse(input));

        Path work = Files.createTempDirectory("server-xml-codegen");
        try {
            GeneratingCatalina catalina = new GeneratingCatalina();
            catalina.setConfigFile(input.toString());
            catalina.setGenerateCode(true);
            catalina.setGeneratedCodeLocation(work.toFile());
            catalina.setGeneratedCodePackage(packageName);
            catalina.parse();
            if (catalina.getServer() == null) {
                throw new IllegalStateException("Tomcat failed to read " + input + " (see the log above)");
            }

            // Tomcat は <location>/<package名そのまま>/ServerXml.java に書く
            Path generated = work.resolve(packageName).resolve("ServerXml.java");
            if (!Files.isRegularFile(generated)) {
                throw new IllegalStateException("Tomcat did not generate " + generated);
            }
            Path target = outputRoot.resolve(packageName.replace('.', '/')).resolve("ServerXml.java");
            Files.createDirectories(target.getParent());
            String header = "// Generated from " + input.getFileName() + " by Tomcat's Catalina -generateCode. Do not edit."
                    + System.lineSeparator();
            Files.writeString(target, header + Files.readString(generated, StandardCharsets.UTF_8),
                    StandardCharsets.UTF_8);
            return target;
        } finally {
            deleteRecursively(work);
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    /** Catalina の protected な parseServerXml を、起動せずに呼ぶための派生クラス。 */
    private static final class GeneratingCatalina extends Catalina {
        void parse() {
            parseServerXml(true);
        }
    }
}
