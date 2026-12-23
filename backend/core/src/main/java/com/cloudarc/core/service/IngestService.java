package com.cloudarc.core.service;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.ProcessingError;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.ObjectStore;
import com.cloudarc.core.port.WorkflowLauncher;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Handles "an object was created" events. Storage events are delivered at least once and can arrive twice or
 * out of order, so every path here is safe to repeat.
 */
public final class IngestService {
    public enum Outcome { STARTED, DUPLICATE, REJECTED, UNKNOWN_DOCUMENT }

    private final DocumentRepository repository;
    private final ObjectStore objects;
    private final WorkflowLauncher launcher;
    private final UploadRules rules;
    private final Clock clock;

    public IngestService(DocumentRepository repository, ObjectStore objects, WorkflowLauncher launcher,
                         UploadRules rules, Clock clock) {
        this.repository = repository;
        this.objects = objects;
        this.launcher = launcher;
        this.rules = rules;
        this.clock = clock;
    }

    public Outcome onObjectCreated(String documentId) {
        Optional<DocumentRecord> found = repository.find(documentId);
        if (found.isEmpty()) {
            return Outcome.UNKNOWN_DOCUMENT;
        }
        DocumentRecord record = found.get();
        try {
            if (record.status() == DocumentStatus.PENDING_UPLOAD) {
                ObjectStore.Head head = objects.head(record.objectKey(), UploadRules.HEADER_WINDOW)
                        .orElseThrow(() -> new RetryableProcessingException("OBJECT_NOT_VISIBLE",
                                "The uploaded file is not readable yet.", null));
                Instant now = clock.instant();
                try {
                    rules.requirePdfContent(head.size(), head.leadingBytes());
                } catch (ProcessingException e) {
                    repository.update(record.with(d -> d.sizeBytes(head.size())
                            .error(new ProcessingError(e.code(), e.getMessage(), false))
                            .moveTo(DocumentStatus.FAILED, now, e.getMessage())));
                    return Outcome.REJECTED;
                }
                record = repository.update(record.with(d -> d.sizeBytes(head.size())
                        .moveTo(DocumentStatus.UPLOADED, now, null)));
            }
            if (record.status() == DocumentStatus.UPLOADED) {
                record = repository.update(record.with(d -> d.moveTo(DocumentStatus.QUEUED, clock.instant(), null)));
            } else if (record.status() != DocumentStatus.QUEUED) {
                return Outcome.DUPLICATE;
            }
        } catch (ConflictException e) {
            return Outcome.DUPLICATE; // A concurrent delivery of the same event won the conditional write.
        }
        // QUEUED falls through on purpose. If an earlier delivery crashed between the write above and this
        // call, the redelivery finishes the job; if it did not, the launcher ignores the repeat.
        launcher.launch(record.id(), record.attempt());
        return Outcome.STARTED;
    }
}
