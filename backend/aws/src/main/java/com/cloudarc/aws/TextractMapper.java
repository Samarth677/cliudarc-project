package com.cloudarc.aws;

import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.model.Extraction.ConfidenceMethod;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.KeyValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.parse.Amounts;
import com.cloudarc.core.parse.Dates;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import software.amazon.awssdk.services.textract.model.Block;
import software.amazon.awssdk.services.textract.model.BlockType;
import software.amazon.awssdk.services.textract.model.EntityType;
import software.amazon.awssdk.services.textract.model.ExpenseDocument;
import software.amazon.awssdk.services.textract.model.ExpenseField;
import software.amazon.awssdk.services.textract.model.LineItemFields;
import software.amazon.awssdk.services.textract.model.LineItemGroup;
import software.amazon.awssdk.services.textract.model.Relationship;
import software.amazon.awssdk.services.textract.model.RelationshipType;

/** Turns Textract responses into CloudArc's own model. Pure functions, so they are easy to test. */
final class TextractMapper {
    private static final Map<String, FieldName> SUMMARY = Map.of("VENDOR_NAME", FieldName.VENDOR_NAME,
            "RECEIVER_NAME", FieldName.CUSTOMER_NAME, "INVOICE_RECEIPT_ID", FieldName.INVOICE_NUMBER,
            "INVOICE_RECEIPT_DATE", FieldName.INVOICE_DATE, "DUE_DATE", FieldName.DUE_DATE,
            "SUBTOTAL", FieldName.SUBTOTAL, "TAX", FieldName.TAX, "TOTAL", FieldName.TOTAL_AMOUNT);
    private static final double AMBIGUOUS_DATE = 0.60;

    private TextractMapper() {
    }

    static Extraction expense(List<ExpenseDocument> documents, int pages) {
        List<ExpenseField> summary = documents.stream().flatMap(d -> d.summaryFields().stream()).toList();
        Map<FieldName, FieldValue> fields = new EnumMap<>(FieldName.class);
        // Textract attaches a currency to each amount. The most confident one wins.
        for (ExpenseField f : summary) {
            if (f.currency() != null && f.currency().code() != null) {
                keepBest(fields, FieldName.CURRENCY, f.currency().code(), ratio(f.currency().confidence()));
            }
        }
        FieldValue currency = fields.get(FieldName.CURRENCY);
        boolean monthFirst = currency == null || currency.value().equals("USD");
        for (ExpenseField f : summary) {
            FieldName name = f.type() == null ? null : SUMMARY.get(f.type().text());
            if (name != null && text(f) != null) {
                put(fields, name, text(f), ratio(f.valueDetection().confidence()), monthFirst);
            }
        }
        List<LineItem> items = documents.stream().flatMap(d -> d.lineItemGroups().stream())
                .map(LineItemGroup::lineItems).flatMap(List::stream).map(TextractMapper::lineItem)
                .flatMap(Optional::stream).toList();
        String text = lines(documents.stream().flatMap(d -> d.blocks().stream()).toList());
        return new Extraction("textract-expense", ConfidenceMethod.TEXTRACT, pages, text, fields, items, List.of());
    }

    static Extraction analysis(List<Block> blocks, int pages) {
        return new Extraction("textract-forms", ConfidenceMethod.TEXTRACT, pages, lines(blocks), Map.of(), List.of(),
                keyValues(blocks));
    }

    static Extraction text(List<Block> blocks, int pages) {
        return new Extraction("textract-text", ConfidenceMethod.TEXTRACT, pages, lines(blocks), Map.of(), List.of(),
                List.of());
    }

    /** A value that cannot be read as the kind of data the field holds is dropped. It is still in the text. */
    private static void put(Map<FieldName, FieldValue> fields, FieldName name, String raw, double confidence,
                            boolean monthFirst) {
        switch (name.kind()) {
            case AMOUNT -> Amounts.parse(raw).ifPresent(v -> keepBest(fields, name, v, confidence));
            case DATE -> Dates.find(raw, monthFirst).ifPresent(d -> keepBest(fields, name, d.date().toString(),
                    d.ambiguous() ? Math.min(AMBIGUOUS_DATE, confidence) : confidence));
            default -> keepBest(fields, name, raw.replaceAll("\\s+", " ").trim(), confidence);
        }
    }

    private static void keepBest(Map<FieldName, FieldValue> fields, FieldName name, String value, double confidence) {
        FieldValue old = fields.get(name);
        if (old == null || confidence > old.confidence()) {
            fields.put(name, FieldValue.extracted(value, confidence));
        }
    }

    private static Optional<LineItem> lineItem(LineItemFields row) {
        Map<String, String> cells = new HashMap<>();
        List<Double> scores = new ArrayList<>();
        for (ExpenseField f : row.lineItemExpenseFields()) {
            if (f.type() != null && text(f) != null) {
                cells.putIfAbsent(f.type().text(), text(f).replaceAll("\\s+", " ").trim());
                if (!"EXPENSE_ROW".equals(f.type().text())) {
                    scores.add(ratio(f.valueDetection().confidence()));
                }
            }
        }
        if (cells.get("ITEM") == null && cells.get("PRICE") == null) {
            return Optional.empty();
        }
        return Optional.of(new LineItem(cells.get("ITEM"), amount(cells.get("QUANTITY")),
                amount(cells.get("UNIT_PRICE")), amount(cells.get("PRICE")),
                scores.stream().mapToDouble(Double::doubleValue).average().orElse(0)));
    }

    private static String amount(String raw) {
        return raw == null ? null : Amounts.parse(raw).orElse(null);
    }

    private static String text(ExpenseField f) {
        String t = f.valueDetection() == null ? null : f.valueDetection().text();
        return t == null || t.isBlank() ? null : t;
    }

    private static String lines(List<Block> blocks) {
        return blocks.stream().filter(b -> b.blockType() == BlockType.LINE).map(Block::text)
                .collect(Collectors.joining("\n"));
    }

    /** Follows KEY block -> VALUE block -> WORD blocks, which is how Textract links form labels to values. */
    private static List<KeyValue> keyValues(List<Block> blocks) {
        Map<String, Block> byId = blocks.stream().collect(Collectors.toMap(Block::id, b -> b, (a, b) -> a));
        List<KeyValue> out = new ArrayList<>();
        for (Block key : blocks) {
            if (key.blockType() != BlockType.KEY_VALUE_SET || !key.entityTypes().contains(EntityType.KEY)) {
                continue;
            }
            String label = words(key, byId).replaceAll("\\s*:$", "");
            String value = related(key, RelationshipType.VALUE, byId).stream().map(v -> words(v, byId))
                    .collect(Collectors.joining(" ")).trim();
            if (!label.isBlank() && !value.isBlank()) {
                out.add(new KeyValue(label, value, ratio(key.confidence())));
            }
        }
        return out;
    }

    private static String words(Block parent, Map<String, Block> byId) {
        return related(parent, RelationshipType.CHILD, byId).stream().filter(b -> b.blockType() == BlockType.WORD)
                .map(Block::text).collect(Collectors.joining(" "));
    }

    private static List<Block> related(Block b, RelationshipType type, Map<String, Block> byId) {
        List<Block> out = new ArrayList<>();
        for (Relationship r : b.relationships()) {
            if (r.type() == type) {
                r.ids().stream().map(byId::get).filter(java.util.Objects::nonNull).forEach(out::add);
            }
        }
        return out;
    }

    /** Textract reports 0 to 100. The rest of the application uses 0 to 1. */
    private static double ratio(Float percent) {
        return percent == null ? 0 : Math.round(percent * 10) / 1000.0;
    }
}
