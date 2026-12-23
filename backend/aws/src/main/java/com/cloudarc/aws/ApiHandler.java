package com.cloudarc.aws;

import com.cloudarc.core.api.ApiRequest;
import com.cloudarc.core.api.ApiResponse;
import com.cloudarc.core.api.ApiRouter;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Adapts API Gateway HTTP API events (payload format 2.0) to the shared router. */
public final class ApiHandler extends JsonHandler {
    private final ApiRouter router;

    public ApiHandler() {
        this(AwsApp.router());
    }

    ApiHandler(ApiRouter router) {
        this.router = router;
    }

    @Override
    Object handle(JsonNode e) {
        Map<String, String> query = new HashMap<>();
        e.path("queryStringParameters").fields().forEachRemaining(q -> query.put(q.getKey(), q.getValue().asText()));
        String body = e.path("body").isTextual() ? e.get("body").asText() : null;
        if (body != null && e.path("isBase64Encoded").asBoolean()) {
            body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
        }
        ApiResponse r = router.handle(new ApiRequest(e.at("/requestContext/http/method").asText(),
                e.path("rawPath").asText(), query, body, e.at("/requestContext/requestId").asText()));
        return Map.of("statusCode", r.status(), "headers", r.headers(), "body", r.body());
    }
}
