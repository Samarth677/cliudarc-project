package com.cloudarc.core.model;

import java.util.Set;

/**
 * Document lifecycle. {@link #PENDING_UPLOAD} exists because the record is created before the browser
 * has sent any bytes: the presigned URL has been issued but the object is not in storage yet.
 */
public enum DocumentStatus {
    PENDING_UPLOAD,
    UPLOADED,
    QUEUED,
    PROCESSING,
    EXTRACTING,
    VALIDATING,
    COMPLETED,
    FAILED;

    private Set<DocumentStatus> next() {
        return switch (this) {
            case PENDING_UPLOAD -> Set.of(UPLOADED, FAILED);
            case UPLOADED -> Set.of(QUEUED, FAILED);
            case QUEUED -> Set.of(PROCESSING, FAILED);
            case PROCESSING -> Set.of(EXTRACTING, FAILED);
            case EXTRACTING -> Set.of(VALIDATING, FAILED);
            case VALIDATING -> Set.of(COMPLETED, FAILED);
            case COMPLETED -> Set.of();
            case FAILED -> Set.of(QUEUED);
        };
    }

    public boolean canTransitionTo(DocumentStatus target) {
        return next().contains(target);
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }

    /** Position in the happy path, used to ignore replayed stage events. */
    public boolean isPast(DocumentStatus other) {
        return this != FAILED && other != FAILED && ordinal() > other.ordinal();
    }
}
