package com.cloudarc.core.model;

/** A failure that is safe to show to a user. Internal details go to the logs only. */
public record ProcessingError(String code, String message, boolean retryable) {
}
