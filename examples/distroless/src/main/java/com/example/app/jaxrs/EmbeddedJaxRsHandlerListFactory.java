package com.example.app.jaxrs;

import java.util.List;
import nablarch.fw.Handler;
import nablarch.fw.jaxrs.BodyConvertHandler;
import nablarch.fw.jaxrs.JaxRsBeanValidationHandler;
import nablarch.fw.jaxrs.JaxRsHandlerListFactory;
import nablarch.fw.web.HttpRequest;
import nablarch.integration.jaxrs.jackson.Jackson2BodyConverter;

/**
 * 組み込み Tomcat 用の JAX-RS ハンドラリスト。
 *
 * <p>組み込み Tomcat には JAX-RS の実装（Jersey など）が無いため、{@code JerseyJaxRsHandlerListFactory} の代わりに使う。
 * JSON のボディ変換と Bean Validation だけを構成する（XML、form-urlencoded、multipart は対象外）。
 */
public class EmbeddedJaxRsHandlerListFactory implements JaxRsHandlerListFactory {

    @Override
    public List<Handler<HttpRequest, ?>> createObject() {
        BodyConvertHandler bodyConvertHandler = new BodyConvertHandler();
        bodyConvertHandler.addBodyConverter(new Jackson2BodyConverter());
        return List.of(bodyConvertHandler, new JaxRsBeanValidationHandler());
    }
}
