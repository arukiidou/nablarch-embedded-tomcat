package com.example.app.jaxrs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import nablarch.core.message.ApplicationException;
import nablarch.core.message.Message;
import nablarch.core.validation.ValidationResultMessage;
import nablarch.fw.ExecutionContext;
import nablarch.fw.jaxrs.ErrorResponseBuilder;
import nablarch.fw.web.HttpRequest;
import nablarch.fw.web.HttpResponse;

/** バリデーションエラー（{@link ApplicationException}）を 400 と JSON のメッセージ一覧で返す。それ以外は既定の動作。 */
public class JsonErrorResponseBuilder extends ErrorResponseBuilder {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public HttpResponse build(HttpRequest request, ExecutionContext context, Throwable throwable) {
        if (!(throwable instanceof ApplicationException e)) {
            return super.build(request, context, throwable);
        }
        List<Map<String, String>> errors = e.getMessages().stream()
                .map(JsonErrorResponseBuilder::toMap)
                .sorted(Comparator.comparing((Map<String, String> m) -> m.get("field")))
                .toList();
        try {
            return new HttpResponse(400)
                    .setContentType("application/json;charset=UTF-8")
                    .write(MAPPER.writeValueAsString(Map.of("errors", errors)));
        } catch (JsonProcessingException ex) {
            // ErrorResponseBuilder の中では例外を投げない（JaxRsResponseHandler のドキュメントの注意事項）
            return new HttpResponse(400);
        }
    }

    private static Map<String, String> toMap(Message message) {
        String field = message instanceof ValidationResultMessage v ? v.getPropertyName() : "";
        Map<String, String> map = new LinkedHashMap<>();
        map.put("field", field);
        map.put("message", message.formatMessage());
        return map;
    }
}
