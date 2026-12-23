package com.cloudarc.core.service;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.NotFoundException;
import com.cloudarc.core.error.ValidationException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.ObjectStore;
import com.cloudarc.core.port.TransferUrls;
import com.cloudarc.core.port.WorkflowLauncher;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Everything a client can do to a document. */
public final class DocumentService {
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;

    private final DocumentRepository repository;
    private final ObjectStore objects;
    private final TransferUrls urls;
    private final WorkflowLauncher launcher;
    private final UploadRules rules;
    private final Clock clock;

    public DocumentService(DocumentRepository repository, ObjectStore objects, TransferUrls urls,
                           WorkflowLauncher launcher, UploadRules rules, Clock clock) {
        this.repository = repository;
        this.objects = objects;
        this.urls = urls;
        this.launcher = launcher;
        this.rules = rules;
        this.clock = clock;
    }

    public record NewUpload(DocumentRecord document, TransferUrls.Ticket upload) {
    }

    public record DocumentText(String text, boolean truncated) {
    }

    /** Fields absent from {@code fields} are left alone; a null or blank value clears the field. */
    public record Edit(Long version, DocumentType type, Map<FieldName, String> fields, List<LineItem> lineItems) {
    }

    public NewUpload createUpload(String filename, String contentType, long sizeBytes, DocumentType type,
                                  boolean demo) {
        String safeName = rules.requireFilename(filename);
        rules.requireContentType(contentType);
        rules.requireSize(sizeBytes);
        String id = UUID.randomUUID().toString();
        // The client's filename is metadata only. It never becomes part of a storage key.
        DocumentRecord record = repository.create(DocumentRecord.create(id, type, safeName, sizeBytes,
                "uploads/" + id + ".pdf", demo, clock.instant()));
        return new NewUpload(record, urls.upload(record));
    }

    public DocumentRecord get(String id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("No document has this ID."));
    }

    public DocumentText text(String id) {
        DocumentRecord record = get(id);
        if (record.textKey() == null) {
            throw new NotFoundException("This document has no extracted text yet.");
        }
        byte[] bytes = objects.get(record.textKey())
                .orElseThrow(() -> new NotFoundException("The extracted text is missing."));
        boolean truncated = bytes.length > MAX_TEXT_BYTES;
        return new DocumentText(new String(bytes, 0, Math.min(bytes.length, MAX_TEXT_BYTES), StandardCharsets.UTF_8),
                truncated);
    }

    public TransferUrls.Ticket contentUrl(String id) {
        DocumentRecord record = get(id);
        if (record.status() == DocumentStatus.PENDING_UPLOAD) {
            throw new NotFoundException("The file has not been uploaded yet.");
        }
        return urls.download(record);
    }

    public DocumentRecord edit(String id, Edit edit) {
        DocumentRecord record = get(id);
        if (record.status() != DocumentStatus.COMPLETED) {
            throw new ConflictException("Only completed documents can be edited.");
        }
        if (edit.version() == null) {
            throw new ValidationException("version", "is required");
        }
        if (edit.version() != record.version()) {
            throw new ConflictException("This document was changed since you opened it. Reload and try again.");
        }
        Map<FieldName, FieldValue> fields = new EnumMap<>(FieldName.class);
        fields.putAll(record.fields());
        edit.fields().forEach((name, raw) -> {
            if (raw == null || raw.isBlank()) {
                fields.remove(name);
                return;
            }
            String value = FieldInput.normalize(name, raw);
            FieldValue before = fields.get(name);
            if (before == null || !before.value().equals(value)) {
                fields.put(name, FieldValue.manual(value));
            }
        });
        List<LineItem> items = edit.lineItems() == null ? record.lineItems()
                : cleanItems(edit.lineItems(), record.lineItems());
        DocumentType type = edit.type() == null ? record.type() : edit.type();
        return repository.update(record.with(d -> d.type(type).fields(fields).lineItems(items)
                .warnings(ExtractionValidator.check(type, fields, items, false))
                .edited().updatedAt(clock.instant())));
    }

    private static List<LineItem> cleanItems(List<LineItem> in, List<LineItem> before) {
        if (in.size() > ProcessingService.MAX_LINE_ITEMS) {
            throw new ValidationException("lineItems", "has too many rows");
        }
        List<LineItem> out = new ArrayList<>();
        for (LineItem i : in) {
            LineItem clean = new LineItem(blankToNull(i.description()) == null ? null
                    : FieldInput.text("lineItems.description", i.description()),
                    number("lineItems.quantity", i.quantity()), number("lineItems.unitPrice", i.unitPrice()),
                    number("lineItems.amount", i.amount()), null);
            if (clean.description() == null && clean.amount() == null) {
                continue; // An empty row the reviewer added and left blank.
            }
            // Keep the original confidence on rows the reviewer did not touch.
            out.add(before.stream().filter(b -> new LineItem(b.description(), b.quantity(), b.unitPrice(),
                    b.amount(), null).equals(clean)).findFirst().orElse(clean));
        }
        return out;
    }

    private static String number(String field, String raw) {
        return blankToNull(raw) == null ? null : FieldInput.amount(field, raw);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    /** Requeues a failed document as a new attempt. Two simultaneous clicks produce one attempt. */
    public DocumentRecord retry(String id) {
        DocumentRecord record = get(id);
        if (record.status() != DocumentStatus.FAILED) {
            throw new ConflictException("Only failed documents can be retried.");
        }
        Instant now = clock.instant();
        DocumentRecord queued = repository.update(record.with(d -> d.nextAttempt()
                .moveTo(DocumentStatus.QUEUED, now, "Retry requested")));
        launcher.launch(id, queued.attempt());
        return queued;
    }

    /** Removes the record first: a workflow still running then sees a missing document and stops. */
    public void delete(String id) {
        DocumentRecord record = get(id);
        repository.delete(id);
        objects.delete(record.objectKey());
        if (record.textKey() != null) {
            objects.delete(record.textKey());
        }
    }
}
