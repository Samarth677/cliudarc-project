package com.cloudarc.core.error;

public class ValidationException extends CloudArcException {
    private final String field;

    public ValidationException(String field, String message) {
        super(400, "VALIDATION_FAILED", field + " " + message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
