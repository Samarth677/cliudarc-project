package com.cloudarc.core.api;

import com.cloudarc.core.util.Json;
import java.util.Map;

public record ApiResponse(int status, Map<String, String> headers, String body) {
    public static ApiResponse json(int status, Object body) {
        return new ApiResponse(status, Map.of("Content-Type", "application/json; charset=utf-8",
                "Cache-Control", "no-store"), Json.write(body));
    }

    public static ApiResponse empty(int status) {
        return new ApiResponse(status, Map.of(), "");
    }

    public static ApiResponse download(String body, String contentType, String filename) {
        return new ApiResponse(200, Map.of("Content-Type", contentType + "; charset=utf-8",
                "Content-Disposition", "attachment; filename=\"" + filename + "\"",
                "Cache-Control", "no-store"), body);
    }
}
