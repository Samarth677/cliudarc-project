package com.cloudarc.aws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.error.RetryableProcessingException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.util.Json;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughputExceededException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

class DynamoDocumentRepositoryTest {
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private final DynamoDbClient db = mock(DynamoDbClient.class);
    private final DynamoDocumentRepository repository = new DynamoDocumentRepository(db, "docs");

    private static DocumentRecord record() {
        return DocumentRecord.create("a", DocumentType.INVOICE, "a.pdf", 10, "uploads/a.pdf", false, T0);
    }

    private PutItemRequest lastPut() {
        ArgumentCaptor<PutItemRequest> c = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(db, org.mockito.Mockito.atLeastOnce()).putItem(c.capture());
        return c.getValue();
    }

    @Test
    void aFullRecordSurvivesConversionToAttributesAndBack() {
        when(db.putItem(any(PutItemRequest.class))).thenReturn(PutItemResponse.builder().build());
        DocumentRecord full = record().with(d -> d.extraction(new Extraction("e", Extraction.ConfidenceMethod.TEXTRACT,
                2, "t", Map.of(FieldName.VENDOR_NAME, FieldValue.extracted("Acme", 0.91)),
                List.of(new LineItem("x", "1", null, "5.00", 0.8)), List.of())).edited()
                .startedAt(T0).finishedAt(T0.plusMillis(1500)));
        DocumentRecord saved = repository.create(full);
        Map<String, AttributeValue> item = lastPut().item();
        when(db.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(item).build());
        assertEquals(Json.write(saved), Json.write(repository.find("a").orElseThrow()));
        assertEquals("Acme", item.get("vendorName").s(), "copied to the top level for the index");
        assertEquals("1500", item.get("processingMillis").n());
        assertFalse(item.containsKey("textKey"), "nulls are not stored");
    }

    @Test
    void writesAreConditional() {
        when(db.putItem(any(PutItemRequest.class))).thenReturn(PutItemResponse.builder().build());
        repository.create(record());
        assertEquals("attribute_not_exists(id)", lastPut().conditionExpression());
        DocumentRecord updated = repository.update(record().with(d -> d.version(4)));
        assertEquals(5, updated.version());
        assertEquals("4", lastPut().expressionAttributeValues().get(":expected").n());
        when(db.putItem(any(PutItemRequest.class))).thenThrow(ConditionalCheckFailedException.builder().build());
        assertThrows(ConflictException.class, () -> repository.update(record()));
    }

    @Test
    void abandonedUploadsExpireButRealDocumentsDoNot() {
        assertTrue(DynamoDocumentRepository.item(record()).containsKey("expiresAt"));
        assertFalse(DynamoDocumentRepository.item(record().with(d -> d.moveTo(DocumentStatus.UPLOADED, T0, null)))
                .containsKey("expiresAt"));
    }

    @Test
    void listsFromAnIndexAndFollowsPages() {
        Map<String, AttributeValue> item = DynamoDocumentRepository.item(record());
        when(db.query(any(QueryRequest.class)))
                .thenReturn(QueryResponse.builder().items(List.of(item))
                        .lastEvaluatedKey(Map.of("id", Attributes.string("a"))).build())
                .thenReturn(QueryResponse.builder().items(List.of(item)).build());
        assertEquals(2, repository.listNewest(DocumentStatus.FAILED, 10).size());
        ArgumentCaptor<QueryRequest> q = ArgumentCaptor.forClass(QueryRequest.class);
        verify(db, times(2)).query(q.capture());
        assertEquals("byStatus", q.getAllValues().get(0).indexName());
        assertEquals(Integer.valueOf(9), q.getAllValues().get(1).limit());
        assertFalse(q.getAllValues().get(1).exclusiveStartKey().isEmpty());
    }

    @Test
    void throttlingIsReportedAsRetryable() {
        when(db.getItem(any(GetItemRequest.class))).thenThrow(ProvisionedThroughputExceededException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("ProvisionedThroughputExceededException").build())
                .statusCode(400).build());
        assertThrows(RetryableProcessingException.class, () -> repository.find("a"));
    }
}
