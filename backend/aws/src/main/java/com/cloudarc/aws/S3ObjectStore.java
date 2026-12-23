package com.cloudarc.aws;

import com.cloudarc.core.port.ObjectStore;
import java.util.Optional;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

final class S3ObjectStore implements ObjectStore {
    private final S3Client s3;
    private final String bucket;

    S3ObjectStore(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        AwsErrors.call(() -> s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key)
                .contentType(contentType).build(), RequestBody.fromBytes(content)));
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            ResponseBytes<GetObjectResponse> r = AwsErrors.call(() -> s3.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(key).build()));
            return Optional.of(r.asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<Head> head(String key, int leadingBytes) {
        try {
            long size = AwsErrors.call(() -> s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key)
                    .build())).contentLength();
            if (size == 0) {
                return Optional.of(new Head(0, new byte[0])); // A range request on an empty object is an error.
            }
            ResponseBytes<GetObjectResponse> start = AwsErrors.call(() -> s3.getObjectAsBytes(GetObjectRequest
                    .builder().bucket(bucket).key(key).range("bytes=0-" + (leadingBytes - 1)).build()));
            return Optional.of(new Head(size, start.asByteArray()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(String key) {
        AwsErrors.call(() -> s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build()));
    }
}
