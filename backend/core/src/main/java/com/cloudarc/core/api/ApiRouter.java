package com.cloudarc.core.api;

import com.cloudarc.core.error.CloudArcException;
import com.cloudarc.core.error.NotFoundException;
import com.cloudarc.core.error.ValidationException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.service.DocumentService;
import com.cloudarc.core.service.Exporter;
import com.cloudarc.core.service.QueryService;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The REST API. Both operating modes serve this exact code; see docs/openapi.yaml for the contract. */
public final class ApiRouter {
    private static final Logger LOG = Logger.getLogger(ApiRouter.class.getName());
    private static final Pattern DOCUMENT = Pattern.compile("/api/documents/([^/]+)(?:/([a-z-]+))?");
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private final DocumentService documents;
    private final QueryService queries;
    private final RuntimeInfo info;

    public ApiRouter(DocumentService documents, QueryService queries, RuntimeInfo info) {
        this.documents = documents;
        this.queries = queries;
        this.info = info;
    }

    public ApiResponse handle(ApiRequest request) {
        try {
            return route(request);
        } catch (CloudArcException e) {
            return error(e.httpStatus(), e.code(), e.getMessage(),
                    e instanceof ValidationException v ? v.field() : null, request.requestId());
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "Unhandled error, requestId=" + request.requestId(), e);
            return error(500, "INTERNAL_ERROR", "Something went wrong. Try again.", null, request.requestId());
        }
    }

    public static ApiResponse error(int status, String code, String message, String field, String requestId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("field", field);
        body.put("requestId", requestId);
        return ApiResponse.json(status, Map.of("error", body));
    }

    private ApiResponse route(ApiRequest r) {
        switch (r.method() + " " + r.path()) {
            case "GET /api/health":
                return ApiResponse.json(200, Map.of("status", "ok", "mode", info.mode(), "version", info.version()));
            case "GET /api/config":
                return config();
            case "GET /api/dashboard/stats":
                return ApiResponse.json(200, queries.stats(integer(r.query(), "days", 14)));
            case "GET /api/documents":
                return ApiResponse.json(200, queries.search(new QueryService.Query(r.query().get("search"),
                        status(r.query().get("status")),
                        blank(r.query().get("type")) ? null : DocumentType.parse(r.query().get("type")),
                        r.query().getOrDefault("sort", "createdAt"),
                        "asc".equalsIgnoreCase(r.query().get("order")),
                        integer(r.query(), "page", 1), integer(r.query(), "pageSize", 20))));
            case "POST /api/documents/upload":
                return upload(r);
            default:
                break;
        }
        Matcher m = DOCUMENT.matcher(r.path());
        if (!m.matches()) {
            throw new NotFoundException("No such endpoint.");
        }
        String id = m.group(1);
        if (!UUID.matcher(id).matches()) {
            throw new NotFoundException("No document has this ID.");
        }
        String action = m.group(2) == null ? "" : m.group(2);
        return switch (r.method() + " " + action) {
            case "GET " -> ApiResponse.json(200, view(documents.get(id)));
            case "PATCH " -> ApiResponse.json(200, view(documents.edit(id, parseEdit(r.body()))));
            case "DELETE " -> {
                documents.delete(id);
                yield ApiResponse.empty(204);
            }
            case "GET status" -> ApiResponse.json(200, statusView(documents.get(id)));
            case "GET text" -> ApiResponse.json(200, documents.text(id));
            case "GET content-url" -> ApiResponse.json(200, documents.contentUrl(id));
            case "POST retry" -> ApiResponse.json(202, view(documents.retry(id)));
            case "GET export" -> export(id, r.query().getOrDefault("format", "json"));
            default -> throw new CloudArcException(405, "METHOD_NOT_ALLOWED", "This method is not supported here.");
        };
    }

    private ApiResponse config() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runtime", info);
        body.put("documentTypes", Arrays.stream(DocumentType.values()).map(t -> Map.of("id", t.name(),
                "label", t.label(), "structuredFields", t.hasStructuredFields())).toList());
        return ApiResponse.json(200, body);
    }

    private ApiResponse upload(ApiRequest r) {
        JsonNode b = body(r.body());
        String type = text(b, "documentType");
        if (type == null) {
            throw new ValidationException("documentType", "is required");
        }
        JsonNode size = b.get("sizeBytes");
        if (size == null || !size.canConvertToLong()) {
            throw new ValidationException("sizeBytes", "is required");
        }
        DocumentService.NewUpload u = documents.createUpload(text(b, "filename"), text(b, "contentType"),
                size.asLong(), DocumentType.parse(type), false);
        return ApiResponse.json(201, Map.of("document", view(u.document()), "upload", u.upload()));
    }

    private ApiResponse export(String id, String format) {
        DocumentRecord d = documents.get(id);
        if (d.status() != DocumentStatus.COMPLETED) {
            throw new com.cloudarc.core.error.ConflictException("Only completed documents can be exported.");
        }
        String name = d.filename().replaceAll("(?i)\\.pdf$", "").replaceAll("[^A-Za-z0-9._-]+", "_");
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "json" -> ApiResponse.download(Exporter.json(d), "application/json", name + ".json");
            case "csv" -> ApiResponse.download(Exporter.csv(d), "text/csv", name + ".csv");
            default -> throw new ValidationException("format", "must be json or csv");
        };
    }

    /** The record as clients see it: storage keys stay private, derived duration is added. */
    static Map<String, Object> view(DocumentRecord d) {
        Map<String, Object> out = Json.MAPPER.convertValue(d,
                new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() { });
        out.remove("objectKey");
        out.put("hasText", out.remove("textKey") != null);
        out.put("processingMillis", d.processingMillis());
        return out;
    }

    private static Map<String, Object> statusView(DocumentRecord d) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", d.id());
        out.put("status", d.status());
        out.put("terminal", d.status().isTerminal());
        out.put("attempt", d.attempt());
        out.put("error", d.error());
        out.put("timeline", d.timeline());
        out.put("processingMillis", d.processingMillis());
        return out;
    }

    private static DocumentService.Edit parseEdit(String raw) {
        JsonNode b = body(raw);
        Map<FieldName, String> fields = new EnumMap<>(FieldName.class);
        JsonNode f = b.get("fields");
        if (f != null) {
            if (!f.isObject()) {
                throw new ValidationException("fields", "must be an object");
            }
            f.fields().forEachRemaining(e -> fields.put(FieldName.fromJson(e.getKey()),
                    e.getValue().isNull() ? null : e.getValue().asText()));
        }
        List<LineItem> items = null;
        JsonNode l = b.get("lineItems");
        if (l != null && !l.isNull()) {
            if (!l.isArray()) {
                throw new ValidationException("lineItems", "must be an array");
            }
            items = new ArrayList<>();
            for (JsonNode n : l) {
                items.add(new LineItem(text(n, "description"), text(n, "quantity"), text(n, "unitPrice"),
                        text(n, "amount"), null));
            }
        }
        JsonNode version = b.get("version");
        String type = text(b, "type");
        return new DocumentService.Edit(version == null || !version.canConvertToLong() ? null : version.asLong(),
                type == null ? null : DocumentType.parse(type), fields, items);
    }

    private static JsonNode body(String raw) {
        try {
            JsonNode n = raw == null || raw.isBlank() ? null : Json.MAPPER.readTree(raw);
            if (n != null && n.isObject()) {
                return n;
            }
        } catch (JsonProcessingException e) {
            // Reported below; the parser's message can echo input, so it is not passed on.
        }
        throw new ValidationException("body", "must be a JSON object");
    }

    private static String text(JsonNode n, String key) {
        JsonNode v = n.get(key);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static DocumentStatus status(String raw) {
        if (blank(raw)) {
            return null;
        }
        try {
            return DocumentStatus.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ValidationException("status", "is not a known status");
        }
    }

    private static int integer(Map<String, String> query, String key, int fallback) {
        String raw = query.get(key);
        try {
            return blank(raw) ? fallback : Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new ValidationException(key, "must be a whole number");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
