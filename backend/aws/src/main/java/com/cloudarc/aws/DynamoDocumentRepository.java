package com.cloudarc.aws;

import com.cloudarc.core.error.ConflictException;
import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentSummary;
import com.cloudarc.core.port.DocumentRepository;
import com.cloudarc.core.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

/** Documents and workflow task tokens in one table. Lists are index queries; nothing here scans. */
final class DynamoDocumentRepository implements DocumentRepository {
    static final String BY_CREATED = "byCreated";
    static final String BY_STATUS = "byStatus";
    private static final String LIST_KEY = "DOCUMENT";
    private static final Duration ABANDONED_AFTER = Duration.ofDays(1);

    private final DynamoDbClient db;
    private final String table;

    DynamoDocumentRepository(DynamoDbClient db, String table) {
        this.db = db;
        this.table = table;
    }

    @Override
    public Optional<DocumentRecord> find(String id) {
        // Strongly consistent, because each workflow stage reads what the previous stage has just written.
        Map<String, AttributeValue> item = AwsErrors.call(() -> db.getItem(GetItemRequest.builder()
                .tableName(table).key(Map.of("id", Attributes.string(id))).consistentRead(true).build())).item();
        return item == null || item.isEmpty() ? Optional.empty() : Optional.of(read(item, DocumentRecord.class));
    }

    @Override
    public DocumentRecord create(DocumentRecord record) {
        DocumentRecord first = record.with(d -> d.version(1));
        put(first, "attribute_not_exists(id)", Map.of(), Map.of());
        return first;
    }

    @Override
    public DocumentRecord update(DocumentRecord record) {
        DocumentRecord next = record.with(d -> d.version(record.version() + 1));
        put(next, "#version = :expected", Map.of("#version", "version"),
                Map.of(":expected", Attributes.number(record.version())));
        return next;
    }

    private void put(DocumentRecord r, String condition, Map<String, String> names,
                     Map<String, AttributeValue> values) {
        PutItemRequest.Builder request = PutItemRequest.builder().tableName(table).item(item(r))
                .conditionExpression(condition);
        if (!names.isEmpty()) { // DynamoDB rejects empty maps here.
            request.expressionAttributeNames(names).expressionAttributeValues(values);
        }
        try {
            AwsErrors.call(() -> db.putItem(request.build()));
        } catch (ConditionalCheckFailedException e) {
            throw new ConflictException("This document was changed by someone else. Reload and try again.");
        }
    }

    static Map<String, AttributeValue> item(DocumentRecord r) {
        Map<String, AttributeValue> item = new HashMap<>(
                Attributes.fromObject(Json.MAPPER.<JsonNode>valueToTree(r)));
        // Copies of nested or derived values, at the top level so that the indexes can project them.
        item.putAll(Attributes.fromObject(Json.MAPPER.<JsonNode>valueToTree(DocumentSummary.of(r))));
        item.put("listKey", Attributes.string(LIST_KEY));
        // Numeric, because ISO strings with and without fractional seconds do not sort correctly as text.
        item.put("createdMs", Attributes.number(r.createdAt().toEpochMilli()));
        if (r.status() == DocumentStatus.PENDING_UPLOAD) {
            item.put("expiresAt", Attributes.number(r.createdAt().plus(ABANDONED_AFTER).getEpochSecond()));
        }
        return item;
    }

    private static <T> T read(Map<String, AttributeValue> item, Class<T> type) {
        return Json.MAPPER.convertValue(Attributes.toObject(item), type);
    }

    @Override
    public void delete(String id) {
        AwsErrors.call(() -> db.deleteItem(DeleteItemRequest.builder().tableName(table)
                .key(Map.of("id", Attributes.string(id))).build()));
    }

    @Override
    public List<DocumentSummary> listNewest(DocumentStatus status, int limit) {
        List<DocumentSummary> out = new ArrayList<>();
        Map<String, AttributeValue> from = null;
        do {
            QueryRequest.Builder q = QueryRequest.builder().tableName(table)
                    .indexName(status == null ? BY_CREATED : BY_STATUS)
                    .keyConditionExpression("#key = :value")
                    .expressionAttributeNames(Map.of("#key", status == null ? "listKey" : "status"))
                    .expressionAttributeValues(Map.of(":value",
                            Attributes.string(status == null ? LIST_KEY : status.name())))
                    .scanIndexForward(false).limit(limit - out.size());
            if (from != null) {
                q.exclusiveStartKey(from);
            }
            QueryResponse page = AwsErrors.call(() -> db.query(q.build()));
            page.items().forEach(i -> out.add(read(i, DocumentSummary.class)));
            from = page.hasLastEvaluatedKey() ? page.lastEvaluatedKey() : null;
        } while (from != null && out.size() < limit);
        return out;
    }

    /** Remembers which paused workflow step a Textract job belongs to. Expires on its own. */
    void saveTaskToken(String jobTag, String token, long expiresAtEpochSecond) {
        AwsErrors.call(() -> db.putItem(PutItemRequest.builder().tableName(table).item(Map.of(
                "id", Attributes.string("TASK#" + jobTag), "taskToken", Attributes.string(token),
                "expiresAt", Attributes.number(expiresAtEpochSecond))).build()));
    }

    Optional<String> findTaskToken(String jobTag) {
        Map<String, AttributeValue> item = AwsErrors.call(() -> db.getItem(GetItemRequest.builder().tableName(table)
                .key(Map.of("id", Attributes.string("TASK#" + jobTag))).consistentRead(true).build())).item();
        return item == null || item.isEmpty() ? Optional.empty() : Optional.of(item.get("taskToken").s());
    }
}
