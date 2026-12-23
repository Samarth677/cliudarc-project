package com.cloudarc.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.util.RetryPolicy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalWorkflowTest {
    private static final Extraction OK = new Extraction("t", Extraction.ConfidenceMethod.RULE_SCORE, 1, "text",
            Map.of(), List.of(), List.of());
    @TempDir
    Path dir;
    private FileDocumentRepository repository;
    private FileObjectStore objects;

    @BeforeEach
    void queueOne() {
        repository = new FileDocumentRepository(dir.resolve("records"));
        objects = new FileObjectStore(dir.resolve("objects"));
        objects.put("k", "%PDF-1.7".getBytes(), "application/pdf");
        DocumentRecord r = repository.create(DocumentRecord.create("a", DocumentType.GENERAL, "a.pdf", 1, "k", false,
                Clock.systemUTC().instant()));
        repository.update(r.with(d -> d.moveTo(DocumentStatus.UPLOADED, r.createdAt(), null)
                .moveTo(DocumentStatus.QUEUED, r.createdAt(), null)));
    }

    private LocalWorkflow workflow(LocalWorkflow.Extractor extractor) {
        return new LocalWorkflow(new ProcessingService(repository, objects, Clock.systemUTC()), repository, objects,
                extractor, new RetryPolicy(3, Duration.ZERO, Duration.ZERO, d -> { }, () -> 0));
    }

    private DocumentRecord runToEnd(LocalWorkflow.Extractor extractor, int launches) {
        try (LocalWorkflow w = workflow(extractor)) {
            for (int i = 0; i < launches; i++) {
                w.launch("a", 1);
            }
        }
        return repository.find("a").orElseThrow();
    }

    @Test
    void recoversFromTemporaryFailures() {
        AtomicInteger calls = new AtomicInteger();
        DocumentRecord r = runToEnd((pdf, type) -> {
            if (calls.incrementAndGet() < 3) {
                throw new RetryableProcessingException("THROTTLED", "busy", null);
            }
            return OK;
        }, 1);
        assertEquals(3, calls.get());
        assertEquals(DocumentStatus.COMPLETED, r.status());
        assertEquals(List.of(DocumentStatus.PENDING_UPLOAD, DocumentStatus.UPLOADED, DocumentStatus.QUEUED,
                DocumentStatus.PROCESSING, DocumentStatus.EXTRACTING, DocumentStatus.VALIDATING,
                DocumentStatus.COMPLETED), r.timeline().stream().map(e -> e.status()).toList());
    }

    @Test
    void givesUpAfterTheLastAttemptAndAllowsAManualRetry() {
        DocumentRecord r = runToEnd((pdf, type) -> {
            throw new RetryableProcessingException("THROTTLED", "busy", null);
        }, 1);
        assertEquals(DocumentStatus.FAILED, r.status());
        assertTrue(r.error().retryable());
    }

    @Test
    void launchingTwiceProcessesOnce() {
        AtomicInteger calls = new AtomicInteger();
        runToEnd((pdf, type) -> {
            calls.incrementAndGet();
            return OK;
        }, 5);
        assertEquals(1, calls.get());
    }

    @Test
    void anOverflowingParserFailsTheDocumentNotTheWorker() {
        DocumentRecord r = runToEnd((pdf, type) -> {
            throw new StackOverflowError();
        }, 1);
        assertEquals("INTERNAL_ERROR", r.error().code());
    }

    @Test
    void documentsInterruptedByARestartBecomeRetryable() {
        try (LocalWorkflow w = workflow((pdf, type) -> OK)) {
            assertEquals(1, w.recoverInterrupted());
            assertEquals(0, w.recoverInterrupted());
        }
        assertEquals("INTERRUPTED", repository.find("a").orElseThrow().error().code());
    }
}
