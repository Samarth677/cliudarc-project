package com.cloudarc.core.port;

import com.cloudarc.core.model.DocumentRecord;
import java.time.Instant;
import java.util.Map;

/** Issues short-lived URLs so that file bytes bypass the API. Implementations: signed local routes and S3 presigning. */
public interface TransferUrls {
    Ticket upload(DocumentRecord record);

    Ticket download(DocumentRecord record);

    record Ticket(String method, String url, Map<String, String> headers, Instant expiresAt) {
    }
}
