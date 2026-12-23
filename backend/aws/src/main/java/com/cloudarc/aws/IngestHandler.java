package com.cloudarc.aws;

import com.cloudarc.core.service.IngestService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Receives S3 "Object Created" events from EventBridge. If this throws, Lambda retries the event and then moves it to
 * the dead-letter queue.
 */
public final class IngestHandler extends JsonHandler {
    private static final Logger LOG = Logger.getLogger(IngestHandler.class.getName());
    private static final Pattern KEY = Pattern.compile("uploads/([0-9a-f-]{36})\\.pdf");
    private final IngestService ingest;

    public IngestHandler() {
        this(AwsApp.ingest());
    }

    IngestHandler(IngestService ingest) {
        this.ingest = ingest;
    }

    @Override
    Object handle(JsonNode e) {
        Matcher key = KEY.matcher(e.at("/detail/object/key").asText());
        if (!key.matches()) {
            return Map.of("outcome", "IGNORED");
        }
        IngestService.Outcome outcome = ingest.onObjectCreated(key.group(1));
        LOG.info("documentId=" + key.group(1) + " outcome=" + outcome);
        return Map.of("outcome", outcome);
    }
}
