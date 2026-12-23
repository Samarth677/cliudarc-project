package com.cloudarc.aws;

import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.ProcessingError;
import com.cloudarc.core.port.ObjectStore;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.util.Json;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;

/** What each state of the Step Functions workflow does. */
final class WorkflowStages {
    private final ProcessingService processing;
    private final DynamoDocumentRepository tokens;
    private final ObjectStore objects;
    private final TextractJobs textract;
    private final Clock clock;

    WorkflowStages(ProcessingService processing, DynamoDocumentRepository tokens, ObjectStore objects,
                   TextractJobs textract, Clock clock) {
        this.processing = processing;
        this.tokens = tokens;
        this.objects = objects;
        this.textract = textract;
        this.clock = clock;
    }

    void begin(String id, int attempt) {
        processing.begin(id, attempt);
    }

    /** Starts the job and returns. The workflow stays paused on the task token until Textract reports back. */
    void start(String id, int attempt, String taskToken) {
        DocumentRecord record = processing.extracting(id, attempt);
        String tag = id + "." + attempt;
        // Saved before the job starts. Saved afterwards, a fast job could finish before its token existed.
        tokens.saveTaskToken(tag, taskToken, clock.instant().plus(Duration.ofDays(1)).getEpochSecond());
        // Tied to this task token, not to the document: when a timed-out step is retried it waits on a new token,
        // and reusing the old job would mean waiting for a message that was already sent.
        textract.start(record.type(), record.objectKey(), tag, sha256(taskToken));
    }

    /** The result goes to S3 because Step Functions limits the data passed between states to 256 KB. */
    void collect(String id, int attempt, String jobId) {
        DocumentRecord record = processing.extracting(id, attempt);
        Extraction extraction = textract.collect(record.type(), jobId);
        objects.put(resultKey(id, attempt), Json.write(extraction).getBytes(StandardCharsets.UTF_8),
                "application/json");
        processing.validating(id, attempt);
    }

    void finish(String id, int attempt) {
        byte[] json = objects.get(resultKey(id, attempt)).orElseThrow(() -> new RetryableProcessingException(
                "RESULT_MISSING", "The extraction result is not readable yet.", null));
        processing.complete(id, attempt, Json.read(new String(json, StandardCharsets.UTF_8), Extraction.class));
    }

    /** Runs when retries are exhausted or a step timed out. Translates the workflow error into plain words. */
    void fail(String id, int attempt, String error) {
        ProcessingError e = switch (error) {
            case "States.Timeout", "States.HeartbeatTimeout" -> new ProcessingError("TEXTRACT_TIMEOUT",
                    "Textract did not finish in time. Try again.", true);
            case "TextractJobFailed" -> new ProcessingError("TEXTRACT_FAILED",
                    "Textract could not read this PDF. It may be damaged or password protected.", false);
            case "com.cloudarc.core.error.RetryableProcessingException" -> new ProcessingError("SERVICE_BUSY",
                    "AWS was too busy to process this document. Try again in a few minutes.", true);
            default -> ProcessingService.describe(new IllegalStateException(error));
        };
        processing.fail(id, attempt, e);
    }

    void recordFailure(String id, int attempt, RuntimeException e) {
        processing.fail(id, attempt, ProcessingService.describe(e));
    }

    private static String resultKey(String id, int attempt) {
        return "extractions/" + id + "." + attempt + ".json";
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
