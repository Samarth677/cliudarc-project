package com.cloudarc.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real HTTP, real files and real PDFBox extraction. Nothing is mocked. */
class LocalServerEndToEndTest {
    @TempDir
    static Path dir;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static LocalApp app;
    private static LocalServer server;
    private static Path samples;

    @BeforeAll
    static void start() throws Exception {
        samples = dir.resolve("samples");
        new SampleGenerator(samples).run();
        app = new LocalApp(dir.resolve("data"), samples, Clock.systemUTC());
        server = new LocalServer(app, 0, dir.resolve("no-web"), List.of("http://localhost:5173"));
    }

    @AfterAll
    static void stop() {
        server.close();
        app.close();
    }

    private static HttpResponse<String> send(String method, String path, byte[] body, String... headers)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        if (headers.length > 0) {
            b.headers(headers);
        }
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode uploadAndWait(String name, byte[] pdf, String type) throws Exception {
        HttpResponse<String> created = send("POST", "/api/documents/upload", Json.write(Map.of("filename", name,
                "contentType", "application/pdf", "sizeBytes", pdf.length, "documentType", type)).getBytes());
        assertEquals(201, created.statusCode(), created.body());
        JsonNode c = Json.read(created.body(), JsonNode.class);
        String url = c.at("/upload/url").asText();
        assertEquals(200, send("PUT", url, pdf).statusCode());
        assertEquals(409, send("PUT", url, pdf).statusCode(), "the upload link works once");
        String path = "/api/documents/" + c.at("/document/id").asText();
        for (int i = 0; i < 200; i++) {
            if (Json.read(send("GET", path + "/status", null).body(), JsonNode.class).get("terminal").asBoolean()) {
                return Json.read(send("GET", path, null).body(), JsonNode.class);
            }
            Thread.sleep(50);
        }
        return fail("processing did not finish");
    }

    @Test
    void extractsEveryFieldOfEverySampleCorrectly() throws Exception {
        for (JsonNode s : Json.read(Files.readString(samples.resolve("expected.json")), JsonNode.class)) {
            String file = s.get("file").asText();
            JsonNode d = uploadAndWait(file, Files.readAllBytes(samples.resolve(file)), s.get("type").asText());
            if (s.has("expectedError")) {
                assertEquals(s.get("expectedError").asText(), d.at("/error/code").asText(), file);
                continue;
            }
            assertEquals("COMPLETED", d.get("status").asText(), file);
            if (s.has("fields")) {
                s.get("fields").fields().forEachRemaining(f -> assertEquals(
                        f.getValue().isNull() ? "" : f.getValue().asText(),
                        d.at("/fields/" + f.getKey() + "/value").asText(), file + " " + f.getKey()));
                assertEquals(s.get("lineItems").size(), d.get("lineItems").size(), file);
            }
            if (s.has("keyValueCount")) {
                assertEquals(s.get("keyValueCount").asInt(), d.get("keyValues").size(), file);
            }
        }
    }

    @Test
    void uploadEditExportAndDownloadWorkTogether() throws Exception {
        byte[] pdf = Files.readAllBytes(samples.resolve("invoice-office-supplies.pdf"));
        JsonNode d = uploadAndWait("mine.pdf", pdf, "INVOICE");
        String path = "/api/documents/" + d.get("id").asText();
        assertTrue(Json.read(send("GET", path + "/text", null).body(), JsonNode.class).get("text").asText()
                .contains("Halden Office Supply LLC"));
        HttpResponse<String> edit = send("PATCH", path, ("{\"version\":" + d.get("version").asLong()
                + ",\"fields\":{\"customerName\":\"Corrected Name\"}}").getBytes());
        assertEquals(200, edit.statusCode(), edit.body());
        HttpResponse<String> csv = send("GET", path + "/export?format=csv", null);
        assertTrue(csv.body().contains("Corrected Name"));
        assertEquals("attachment; filename=\"mine.csv\"", csv.headers().firstValue("Content-Disposition").orElse(""));
        String link = Json.read(send("GET", path + "/content-url", null).body(), JsonNode.class).get("url").asText();
        assertEquals("application/pdf", send("GET", link, null).headers().firstValue("Content-Type").orElse(""));
        assertEquals(403, send("GET", link + "0", null).statusCode());
        assertEquals(204, send("DELETE", path, null).statusCode());
        assertEquals(404, send("GET", path, null).statusCode());
    }

    @Test
    void damagedAndEncryptedFilesFailWithAUsefulReason() throws Exception {
        assertEquals("NOT_A_PDF", uploadAndWait("fake.pdf", "hello".getBytes(), "INVOICE").at("/error/code").asText());
        assertEquals("PDF_UNREADABLE", uploadAndWait("bad.pdf", "%PDF-1.7\ngarbage".getBytes(), "INVOICE")
                .at("/error/code").asText());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
            doc.save(out);
        }
        assertEquals("PDF_ENCRYPTED", uploadAndWait("locked.pdf", out.toByteArray(), "INVOICE")
                .at("/error/code").asText());
    }

    @Test
    void otherWebsitesCannotCallTheLocalServer() throws Exception {
        assertEquals(403, send("POST", "/api/local/samples", null, "Origin", "https://evil.example").statusCode());
        HttpResponse<String> ok = send("OPTIONS", "/api/documents", null, "Origin", "http://localhost:5173");
        assertEquals("http://localhost:5173", ok.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
    }

    @Test
    void healthReportsLocalModeAndConfigAdmitsTextractIsOff() throws Exception {
        assertEquals("local", Json.read(send("GET", "/api/health", null).body(), JsonNode.class).get("mode").asText());
        JsonNode config = Json.read(send("GET", "/api/config", null).body(), JsonNode.class);
        config.at("/runtime/integrations").forEach(i -> assertEquals(false, i.get("active").asBoolean()));
        assertEquals(false, config.at("/runtime/ocrAvailable").asBoolean());
    }
}
