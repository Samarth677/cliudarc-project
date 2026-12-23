package com.cloudarc.aws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/** Converts between JSON and native DynamoDB attributes, so items stay readable in the console. */
final class Attributes {
    private Attributes() {
    }

    static AttributeValue string(String s) {
        return AttributeValue.builder().s(s).build();
    }

    static AttributeValue number(long n) {
        return AttributeValue.builder().n(Long.toString(n)).build();
    }

    /** Null members are left out, because an absent attribute says the same thing and costs nothing. */
    static Map<String, AttributeValue> fromObject(JsonNode object) {
        Map<String, AttributeValue> out = new LinkedHashMap<>();
        object.fields().forEachRemaining(e -> {
            if (!e.getValue().isNull()) {
                out.put(e.getKey(), from(e.getValue()));
            }
        });
        return out;
    }

    private static AttributeValue from(JsonNode n) {
        if (n.isObject()) {
            return AttributeValue.builder().m(fromObject(n)).build();
        }
        if (n.isArray()) {
            List<AttributeValue> items = new ArrayList<>();
            n.forEach(i -> items.add(from(i)));
            return AttributeValue.builder().l(items).build();
        }
        if (n.isNumber()) {
            return AttributeValue.builder().n(n.decimalValue().toPlainString()).build();
        }
        return n.isBoolean() ? AttributeValue.builder().bool(n.booleanValue()).build() : string(n.asText());
    }

    static ObjectNode toObject(Map<String, AttributeValue> item) {
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        item.forEach((k, v) -> out.set(k, to(v)));
        return out;
    }

    private static JsonNode to(AttributeValue v) {
        JsonNodeFactory f = JsonNodeFactory.instance;
        if (v.hasM()) {
            return toObject(v.m());
        }
        if (v.hasL()) {
            ArrayNode a = f.arrayNode();
            v.l().forEach(i -> a.add(to(i)));
            return a;
        }
        if (v.n() != null) {
            return f.numberNode(new BigDecimal(v.n()));
        }
        return v.bool() != null ? f.booleanNode(v.bool()) : f.textNode(v.s());
    }
}
