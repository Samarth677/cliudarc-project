package com.cloudarc.core.error;

/** The stored record changed, or is in a state that does not allow the request. */
public class ConflictException extends CloudArcException {
    public ConflictException(String message) {
        super(409, "CONFLICT", message);
    }
}
