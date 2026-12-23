package com.cloudarc.core.model;

import java.time.Instant;

/** The subset of a record needed by the table and dashboard. It matches the DynamoDB index projection. */
public record DocumentSummary(String id, String filename, DocumentType type, DocumentStatus status, long sizeBytes,
                              Integer pageCount, Double confidence, Long processingMillis, String vendorName,
                              String errorMessage, int warningCount, boolean demo, boolean edited, Instant createdAt,
                              Instant updatedAt) {
    public static DocumentSummary of(DocumentRecord r) {
        FieldValue vendor = r.fields().get(FieldName.VENDOR_NAME);
        return new DocumentSummary(r.id(), r.filename(), r.type(), r.status(), r.sizeBytes(), r.pageCount(),
                r.confidence(), r.processingMillis(), vendor == null ? null : vendor.value(),
                r.error() == null ? null : r.error().message(), r.warnings().size(), r.demo(), r.edited(),
                r.createdAt(), r.updatedAt());
    }
}
