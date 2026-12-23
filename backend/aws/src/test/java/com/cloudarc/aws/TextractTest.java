package com.cloudarc.aws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.FieldName;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.textract.TextractClient;
import software.amazon.awssdk.services.textract.model.BadDocumentException;
import software.amazon.awssdk.services.textract.model.Block;
import software.amazon.awssdk.services.textract.model.BlockType;
import software.amazon.awssdk.services.textract.model.DocumentMetadata;
import software.amazon.awssdk.services.textract.model.EntityType;
import software.amazon.awssdk.services.textract.model.ExpenseCurrency;
import software.amazon.awssdk.services.textract.model.ExpenseDetection;
import software.amazon.awssdk.services.textract.model.ExpenseDocument;
import software.amazon.awssdk.services.textract.model.ExpenseField;
import software.amazon.awssdk.services.textract.model.ExpenseType;
import software.amazon.awssdk.services.textract.model.GetDocumentTextDetectionRequest;
import software.amazon.awssdk.services.textract.model.GetDocumentTextDetectionResponse;
import software.amazon.awssdk.services.textract.model.JobStatus;
import software.amazon.awssdk.services.textract.model.LineItemFields;
import software.amazon.awssdk.services.textract.model.LineItemGroup;
import software.amazon.awssdk.services.textract.model.Relationship;
import software.amazon.awssdk.services.textract.model.RelationshipType;
import software.amazon.awssdk.services.textract.model.StartExpenseAnalysisRequest;
import software.amazon.awssdk.services.textract.model.StartExpenseAnalysisResponse;

class TextractTest {
    private final TextractClient client = mock(TextractClient.class);
    private final TextractJobs jobs = new TextractJobs(client, "bucket", "topic", "role");

    private static ExpenseField field(String type, String value, float confidence, String currency) {
        ExpenseField.Builder b = ExpenseField.builder().type(ExpenseType.builder().text(type).build())
                .valueDetection(ExpenseDetection.builder().text(value).confidence(confidence).build());
        return currency == null ? b.build()
                : b.currency(ExpenseCurrency.builder().code(currency).confidence(99f).build()).build();
    }

    private static Block line(String text) {
        return Block.builder().id(text).blockType(BlockType.LINE).text(text).build();
    }

    @Test
    void mapsExpenseFieldsAndNormalisesThem() {
        ExpenseDocument doc = ExpenseDocument.builder().summaryFields(
                field("VENDOR_NAME", "Acme\nLtd", 98.7f, null), field("VENDOR_NAME", "Wrong", 40f, null),
                field("INVOICE_RECEIPT_DATE", "03/04/2026", 97f, null), field("DUE_DATE", "on receipt", 90f, null),
                field("TOTAL", "£1,200.50", 99f, "GBP"), field("OTHER", "x", 99f, null))
                .lineItemGroups(LineItemGroup.builder().lineItems(LineItemFields.builder().lineItemExpenseFields(
                        field("ITEM", "Widget", 90f, null), field("QUANTITY", "2", 80f, null),
                        field("PRICE", "£10.00", 100f, null), field("EXPENSE_ROW", "Widget 2 10", 10f, null)).build())
                        .build())
                .blocks(line("Hello"), line("World")).build();
        Extraction x = TextractMapper.expense(List.of(doc), 1);
        assertEquals("Acme Ltd", x.fields().get(FieldName.VENDOR_NAME).value());
        assertEquals(0.987, x.fields().get(FieldName.VENDOR_NAME).confidence());
        assertEquals("GBP", x.fields().get(FieldName.CURRENCY).value());
        assertEquals("2026-04-03", x.fields().get(FieldName.INVOICE_DATE).value(), "day first outside the US");
        assertEquals(0.6, x.fields().get(FieldName.INVOICE_DATE).confidence());
        assertNull(x.fields().get(FieldName.DUE_DATE), "text that is not a date is dropped, not guessed");
        assertEquals("1200.50", x.fields().get(FieldName.TOTAL_AMOUNT).value());
        assertEquals("10.00", x.lineItems().get(0).amount());
        assertEquals(0.9, x.lineItems().get(0).confidence(), 1e-6);
        assertEquals("Hello\nWorld", x.text());
    }

    @Test
    void linksFormLabelsToTheirValues() {
        Block key = Block.builder().id("k").blockType(BlockType.KEY_VALUE_SET).entityTypes(EntityType.KEY)
                .confidence(95f).relationships(
                        Relationship.builder().type(RelationshipType.CHILD).ids("w1").build(),
                        Relationship.builder().type(RelationshipType.VALUE).ids("v").build()).build();
        Block value = Block.builder().id("v").blockType(BlockType.KEY_VALUE_SET).entityTypes(EntityType.VALUE)
                .relationships(Relationship.builder().type(RelationshipType.CHILD).ids("w2", "w3").build()).build();
        Block w1 = Block.builder().id("w1").blockType(BlockType.WORD).text("Balance:").build();
        Block w2 = Block.builder().id("w2").blockType(BlockType.WORD).text("10").build();
        Block w3 = Block.builder().id("w3").blockType(BlockType.WORD).text("USD").build();
        Extraction x = TextractMapper.analysis(List.of(key, value, w1, w2, w3), 1);
        assertEquals(1, x.keyValues().size());
        assertEquals("Balance", x.keyValues().get(0).key());
        assertEquals("10 USD", x.keyValues().get(0).value());
    }

    @Test
    void readsEveryResultPage() {
        when(client.getDocumentTextDetection(any(GetDocumentTextDetectionRequest.class)))
                .thenReturn(GetDocumentTextDetectionResponse.builder().jobStatus(JobStatus.SUCCEEDED).blocks(line("one"))
                        .documentMetadata(DocumentMetadata.builder().pages(7).build()).nextToken("n").build())
                .thenReturn(GetDocumentTextDetectionResponse.builder().jobStatus(JobStatus.SUCCEEDED)
                        .blocks(line("two")).build());
        Extraction x = jobs.collect(DocumentType.GENERAL, "job");
        assertEquals("one\ntwo", x.text());
        assertEquals(7, x.pageCount());
    }

    @Test
    void refusesPartialResults() {
        when(client.getDocumentTextDetection(any(GetDocumentTextDetectionRequest.class))).thenReturn(
                GetDocumentTextDetectionResponse.builder().jobStatus(JobStatus.PARTIAL_SUCCESS).build());
        assertThrows(ProcessingException.class, () -> jobs.collect(DocumentType.GENERAL, "job"));
    }

    @Test
    void startsExpenseAnalysisWithNotificationAndIdempotencyToken() {
        when(client.startExpenseAnalysis(any(StartExpenseAnalysisRequest.class)))
                .thenReturn(StartExpenseAnalysisResponse.builder().jobId("j1").build());
        assertEquals("j1", jobs.start(DocumentType.RECEIPT, "uploads/a.pdf", "a.1", "tok"));
        ArgumentCaptor<StartExpenseAnalysisRequest> c = ArgumentCaptor.forClass(StartExpenseAnalysisRequest.class);
        verify(client).startExpenseAnalysis(c.capture());
        assertEquals("a.1", c.getValue().jobTag());
        assertEquals("tok", c.getValue().clientRequestToken());
        assertEquals("topic", c.getValue().notificationChannel().snsTopicArn());
    }

    @Test
    void unreadableDocumentsArePermanentFailures() {
        when(client.startExpenseAnalysis(any(StartExpenseAnalysisRequest.class))).thenThrow(
                BadDocumentException.builder().awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode("BadDocumentException").build()).statusCode(400).build());
        assertThrows(ProcessingException.class, () -> jobs.start(DocumentType.INVOICE, "k", "t", "c"));
    }
}
