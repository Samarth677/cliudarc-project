package com.cloudarc.local;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentSummary;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.util.Json;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * One JSON file per document with an in-memory copy for reads. It enforces the same conditional-write rule as the
 * DynamoDB implementation, so concurrency bugs show up locally too. Intended for one process at a time.
 */
final class FileDocumentRepository implements DocumentRepository {
    private static final Logger LOG = Logger.getLogger(FileDocumentRepository.class.getName());
    private final Path directory;
    private final Map<String, DocumentRecord> records = new ConcurrentHashMap<>();

    FileDocumentRepository(Path directory) {
        this.directory = directory;
        try {
            Files.createDirectories(directory);
            try (Stream<Path> files = Files.list(directory)) {
                files.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(this::load);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void load(Path p) {
        try {
            DocumentRecord r = Json.read(Files.readString(p), DocumentRecord.class);
            records.put(r.id(), r);
        } catch (IOException | UncheckedIOException e) {
            LOG.log(Level.WARNING, "Skipping unreadable record " + p.getFileName(), e);
        }
    }

    @Override
    public Optional<DocumentRecord> find(String id) {
        return Optional.ofNullable(records.get(id));
    }

    @Override
    public synchronized DocumentRecord create(DocumentRecord record) {
        if (records.containsKey(record.id())) {
            throw new ConflictException("A document with this ID already exists.");
        }
        return write(record, 1);
    }

    @Override
    public synchronized DocumentRecord update(DocumentRecord record) {
        DocumentRecord stored = records.get(record.id());
        if (stored == null || stored.version() != record.version()) {
            throw new ConflictException("This document was changed by someone else. Reload and try again.");
        }
        return write(record, record.version() + 1);
    }

    private DocumentRecord write(DocumentRecord record, long version) {
        DocumentRecord next = record.with(d -> d.version(version));
        FileObjectStore.writeAtomically(directory.resolve(next.id() + ".json"), Json.write(next)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        records.put(next.id(), next);
        return next;
    }

    @Override
    public synchronized void delete(String id) {
        try {
            Files.deleteIfExists(directory.resolve(id + ".json"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        records.remove(id);
    }

    @Override
    public List<DocumentSummary> listNewest(DocumentStatus status, int limit) {
        return records.values().stream().filter(r -> status == null || r.status() == status)
                .sorted(Comparator.comparing(DocumentRecord::createdAt).reversed().thenComparing(DocumentRecord::id))
                .limit(limit).map(DocumentSummary::of).toList();
    }
}
