package com.example.app.action;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import nablarch.fw.web.HttpRequest;
import nablarch.fw.web.HttpResponse;

/** 起動確認とグレースフルシャットダウン検証用のリソース。 */
@Path("/")
public class HelloAction {

    @GET
    @Path("hello")
    public HttpResponse hello(HttpRequest request) {
        return text(request);
    }

    /** 1.5 秒かかる。SIGTERM を送ったときに処理中のリクエストを作るために使う。 */
    @GET
    @Path("slow")
    public HttpResponse slow(HttpRequest request) throws InterruptedException {
        Thread.sleep(1500);
        return text(request);
    }

    private static HttpResponse text(HttpRequest request) {
        return new HttpResponse(200)
                .setContentType("text/plain;charset=UTF-8")
                .write("nablarch:" + request.getMethod() + " " + request.getRequestPath());
    }
}
