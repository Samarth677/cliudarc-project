package com.cloudarc.aws;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import java.util.Set;
import java.util.function.Supplier;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkClientException;

/** Sorts AWS failures into "try again" and "this document cannot be processed". The state machine relies on it. */
final class AwsErrors {
    private static final Set<String> RETRYABLE = Set.of("ProvisionedThroughputExceededException",
            "ThrottlingException", "Throttling", "LimitExceededException", "InternalServerError",
            "RequestLimitExceeded", "SlowDown");

    private AwsErrors() {
    }

    static <T> T call(Supplier<T> work) {
        try {
            return work.get();
        } catch (AwsServiceException e) {
            throw translate(e);
        } catch (SdkClientException e) {
            throw busy(e);
        }
    }

    static RuntimeException translate(AwsServiceException e) {
        String code = e.awsErrorDetails() == null ? "" : e.awsErrorDetails().errorCode();
        if (RETRYABLE.contains(code) || e.statusCode() >= 500) {
            return busy(e);
        }
        return switch (code) {
            case "BadDocumentException", "UnsupportedDocumentException" -> new ProcessingException("PDF_UNREADABLE",
                    "Textract could not read this PDF. It may be damaged or password protected.", e);
            case "DocumentTooLargeException" -> new ProcessingException("FILE_TOO_LARGE",
                    "This PDF is larger than Textract accepts.", e);
            default -> e;
        };
    }

    private static RetryableProcessingException busy(Exception cause) {
        return new RetryableProcessingException("SERVICE_BUSY", "An AWS service is temporarily busy.", cause);
    }
}
