package com.cloudarc.core.api;

import java.util.Map;

/** Transport-neutral request, so the JDK server and API Gateway share one router. */
public record ApiRequest(String method, String path, Map<String, String> query, String body, String requestId) {
}
