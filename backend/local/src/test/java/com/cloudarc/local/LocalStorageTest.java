package com.cloudarc.local;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalStorageTest {
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    @TempDir
    Path dir;

    private static DocumentRecord record(String id, Instant at) {
        return DocumentRecord.create(id, DocumentType.INVOICE, id + ".pdf", 1, "uploads/" + id, false, at);
    }

    @Test
    void recordsSurviveARestart() throws Exception {
        FileDocumentRepository first = new FileDocumentRepository(dir);
        first.create(record("a", T0));
        Files.writeString(dir.resolve("broken.json"), "{oops");
        FileDocumentRepository second = new FileDocumentRepository(dir);
        assertEquals("a.pdf", second.find("a").orElseThrow().filename());
        second.delete("a");
        assertTrue(new FileDocumentRepository(dir).find("a").isEmpty());
    }

    @Test
    void refusesDuplicatesAndStaleVersions() {
        FileDocumentRepository repo = new FileDocumentRepository(dir);
        DocumentRecord v1 = repo.create(record("a", T0));
        assertThrows(ConflictException.class, () -> repo.create(record("a", T0)));
        DocumentRecord v2 = repo.update(v1);
        assertEquals(v1.version() + 1, v2.version());
        assertThrows(ConflictException.class, () -> repo.update(v1));
        repo.delete("a");
        assertThrows(ConflictException.class, () -> repo.update(v2));
    }

    @Test
    void onlyOneOfManyConcurrentWritersWins() throws Exception {
        FileDocumentRepository repo = new FileDocumentRepository(dir);
        DocumentRecord v1 = repo.create(record("a", T0));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        Callable<Boolean> write = () -> {
            try {
                repo.update(v1);
                return true;
            } catch (ConflictException e) {
                return false;
            }
        };
        int wins = 0;
        for (Future<Boolean> f : pool.invokeAll(java.util.Collections.nCopies(16, write))) {
            wins += f.get() ? 1 : 0;
        }
        pool.shutdown();
        assertEquals(1, wins);
    }

    @Test
    void listsNewestFirstByStatus() {
        FileDocumentRepository repo = new FileDocumentRepository(dir);
        repo.create(record("old", T0));
        DocumentRecord fresh = repo.create(record("new", T0.plusSeconds(5)));
        assertEquals(List.of("new", "old"), repo.listNewest(null, 10).stream().map(d -> d.id()).toList());
        assertEquals(1, repo.listNewest(null, 1).size());
        repo.update(fresh.with(d -> d.moveTo(DocumentStatus.UPLOADED, T0, null)));
        assertEquals(1, repo.listNewest(DocumentStatus.UPLOADED, 10).size());
    }

    @Test
    void objectStoreStaysInsideItsDirectory() {
        FileObjectStore store = new FileObjectStore(dir.resolve("objects"));
        store.put("a/b.txt", new byte[] {1, 2, 3}, "x");
        assertArrayEquals(new byte[] {1, 2, 3}, store.get("a/b.txt").orElseThrow());
        assertEquals(3, store.head("a/b.txt", 2).orElseThrow().size());
        assertEquals(2, store.head("a/b.txt", 2).orElseThrow().leadingBytes().length);
        assertTrue(store.get("missing").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> store.put("../../escape", new byte[0], "x"));
    }

    @Test
    void signedUrlsAreTiedToMethodDocumentAndTime() {
        SignedLocalUrls urls = new SignedLocalUrls(Clock.fixed(T0, ZoneOffset.UTC));
        String url = urls.upload(record("a", T0)).url();
        String expires = url.replaceAll(".*expires=(\\d+).*", "$1");
        String signature = url.replaceAll(".*signature=", "");
        assertTrue(urls.valid("PUT", "a", expires, signature));
        assertFalse(urls.valid("GET", "a", expires, signature));
        assertFalse(urls.valid("PUT", "b", expires, signature));
        assertFalse(urls.valid("PUT", "a", String.valueOf(Long.parseLong(expires) + 60), signature));
        assertFalse(urls.valid("PUT", "a", null, null));
        long past = T0.minus(Duration.ofHours(1)).getEpochSecond();
        assertFalse(urls.valid("PUT", "a", String.valueOf(past), signature));
    }
}
