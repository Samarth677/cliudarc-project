package com.cloudarc.core.port;

import java.util.Optional;

/** Storage for PDFs and for text too large to keep in the database. Implementations: file system and S3. */
public interface ObjectStore {
    void put(String key, byte[] content, String contentType);

    Optional<byte[]> get(String key);

    /** Size and leading bytes, read without downloading the whole object. */
    Optional<Head> head(String key, int leadingBytes);

    void delete(String key);

    record Head(long size, byte[] leadingBytes) {
    }
}
