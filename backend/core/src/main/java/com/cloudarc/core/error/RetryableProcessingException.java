package com.cloudarc.core.error;

/**
 * A transient failure such as throttling. The Step Functions definition names this class in its Retry
 * blocks, so renaming it means changing the state machine too.
 */
public class RetryableProcessingException extends CloudArcException {
    public RetryableProcessingException(String code, String message, Throwable cause) {
        super(503, code, message, cause);
    }
}
