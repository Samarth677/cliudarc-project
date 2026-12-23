package com.cloudarc.core.error;

/** Base type for errors whose code and message are safe to return to a client. */
public class CloudArcException extends RuntimeException {
    private final String code;
    private final int httpStatus;

    public CloudArcException(int httpStatus, String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.httpStatus = httpStatus;
    }

    public CloudArcException(int httpStatus, String code, String message) {
        this(httpStatus, code, message, null);
    }

    public String code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
