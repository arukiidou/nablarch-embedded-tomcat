package com.example.tomcat.runtime;

import jakarta.servlet.ServletContext;
import org.apache.catalina.Context;

/**
 * web.xml から生成されるクラスが実装するインタフェース。
 *
 * <p>Spring Boot の {@code ServletContextInitializer} と同じく、web.xml の内容をコードで登録する。
 * {@link #onStartup(ServletContext)} は Servlet 標準 API だけで書き、
 * Servlet API で表せない設定（display-name など）だけを {@link #customize(Context)} に置く。</p>
 */
public interface WebXmlInitializer {

    /**
     * Context 起動中（ServletContainerInitializer の呼び出し時点）に実行する登録処理。
     *
     * @param servletContext 登録先
     * @throws Exception 登録に失敗した場合
     */
    void onStartup(ServletContext servletContext) throws Exception;

    /**
     * Context を Host に追加する前に実行する Tomcat 固有の設定。
     *
     * @param context 設定対象
     */
    default void customize(Context context) {
    }
}
