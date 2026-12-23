package com.cloudarc.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cloudarc.core.util.Json;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DocumentStatusTest {
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void followsTheHappyPathInOrder() {
        List<DocumentStatus> path = List.of(DocumentStatus.PENDING_UPLOAD, DocumentStatus.UPLOADED,
                DocumentStatus.QUEUED, DocumentStatus.PROCESSING, DocumentStatus.EXTRACTING,
                DocumentStatus.VALIDATING, DocumentStatus.COMPLETED);
        for (int i = 0; i < path.size(); i++) {
            for (int j = 0; j < path.size(); j++) {
                assertEquals(j == i + 1, path.get(i).canTransitionTo(path.get(j)), path.get(i) + "->" + path.get(j));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = DocumentStatus.class, names = {"COMPLETED", "FAILED"}, mode = EnumSource.Mode.EXCLUDE)
    void anyActiveStateCanFail(DocumentStatus s) {
        assertTrue(s.canTransitionTo(DocumentStatus.FAILED));
        assertFalse(s.isTerminal());
    }

    @Test
    void failedCanOnlyBeRequeuedAndCompletedIsFinal() {
        for (DocumentStatus s : DocumentStatus.values()) {
            assertEquals(s == DocumentStatus.QUEUED, DocumentStatus.FAILED.canTransitionTo(s));
            assertFalse(DocumentStatus.COMPLETED.canTransitionTo(s));
        }
    }

    @Test
    void illegalMoveThrowsAndLeavesTheOriginalUntouched() {
        DocumentRecord r = DocumentRecord.create("a", DocumentType.INVOICE, "a.pdf", 1, "k", false, T0);
        assertThrows(IllegalStateException.class, () -> r.with(d -> d.moveTo(DocumentStatus.COMPLETED, T0, null)));
        assertEquals(DocumentStatus.PENDING_UPLOAD, r.status());
        assertEquals(1, r.timeline().size());
    }

    @Test
    void recordSurvivesAJsonRoundTrip() {
        DocumentRecord r = DocumentRecord.create("a", DocumentType.INVOICE, "a.pdf", 1, "k", true, T0)
                .with(d -> d.fields(Map.of(FieldName.TOTAL_AMOUNT, FieldValue.extracted("10.00", 0.9)))
                        .lineItems(List.of(new LineItem("x", "1", null, "10.00", 0.8)))
                        .startedAt(T0).finishedAt(T0.plusMillis(42)));
        DocumentRecord back = Json.read(Json.write(r), DocumentRecord.class);
        assertEquals(Json.write(r), Json.write(back));
        assertEquals("10.00", back.fields().get(FieldName.TOTAL_AMOUNT).value());
        assertEquals(42, back.processingMillis());
        assertTrue(Json.write(r).contains("\"totalAmount\""));
    }
}
