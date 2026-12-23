package com.cloudarc.aws;

import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.port.TransferUrls;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** S3 presigned URLs. Type and length are part of the upload signature, so S3 refuses anything else. */
final class S3TransferUrls implements TransferUrls {
    static final Duration LIFETIME = Duration.ofMinutes(5);
    private final S3Presigner presigner;
    private final String bucket;
    private final Clock clock;

    S3TransferUrls(S3Presigner presigner, String bucket, Clock clock) {
        this.presigner = presigner;
        this.bucket = bucket;
        this.clock = clock;
    }

    @Override
    public Ticket upload(DocumentRecord r) {
        PutObjectRequest put = PutObjectRequest.builder().bucket(bucket).key(r.objectKey())
                .contentType("application/pdf").contentLength(r.sizeBytes()).build();
        String url = presigner.presignPutObject(PutObjectPresignRequest.builder().signatureDuration(LIFETIME)
                .putObjectRequest(put).build()).url().toString();
        // The browser sets Content-Length itself and does not allow scripts to.
        return new Ticket("PUT", url, Map.of("Content-Type", "application/pdf"), clock.instant().plus(LIFETIME));
    }

    @Override
    public Ticket download(DocumentRecord r) {
        GetObjectRequest get = GetObjectRequest.builder().bucket(bucket).key(r.objectKey())
                .responseContentType("application/pdf").build();
        String url = presigner.presignGetObject(GetObjectPresignRequest.builder().signatureDuration(LIFETIME)
                .getObjectRequest(get).build()).url().toString();
        return new Ticket("GET", url, Map.of(), clock.instant().plus(LIFETIME));
    }
}
