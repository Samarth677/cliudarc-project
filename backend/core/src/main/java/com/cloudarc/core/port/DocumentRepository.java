package com.cloudarc.core.port;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentSummary;
import java.util.List;
import java.util.Optional;

/** Persistence for document records. Implementations: a JSON file store and DynamoDB. */
public interface DocumentRepository {
    Optional<DocumentRecord> find(String id);

    /** @throws ConflictException if the id already exists */
    DocumentRecord create(DocumentRecord record);

    /**
     * Writes only if the stored version still equals {@code record.version()}, then returns the record with the
     * new version.
     *
     * @throws ConflictException if another writer got there first or the record was deleted
     */
    DocumentRecord update(DocumentRecord record);

    void delete(String id);

    /** Newest first. {@code status} may be null. Never returns more than {@code limit} records. */
    List<DocumentSummary> listNewest(DocumentStatus status, int limit);
}
