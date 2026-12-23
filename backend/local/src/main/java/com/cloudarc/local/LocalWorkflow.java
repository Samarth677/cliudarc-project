package com.cloudarc.local;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.error.StaleWorkException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.ProcessingError;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.ObjectStore;
import com.cloudarc.core.port.WorkflowLauncher;
import com.cloudarc.core.service.ProcessingService;
import com.cloudarc.core.util.RetryPolicy;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Runs the stages Step Functions runs in AWS, in the same order, on a small background thread pool. */
final class LocalWorkflow implements WorkflowLauncher, AutoCloseable {
    interface Extractor {
        Extraction extract(byte[] pdf, com.cloudarc.core.model.DocumentType type);
    }

    private static final Logger LOG = Logger.getLogger(LocalWorkflow.class.getName());
    private final ProcessingService processing;
    private final DocumentRepository repository;
    private final ObjectStore objects;
    private final Extractor extractor;
    private final RetryPolicy retry;
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "cloudarc-worker");
        t.setDaemon(true);
        return t;
    });
    /** Plays the part of the unique Step Functions execution name. */
    private final Set<String> launched = ConcurrentHashMap.newKeySet();

    LocalWorkflow(ProcessingService processing, DocumentRepository repository, ObjectStore objects,
                  Extractor extractor, RetryPolicy retry) {
        this.processing = processing;
        this.repository = repository;
        this.objects = objects;
        this.extractor = extractor;
        this.retry = retry;
    }

    @Override
    public void launch(String documentId, int attempt) {
        if (launched.add(documentId + "-" + attempt)) {
            pool.execute(() -> run(documentId, attempt));
        }
    }

    private void run(String id, int attempt) {
        try {
            step(() -> processing.begin(id, attempt));
            DocumentRecord record = step(() -> processing.extracting(id, attempt));
            Extraction extraction = step(() -> extractor.extract(objects.get(record.objectKey())
                    .orElseThrow(() -> new RetryableProcessingException("FILE_MISSING",
                            "The uploaded file could not be read.", null)), record.type()));
            step(() -> processing.validating(id, attempt));
            step(() -> processing.complete(id, attempt, extraction));
        } catch (StaleWorkException e) {
            LOG.info("Stopped " + id + " attempt " + attempt + ": " + e.getMessage());
        } catch (ProcessingException e) {
            LOG.info("Rejected " + id + " attempt " + attempt + ": " + e.code()); // The document's fault, not ours.
            processing.fail(id, attempt, ProcessingService.describe(e));
        } catch (Exception | StackOverflowError | OutOfMemoryError e) {
            // Hostile PDFs can exhaust the stack or heap. One bad file must not take the worker down.
            LOG.log(Level.WARNING, "Processing failed for " + id + " attempt " + attempt, e);
            processing.fail(id, attempt, ProcessingService.describe(e));
        }
    }

    private <T> T step(java.util.function.Supplier<T> work) {
        return retry.call(work, RetryableProcessingException.class::isInstance);
    }

    /** Work held in memory is lost on restart, so documents left mid-flight are failed and become retryable. */
    int recoverInterrupted() {
        int n = 0;
        for (var d : repository.listNewest(null, Integer.MAX_VALUE)) {
            if (!d.status().isTerminal() && d.status() != com.cloudarc.core.model.DocumentStatus.PENDING_UPLOAD) {
                int attempt = repository.find(d.id()).orElseThrow().attempt();
                processing.fail(d.id(), attempt, new ProcessingError("INTERRUPTED",
                        "The server stopped while this document was being processed. Retry it.", true));
                n++;
            }
        }
        return n;
    }

    @Override
    public void close() {
        pool.shutdown();
        try {
            pool.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
