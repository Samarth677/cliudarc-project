package com.cloudarc.core.service;

import com.cloudarc.core.error.CloudArcException;
import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.error.StaleWorkException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.ProcessingError;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.ObjectStore;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

/**
 * The stage transitions of the workflow. The local pipeline calls these in-process and the AWS Lambdas call them
 * one state at a time, so both modes share the same rules. Repeating a stage is harmless.
 */
public final class ProcessingService {
    /** Line items beyond this are dropped with a warning, which keeps records well under DynamoDB's 400 KB limit. */
    static final int MAX_LINE_ITEMS = 500;

    private final DocumentRepository repository;
    private final ObjectStore objects;
    private final Clock clock;

    public ProcessingService(DocumentRepository repository, ObjectStore objects, Clock clock) {
        this.repository = repository;
        this.objects = objects;
        this.clock = clock;
    }

    public DocumentRecord begin(String id, int attempt) {
        return advance(id, attempt, DocumentStatus.PROCESSING);
    }

    public DocumentRecord extracting(String id, int attempt) {
        return advance(id, attempt, DocumentStatus.EXTRACTING);
    }

    public DocumentRecord validating(String id, int attempt) {
        return advance(id, attempt, DocumentStatus.VALIDATING);
    }

    /** Stores the text outside the record, then saves the fields and completes the document. */
    public DocumentRecord complete(String id, int attempt, Extraction extraction) {
        DocumentRecord record = current(id, attempt);
        if (record.status() == DocumentStatus.COMPLETED) {
            return record;
        }
        String textKey = "text/" + id + ".txt";
        objects.put(textKey, extraction.text().getBytes(StandardCharsets.UTF_8), "text/plain; charset=utf-8");
        Extraction bounded = extraction.lineItems().size() <= MAX_LINE_ITEMS ? extraction
                : new Extraction(extraction.engine(), extraction.confidenceMethod(), extraction.pageCount(),
                extraction.text(), extraction.fields(), extraction.lineItems().subList(0, MAX_LINE_ITEMS),
                extraction.keyValues());
        Instant now = clock.instant();
        return save(record.with(d -> d.extraction(bounded)
                .textKey(textKey)
                .warnings(ExtractionValidator.check(record.type(), bounded.fields(), bounded.lineItems(),
                        extraction.lineItems().size() > MAX_LINE_ITEMS))
                .error(null)
                .finishedAt(now)
                .moveTo(DocumentStatus.COMPLETED, now, null)));
    }

    /** Records a failure. Does nothing if the document already finished, was deleted or has been retried. */
    public void fail(String id, int attempt, ProcessingError error) {
        for (int i = 0; ; i++) {
            DocumentRecord record = repository.find(id).orElse(null);
            if (record == null || record.attempt() != attempt || record.status().isTerminal()) {
                return;
            }
            Instant now = clock.instant();
            try {
                repository.update(record.with(d -> d.error(error).finishedAt(now)
                        .moveTo(DocumentStatus.FAILED, now, error.message())));
                return;
            } catch (ConflictException e) {
                if (i == 2) {
                    throw e;
                }
            }
        }
    }

    /** Turns any exception into something a user can read, without leaking internals. */
    public static ProcessingError describe(Throwable t) {
        if (t instanceof CloudArcException e) {
            return new ProcessingError(e.code(), e.getMessage(), e instanceof RetryableProcessingException);
        }
        return new ProcessingError("INTERNAL_ERROR",
                "Something went wrong while processing this document. Try again, or check the server logs.", true);
    }

    private DocumentRecord advance(String id, int attempt, DocumentStatus target) {
        DocumentRecord record = current(id, attempt);
        if (record.status() == target || record.status().isPast(target)) {
            return record; // This stage already ran; the event was replayed.
        }
        if (!record.status().canTransitionTo(target)) {
            throw new StaleWorkException("Document is " + record.status() + ", so it cannot move to " + target);
        }
        Instant now = clock.instant();
        return save(record.with(d -> {
            d.moveTo(target, now, null);
            if (target == DocumentStatus.PROCESSING) {
                d.startedAt(now);
            }
        }));
    }

    private DocumentRecord current(String id, int attempt) {
        DocumentRecord record = repository.find(id)
                .orElseThrow(() -> new StaleWorkException("Document no longer exists"));
        if (record.attempt() != attempt) {
            throw new StaleWorkException("Attempt " + attempt + " was replaced by attempt " + record.attempt());
        }
        return record;
    }

    private DocumentRecord save(DocumentRecord record) {
        try {
            return repository.update(record);
        } catch (ConflictException e) {
            // Re-reading and repeating the stage resolves this, so let the workflow retry it.
            throw new RetryableProcessingException("CONCURRENT_UPDATE",
                    "The document was changed while it was being processed.", e);
        }
    }
}
