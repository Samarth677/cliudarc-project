package com.cloudarc.core.error;

/** The event belongs to a deleted document or an earlier attempt. The workflow stops without changing anything. */
public class StaleWorkException extends CloudArcException {
    public StaleWorkException(String message) {
        super(409, "STALE_WORK", message);
    }
}
