package com.cloudarc.core.error;

/** A permanent processing failure: running the same document again gives the same result. */
public class ProcessingException extends CloudArcException {
    public ProcessingException(String code, String message) {
        super(422, code, message);
    }

    public ProcessingException(String code, String message, Throwable cause) {
        super(422, code, message, cause);
    }
}
