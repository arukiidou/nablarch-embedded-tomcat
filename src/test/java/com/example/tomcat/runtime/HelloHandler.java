package com.example.tomcat.runtime;

import nablarch.fw.ExecutionContext;
import nablarch.fw.web.HttpRequest;
import nablarch.fw.web.HttpRequestHandler;
import nablarch.fw.web.HttpResponse;

/** E2Eテスト用: Nablarch のハンドラキューまで届いたことを返す。 */
public class HelloHandler implements HttpRequestHandler {

    @Override
    public HttpResponse handle(HttpRequest request, ExecutionContext context) {
        if (request.getRequestPath().startsWith("/slow")) {
            sleep(1500); // グレースフルシャットダウンの検証用: 処理中のリクエストを作る
        }
        return new HttpResponse(200)
                .setContentType("text/plain;charset=UTF-8")
                .write("nablarch:" + request.getMethod() + " " + request.getRequestPath());
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
