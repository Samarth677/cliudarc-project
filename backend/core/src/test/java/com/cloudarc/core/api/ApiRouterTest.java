package com.cloudarc.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cloudarc.core.InMemory;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.TransferUrls;
import com.cloudarc.core.port.WorkflowLauncher;
import com.cloudarc.core.service.DocumentService;
import com.cloudarc.core.service.IngestService;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.service.QueryService;
import com.cloudarc.core.service.UploadRules;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ApiRouterTest {
    private static final Clock CLOCK = Clock.systemUTC();
    private final InMemory.Repository repository = new InMemory.Repository();
    private final InMemory.Objects objects = new InMemory.Objects();
    private final TransferUrls urls = mock(TransferUrls.class);
    private final WorkflowLauncher launcher = mock(WorkflowLauncher.class);
    private ApiRouter router;

    @BeforeEach
    void setUp() {
        when(urls.upload(any())).thenReturn(new TransferUrls.Ticket("PUT", "https://upload.example", Map.of(),
                Instant.now()));
        router = routerOver(repository);
    }

    private ApiRouter routerOver(DocumentRepository r) {
        return new ApiRouter(new DocumentService(r, objects, urls, launcher, UploadRules.DEFAULT, CLOCK),
                new QueryService(r, CLOCK), new RuntimeInfo("local", "test", "e", false, 1, 1, 1, List.of()));
    }

    private ApiResponse call(String method, String path, Map<String, String> query, String body) {
        return router.handle(new ApiRequest(method, path, query, body, "req-1"));
    }

    private static JsonNode json(ApiResponse r) {
        return Json.read(r.body(), JsonNode.class);
    }

    private String upload(String name, String type) {
        ApiResponse r = call("POST", "/api/documents/upload", Map.of(), Json.write(Map.of("filename", name,
                "contentType", "application/pdf", "sizeBytes", 100, "documentType", type)));
        assertEquals(201, r.status(), r.body());
        return json(r).at("/document/id").asText();
    }

    private void complete(String id, String vendor, double confidence) {
        objects.put("uploads/" + id + ".pdf", "%PDF-1.7".getBytes(), "application/pdf");
        new IngestService(repository, objects, launcher, UploadRules.DEFAULT, CLOCK).onObjectCreated(id);
        ProcessingService p = new ProcessingService(repository, objects, CLOCK);
        p.begin(id, 1);
        p.extracting(id, 1);
        p.validating(id, 1);
        p.complete(id, 1, new Extraction("e", Extraction.ConfidenceMethod.RULE_SCORE, 1, "hello", Map.of(
                FieldName.VENDOR_NAME, FieldValue.extracted(vendor, confidence)), List.of(), List.of()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{} | documentType",
        "{\"documentType\":\"POEM\",\"sizeBytes\":1} | documentType",
        "{\"documentType\":\"INVOICE\"} | sizeBytes",
        "{\"documentType\":\"INVOICE\",\"sizeBytes\":5} | filename",
        "{\"documentType\":\"INVOICE\",\"sizeBytes\":5,\"filename\":\"a.exe\",\"contentType\":\"application/pdf\"} | filename",
        "{\"documentType\":\"INVOICE\",\"sizeBytes\":5,\"filename\":\"a.pdf\",\"contentType\":\"text/html\"} | contentType",
        "{\"documentType\":\"INVOICE\",\"sizeBytes\":0,\"filename\":\"a.pdf\",\"contentType\":\"application/pdf\"} | sizeBytes",
        "{\"documentType\":\"INVOICE\",\"sizeBytes\":999999999,\"filename\":\"a.pdf\",\"contentType\":\"application/pdf\"} | sizeBytes",
        "not json | body", "[] | body"})
    void rejectsBadUploads(String body, String field) {
        ApiResponse r = call("POST", "/api/documents/upload", Map.of(), body);
        assertEquals(400, r.status());
        assertEquals("VALIDATION_FAILED", json(r).at("/error/code").asText());
        assertEquals(field, json(r).at("/error/field").asText());
        assertEquals("req-1", json(r).at("/error/requestId").asText());
        assertTrue(repository.data.isEmpty());
    }

    @Test
    void uploadStripsPathsAndKeepsStorageKeysPrivate() {
        String id = upload("..\\..\\etc/evil<b>.pdf", "INVOICE");
        JsonNode d = json(call("GET", "/api/documents/" + id, Map.of(), null));
        assertEquals("evil_b_.pdf", d.get("filename").asText());
        assertEquals("PENDING_UPLOAD", d.get("status").asText());
        assertFalse(d.has("objectKey"));
        assertFalse(d.has("textKey"));
    }

    @Test
    void searchesFiltersSortsAndPages() {
        complete(upload("beta.pdf", "INVOICE"), "Zed Ltd", 0.5);
        complete(upload("alpha.pdf", "RECEIPT"), "Acme", 0.9);
        upload("gamma.pdf", "INVOICE");
        JsonNode byName = json(call("GET", "/api/documents", Map.of("sort", "filename", "order", "asc",
                "pageSize", "2"), null));
        assertEquals(3, byName.get("total").asInt());
        assertEquals("alpha.pdf", byName.at("/items/0/filename").asText());
        assertEquals("beta.pdf", byName.at("/items/1/filename").asText());
        assertEquals("gamma.pdf", json(call("GET", "/api/documents", Map.of("sort", "filename", "order", "asc",
                "page", "2", "pageSize", "2"), null)).at("/items/0/filename").asText());
        assertEquals(1, json(call("GET", "/api/documents", Map.of("search", "ZED"), null)).get("total").asInt());
        assertEquals(2, json(call("GET", "/api/documents", Map.of("status", "COMPLETED"), null)).get("total").asInt());
        assertEquals(1, json(call("GET", "/api/documents", Map.of("type", "RECEIPT"), null)).get("total").asInt());
        assertEquals("alpha.pdf", json(call("GET", "/api/documents", Map.of("sort", "confidence"), null))
                .at("/items/0/filename").asText());
        assertEquals(400, call("GET", "/api/documents", Map.of("sort", "nope"), null).status());
        assertEquals(400, call("GET", "/api/documents", Map.of("page", "x"), null).status());
    }

    @Test
    void statsAreComputedFromRecordsAndEmptyAveragesAreNull() {
        JsonNode empty = json(call("GET", "/api/dashboard/stats", Map.of(), null));
        assertTrue(empty.get("averageConfidence").isNull());
        assertEquals(14, empty.get("trend").size());
        complete(upload("a.pdf", "INVOICE"), "A", 0.6);
        complete(upload("b.pdf", "INVOICE"), "B", 0.8);
        upload("c.pdf", "INVOICE");
        JsonNode s = json(call("GET", "/api/dashboard/stats", Map.of(), null));
        assertEquals(3, s.get("total").asInt());
        assertEquals(2, s.get("completed").asInt());
        assertEquals(1, s.get("pending").asInt());
        assertEquals(0.7, s.get("averageConfidence").asDouble(), 1e-9);
        assertEquals(2, s.get("trend").get(13).get("completed").asInt());
    }

    @Test
    void editsAndExports() {
        String id = upload("a.pdf", "INVOICE");
        complete(id, "Acme, Inc", 0.9);
        long version = repository.find(id).orElseThrow().version();
        ApiResponse r = call("PATCH", "/api/documents/" + id, Map.of(), "{\"version\":" + version
                + ",\"fields\":{\"invoiceNumber\":\"=1+1\",\"vendorName\":null},\"lineItems\":[{\"description\":\"X\",\"amount\":\"2.00\"},{}]}");
        assertEquals(200, r.status(), r.body());
        assertEquals("MANUAL", json(r).at("/fields/invoiceNumber/source").asText());
        assertTrue(json(r).at("/fields/vendorName").isMissingNode());
        assertEquals(1, json(r).get("lineItems").size());
        ApiResponse csv = call("GET", "/api/documents/" + id + "/export", Map.of("format", "csv"), null);
        assertTrue(csv.body().contains(",'=1+1,"), csv.body());
        assertTrue(json(call("GET", "/api/documents/" + id + "/export", Map.of(), null))
                .at("/fields/vendorName").isNull());
        assertEquals(400, call("PATCH", "/api/documents/" + id, Map.of(), "{\"version\":" + (version + 1)
                + ",\"fields\":{\"dueDate\":\"soon\"}}").status());
        assertEquals(409, call("PATCH", "/api/documents/" + id, Map.of(), "{\"version\":1,\"fields\":{}}").status());
        assertEquals(400, call("PATCH", "/api/documents/" + id, Map.of(), "{\"fields\":{\"hack\":\"1\"}}").status());
    }

    @Test
    void usesTheRightStatusCodes() {
        String id = upload("a.pdf", "GENERAL");
        assertEquals(200, call("GET", "/api/documents/" + id + "/status", Map.of(), null).status());
        assertEquals(409, call("POST", "/api/documents/" + id + "/retry", Map.of(), null).status());
        assertEquals(409, call("GET", "/api/documents/" + id + "/export", Map.of(), null).status());
        assertEquals(404, call("GET", "/api/documents/" + id + "/text", Map.of(), null).status());
        assertEquals(405, call("PUT", "/api/documents/" + id, Map.of(), null).status());
        assertEquals(204, call("DELETE", "/api/documents/" + id, Map.of(), null).status());
        assertEquals(404, call("GET", "/api/documents/" + id, Map.of(), null).status());
        assertEquals(404, call("GET", "/api/documents/not-a-uuid", Map.of(), null).status());
        assertEquals(404, call("GET", "/api/nope", Map.of(), null).status());
        assertEquals("ok", json(call("GET", "/api/health", Map.of(), null)).get("status").asText());
    }

    @Test
    void internalErrorsDoNotLeakDetails() {
        DocumentRepository broken = mock(DocumentRepository.class);
        when(broken.listNewest(any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new IllegalStateException("table arn:aws:secret"));
        ApiResponse r = routerOver(broken).handle(new ApiRequest("GET", "/api/documents", Map.of(), null, "r"));
        assertEquals(500, r.status());
        assertFalse(r.body().contains("secret"));
    }

    @Test
    void completedStatusIsReportedAsTerminal() {
        String id = upload("a.pdf", "INVOICE");
        complete(id, "A", 0.9);
        JsonNode s = json(call("GET", "/api/documents/" + id + "/status", Map.of(), null));
        assertTrue(s.get("terminal").asBoolean());
        assertEquals(DocumentStatus.COMPLETED.name(), s.get("status").asText());
        assertEquals(DocumentType.INVOICE, repository.find(id).orElseThrow().type());
    }
}
