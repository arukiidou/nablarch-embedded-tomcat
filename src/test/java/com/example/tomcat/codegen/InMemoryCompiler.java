package com.example.tomcat.codegen;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 生成したソースをテスト中にコンパイルして読み込む。 */
public final class InMemoryCompiler {

    private InMemoryCompiler() {
    }

    public static ClassLoader compile(Path sourceRoot, Path classesDir) throws IOException {
        List<String> args = new ArrayList<>(List.of("-d", classesDir.toString(), "-classpath",
                System.getProperty("java.class.path"), "-Xlint:all,-path", "-Werror", "-proc:none"));
        try (Stream<Path> files = Files.walk(sourceRoot)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(p -> args.add(p.toString()));
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int result = compiler.run(null, null, null, args.toArray(String[]::new));
        if (result != 0) {
            throw new IllegalStateException("javac failed for generated sources under " + sourceRoot);
        }
        return new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, InMemoryCompiler.class.getClassLoader());
    }
}
