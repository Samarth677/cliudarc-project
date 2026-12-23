package com.cloudarc.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cloudarc.core.InMemory;
import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.error.StaleWorkException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.model.ProcessingError;
import com.cloudarc.core.model.ReviewWarning;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.port.TransferUrls;
import com.cloudarc.core.port.WorkflowLauncher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkflowServicesTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-01T10:00:00Z"), ZoneOffset.UTC);
    private final InMemory.Repository repository = new InMemory.Repository();
    private final InMemory.Objects objects = new InMemory.Objects();
    private final WorkflowLauncher launcher = mock(WorkflowLauncher.class);
    private final TransferUrls urls = mock(TransferUrls.class);
    private final IngestService ingest = new IngestService(repository, objects, launcher, UploadRules.DEFAULT, CLOCK);
    private final ProcessingService processing = new ProcessingService(repository, objects, CLOCK);
    private final DocumentService documents =
            new DocumentService(repository, objects, urls, launcher, UploadRules.DEFAULT, CLOCK);
    private String id;

    @BeforeEach
    void uploadOne() {
        id = documents.createUpload("a.pdf", "application/pdf", 9, DocumentType.INVOICE, false).document().id();
        objects.put("uploads/" + id + ".pdf", "%PDF-1.7\n".getBytes(), "application/pdf");
    }

    private DocumentRecord now() {
        return repository.find(id).orElseThrow();
    }

    private static Extraction extraction(Map<FieldName, FieldValue> fields, List<LineItem> items) {
        return new Extraction("test", Extraction.ConfidenceMethod.RULE_SCORE, 1, "text", fields, items, List.of());
    }

    private void processToCompletion() {
        ingest.onObjectCreated(id);
        processing.begin(id, 1);
        processing.extracting(id, 1);
        processing.validating(id, 1);
        processing.complete(id, 1, extraction(Map.of(FieldName.TOTAL_AMOUNT, FieldValue.extracted("5.00", 0.9)),
                List.of()));
    }

    // --- duplicate and late events ---

    @Test
    void aRedeliveredEventDoesNotCreateASecondRecordOrTimelineEntry() {
        assertEquals(IngestService.Outcome.STARTED, ingest.onObjectCreated(id));
        int events = now().timeline().size();
        ingest.onObjectCreated(id); // Still QUEUED: relaunches, which the launcher de-duplicates by attempt.
        processing.begin(id, 1);
        assertEquals(IngestService.Outcome.DUPLICATE, ingest.onObjectCreated(id));
        assertEquals(1, repository.data.size());
        assertEquals(events + 1, now().timeline().size());
        verify(launcher, times(2)).launch(id, 1);
    }

    @Test
    void redeliveryFinishesTheJobWhenTheFirstLaunchFailed() {
        doThrow(new IllegalStateException("network")).doNothing().when(launcher).launch(id, 1);
        assertThrows(IllegalStateException.class, () -> ingest.onObjectCreated(id));
        assertEquals(DocumentStatus.QUEUED, now().status());
        assertEquals(IngestService.Outcome.STARTED, ingest.onObjectCreated(id));
        verify(launcher, times(2)).launch(id, 1);
    }

    @Test
    void aConcurrentDuplicateLosesTheConditionalWrite() {
        DocumentRepository racing = mock(DocumentRepository.class);
        when(racing.find(id)).thenReturn(Optional.of(now()));
        when(racing.update(any())).thenThrow(new ConflictException("lost"));
        IngestService loser = new IngestService(racing, objects, launcher, UploadRules.DEFAULT, CLOCK);
        assertEquals(IngestService.Outcome.DUPLICATE, loser.onObjectCreated(id));
        verify(launcher, never()).launch(anyString(), anyInt());
    }

    @Test
    void repeatingAStageChangesNothing() {
        processToCompletion();
        DocumentRecord done = now();
        processing.begin(id, 1);
        processing.validating(id, 1);
        processing.complete(id, 1, extraction(Map.of(), List.of()));
        assertEquals(done.version(), now().version());
        assertEquals("5.00", now().fields().get(FieldName.TOTAL_AMOUNT).value());
    }

    // --- errors ---

    @Test
    void rejectsAnUploadThatIsNotReallyAPdf() {
        objects.put("uploads/" + id + ".pdf", "<html>".getBytes(), "application/pdf");
        assertEquals(IngestService.Outcome.REJECTED, ingest.onObjectCreated(id));
        assertEquals(DocumentStatus.FAILED, now().status());
        assertEquals("NOT_A_PDF", now().error().code());
        verify(launcher, never()).launch(anyString(), anyInt());
    }

    @Test
    void ignoresObjectsWithNoRecordAndRetriesObjectsNotYetVisible() {
        assertEquals(IngestService.Outcome.UNKNOWN_DOCUMENT, ingest.onObjectCreated("nope"));
        objects.data.clear();
        assertThrows(RetryableProcessingException.class, () -> ingest.onObjectCreated(id));
    }

    @Test
    void unexpectedErrorsAreDescribedWithoutInternalDetails() {
        ProcessingError e = ProcessingService.describe(new IllegalStateException("jdbc://secret-host failed"));
        assertEquals("INTERNAL_ERROR", e.code());
        assertFalse(e.message().contains("secret"));
        assertFalse(ProcessingService.describe(new ProcessingException("X", "bad")).retryable());
    }

    @Test
    void aFailureCannotOverwriteACompletedDocument() {
        processToCompletion();
        processing.fail(id, 1, new ProcessingError("LATE", "late", true));
        assertEquals(DocumentStatus.COMPLETED, now().status());
    }

    @Test
    void workForADeletedDocumentStops() {
        ingest.onObjectCreated(id);
        documents.delete(id);
        assertThrows(StaleWorkException.class, () -> processing.begin(id, 1));
        processing.fail(id, 1, new ProcessingError("X", "x", true));
        assertTrue(objects.data.isEmpty());
    }

    // --- retry ---

    @Test
    void retryStartsANewAttemptAndOldWorkIsIgnored() {
        ingest.onObjectCreated(id);
        processing.begin(id, 1);
        processing.fail(id, 1, new ProcessingError("X", "x", true));
        DocumentRecord retried = documents.retry(id);
        assertEquals(2, retried.attempt());
        assertEquals(DocumentStatus.QUEUED, retried.status());
        assertNull(retried.error());
        verify(launcher).launch(id, 2);
        assertThrows(StaleWorkException.class, () -> processing.begin(id, 1));
        processing.fail(id, 1, new ProcessingError("OLD", "old", true));
        assertEquals(DocumentStatus.QUEUED, now().status());
        assertThrows(ConflictException.class, () -> documents.retry(id));
    }

    // --- results ---

    @Test
    void completionStoresTextOutsideTheRecord() {
        processToCompletion();
        assertEquals("text", documents.text(id).text());
        assertEquals(0L, now().processingMillis());
        assertEquals(0.9, now().confidence());
    }

    @Test
    void veryLongTablesAreCappedWithAWarning() {
        ingest.onObjectCreated(id);
        processing.begin(id, 1);
        processing.extracting(id, 1);
        processing.validating(id, 1);
        processing.complete(id, 1, extraction(Map.of(),
                Collections.nCopies(600, new LineItem("x", "1", "1.00", "1.00", 0.9))));
        assertEquals(500, now().lineItems().size());
        assertTrue(now().warnings().stream().anyMatch(w -> w.code().equals("LINE_ITEMS_TRUNCATED")));
    }

    @Test
    void validatorReportsProblemsWithoutChangingValues() {
        List<String> codes = ExtractionValidator.check(DocumentType.INVOICE, Map.of(
                FieldName.SUBTOTAL, FieldValue.extracted("100.00", 0.95),
                FieldName.TAX, FieldValue.extracted("10.00", 0.95),
                FieldName.TOTAL_AMOUNT, FieldValue.extracted("99.00", 0.95),
                FieldName.INVOICE_DATE, FieldValue.extracted("2026-05-02", 0.60),
                FieldName.DUE_DATE, FieldValue.extracted("2026-05-01", 0.95)),
                List.of(new LineItem("x", null, null, "42.00", 0.9)), false).stream().map(ReviewWarning::code).toList();
        assertTrue(codes.containsAll(List.of("TOTAL_MISMATCH", "LINE_ITEMS_MISMATCH", "DUE_BEFORE_ISSUE",
                "LOW_CONFIDENCE", "MISSING_FIELD")), codes.toString());
    }

    // --- editing ---

    @Test
    void editsAreMarkedManualAndCheckedForConflicts() {
        processToCompletion();
        long version = now().version();
        DocumentRecord edited = documents.edit(id, new DocumentService.Edit(version, null,
                Map.of(FieldName.TOTAL_AMOUNT, "1,250.50", FieldName.CURRENCY, "usd"), null));
        assertEquals("1250.50", edited.fields().get(FieldName.TOTAL_AMOUNT).value());
        assertEquals(FieldValue.Source.MANUAL, edited.fields().get(FieldName.TOTAL_AMOUNT).source());
        assertNull(edited.fields().get(FieldName.TOTAL_AMOUNT).confidence());
        assertEquals("USD", edited.fields().get(FieldName.CURRENCY).value());
        assertThrows(ConflictException.class, () -> documents.edit(id,
                new DocumentService.Edit(version, null, Map.of(FieldName.VENDOR_NAME, "x"), null)));
    }

    @Test
    void exportEscapesQuotesAndFormulas() {
        assertEquals("\"a \"\"b\"\", c\"", Exporter.cell("a \"b\", c"));
        assertEquals("'=HYPERLINK(1)", Exporter.cell("=HYPERLINK(1)"));
        assertEquals("-12.50", Exporter.cell("-12.50"));
        assertEquals("", Exporter.cell(null));
    }
}
