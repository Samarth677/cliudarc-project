package com.cloudarc.local;

import com.cloudarc.core.api.ApiRequest;
import com.cloudarc.core.api.ApiResponse;
import com.cloudarc.core.api.ApiRouter;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * HTTP front door for local mode, on the JDK's own server. It binds to loopback only, because there is no sign-in.
 * API calls go to the shared router; this class adds file transfer, sample loading and the built web app.
 */
final class LocalServer implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(LocalServer.class.getName());
    private static final int MAX_JSON_BYTES = 1024 * 1024;
    private static final String FILES = "/api/local/files/";
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "mjs", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "svg", "image/svg+xml", "woff2", "font/woff2",
            "json", "application/json", "png", "image/png");

    private final LocalApp app;
    private final Path webDir;
    private final List<String> allowedOrigins;
    private final HttpServer server;
    private final ExecutorService threads = Executors.newFixedThreadPool(16);

    LocalServer(LocalApp app, int port, Path webDir, List<String> allowedOrigins) throws IOException {
        this.app = app;
        this.webDir = webDir.toAbsolutePath().normalize();
        this.allowedOrigins = allowedOrigins;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange x) {
        String requestId = UUID.randomUUID().toString();
        try (x) {
            try {
                String path = x.getRequestURI().getPath();
                x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
                x.getResponseHeaders().set("X-Request-Id", requestId);
                if (!originAllowed(x)) {
                    send(x, ApiRouter.error(403, "ORIGIN_NOT_ALLOWED", "This origin is not allowed.", null, requestId));
                } else if ("OPTIONS".equals(x.getRequestMethod())) {
                    send(x, ApiResponse.empty(204));
                } else if (path.startsWith(FILES)) {
                    transfer(x, path.substring(FILES.length()), requestId);
                } else if (path.equals("/api/local/samples") && "POST".equals(x.getRequestMethod())) {
                    send(x, ApiResponse.json(202, Map.of("queued", app.loadSamples())));
                } else if (path.startsWith("/api/")) {
                    api(x, path, requestId);
                } else {
                    page(x, path);
                }
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, "Request failed, requestId=" + requestId, e);
                send(x, ApiRouter.error(500, "INTERNAL_ERROR", "Something went wrong. Try again.", null, requestId));
            }
        } catch (IOException e) {
            LOG.fine("Client went away: " + e.getMessage());
        }
    }

    /**
     * Rejects browser requests from other sites, and requests that reached loopback through someone else's DNS
     * name. Tools such as curl send no Origin and use localhost, so they are unaffected.
     */
    private boolean originAllowed(HttpExchange x) {
        String host = x.getRequestHeaders().getFirst("Host");
        if (host == null || !host.matches("(localhost|127\\.0\\.0\\.1)(:\\d+)?")) {
            return false;
        }
        String origin = x.getRequestHeaders().getFirst("Origin");
        if (origin == null || origin.equals("http://" + host)) {
            return true;
        }
        if (!allowedOrigins.contains(origin)) {
            return false;
        }
        Headers h = x.getResponseHeaders();
        h.set("Access-Control-Allow-Origin", origin);
        h.set("Vary", "Origin");
        h.set("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE");
        h.set("Access-Control-Allow-Headers", "Content-Type");
        h.set("Access-Control-Expose-Headers", "Content-Disposition");
        return true;
    }

    private void api(HttpExchange x, String path, String requestId) throws IOException {
        byte[] body = x.getRequestBody().readNBytes(MAX_JSON_BYTES + 1);
        if (body.length > MAX_JSON_BYTES) {
            send(x, ApiRouter.error(413, "BODY_TOO_LARGE", "The request is too large.", null, requestId));
            return;
        }
        send(x, app.router.handle(new ApiRequest(x.getRequestMethod(), path, query(x),
                new String(body, StandardCharsets.UTF_8), requestId)));
    }

    /** The local stand-in for S3: accepts the PDF, then raises the same "object created" event S3 would. */
    private void transfer(HttpExchange x, String id, String requestId) throws IOException {
        Map<String, String> q = query(x);
        String method = x.getRequestMethod();
        if (!app.urls.valid(method, id, q.get("expires"), q.get("signature"))) {
            send(x, ApiRouter.error(403, "LINK_EXPIRED", "This link is invalid or has expired.", null, requestId));
            return;
        }
        Optional<DocumentRecord> record = app.repository.find(id);
        if (record.isEmpty()) {
            send(x, ApiRouter.error(404, "NOT_FOUND", "No document has this ID.", null, requestId));
            return;
        }
        if ("GET".equals(method)) {
            Optional<byte[]> pdf = app.objects.get(record.get().objectKey());
            if (pdf.isEmpty()) {
                send(x, ApiRouter.error(404, "NOT_FOUND", "The file is missing.", null, requestId));
                return;
            }
            x.getResponseHeaders().set("Content-Type", "application/pdf");
            x.getResponseHeaders().set("Cache-Control", "private, no-store");
            x.sendResponseHeaders(200, pdf.get().length == 0 ? -1 : pdf.get().length);
            x.getResponseBody().write(pdf.get());
            return;
        }
        if (record.get().status() != DocumentStatus.PENDING_UPLOAD) {
            send(x, ApiRouter.error(409, "CONFLICT", "This document has already been uploaded.", null, requestId));
            return;
        }
        byte[] body = x.getRequestBody().readNBytes((int) app.rules.maxBytes() + 1);
        if (body.length > app.rules.maxBytes()) {
            send(x, ApiRouter.error(413, "FILE_TOO_LARGE", "The file is over the size limit.", null, requestId));
            return;
        }
        app.objects.put(record.get().objectKey(), body, "application/pdf");
        app.ingest.onObjectCreated(id); // Before replying, so the link cannot be used a second time.
        send(x, ApiResponse.empty(200));
    }

    /** Serves the built web app. Unknown paths return index.html because routing happens in the browser. */
    private void page(HttpExchange x, String path) throws IOException {
        Path file = webDir.resolve(path.substring(1)).normalize();
        boolean asset = file.startsWith(webDir) && Files.isRegularFile(file);
        if (!asset) {
            file = webDir.resolve("index.html");
        }
        if (!Files.isRegularFile(file)) {
            send(x, new ApiResponse(404, Map.of("Content-Type", "text/plain; charset=utf-8"),
                    "The web app has not been built. Run: cd frontend && npm ci && npm run build\n"));
            return;
        }
        String name = file.getFileName().toString();
        byte[] body = Files.readAllBytes(file);
        x.getResponseHeaders().set("Content-Type",
                TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1), "application/octet-stream"));
        x.getResponseHeaders().set("Cache-Control",
                path.startsWith("/assets/") && asset ? "public, max-age=31536000, immutable" : "no-cache");
        x.sendResponseHeaders(200, body.length);
        x.getResponseBody().write(body);
    }

    private static void send(HttpExchange x, ApiResponse r) throws IOException {
        r.headers().forEach(x.getResponseHeaders()::set);
        byte[] body = r.body().getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(r.status(), body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            x.getResponseBody().write(body);
        }
    }

    private static Map<String, String> query(HttpExchange x) {
        Map<String, String> out = new HashMap<>();
        String raw = x.getRequestURI().getRawQuery();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    out.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                            URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
