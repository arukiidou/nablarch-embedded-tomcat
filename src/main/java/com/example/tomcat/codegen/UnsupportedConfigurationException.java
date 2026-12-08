package com.example.tomcat.codegen;

/** MVP の変換範囲外の要素・属性が XML に含まれていたことを表す。 */
public class UnsupportedConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public UnsupportedConfigurationException(String message) {
        super(message);
    }
}
