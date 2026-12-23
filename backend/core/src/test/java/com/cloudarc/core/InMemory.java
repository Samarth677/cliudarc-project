package com.cloudarc.core;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentSummary;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.ObjectStore;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test doubles that keep the real contract, including the version check on update. */
public final class InMemory {
    private InMemory() {
    }

    public static final class Repository implements DocumentRepository {
        public final Map<String, DocumentRecord> data = new HashMap<>();

        @Override
        public Optional<DocumentRecord> find(String id) {
            return Optional.ofNullable(data.get(id));
        }

        @Override
        public DocumentRecord create(DocumentRecord r) {
            if (data.containsKey(r.id())) {
                throw new ConflictException("exists");
            }
            return put(r, 1);
        }

        @Override
        public DocumentRecord update(DocumentRecord r) {
            DocumentRecord stored = data.get(r.id());
            if (stored == null || stored.version() != r.version()) {
                throw new ConflictException("changed");
            }
            return put(r, r.version() + 1);
        }

        private DocumentRecord put(DocumentRecord r, long version) {
            DocumentRecord next = r.with(d -> d.version(version));
            data.put(r.id(), next);
            return next;
        }

        @Override
        public void delete(String id) {
            data.remove(id);
        }

        @Override
        public List<DocumentSummary> listNewest(DocumentStatus status, int limit) {
            return data.values().stream().filter(r -> status == null || r.status() == status)
                    .sorted(Comparator.comparing(DocumentRecord::createdAt).reversed()).limit(limit)
                    .map(DocumentSummary::of).toList();
        }
    }

    public static final class Objects implements ObjectStore {
        public final Map<String, byte[]> data = new HashMap<>();

        @Override
        public void put(String key, byte[] content, String contentType) {
            data.put(key, content);
        }

        @Override
        public Optional<byte[]> get(String key) {
            return Optional.ofNullable(data.get(key));
        }

        @Override
        public Optional<Head> head(String key, int n) {
            return get(key).map(b -> new Head(b.length, Arrays.copyOf(b, Math.min(n, b.length))));
        }

        @Override
        public void delete(String key) {
            data.remove(key);
        }
    }
}
