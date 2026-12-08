package com.example.tomcat.codegen;

/** 生成コード用の小さな文字列ビルダ。 */
final class JavaSource {

    private final StringBuilder sb = new StringBuilder();
    private int indent;

    JavaSource line(String text) {
        if (!text.isEmpty()) {
            sb.append("    ".repeat(indent)).append(text);
        }
        sb.append('\n');
        return this;
    }

    JavaSource open(String text) {
        line(text + " {");
        indent++;
        return this;
    }

    JavaSource close() {
        indent--;
        return line("}");
    }

    @Override
    public String toString() {
        return sb.toString();
    }

    /** Java の文字列リテラルにする。 */
    static String literal(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
