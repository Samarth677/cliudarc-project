package com.cloudarc.core.error;

public class NotFoundException extends CloudArcException {
    public NotFoundException(String message) {
        super(404, "NOT_FOUND", message);
    }
}
