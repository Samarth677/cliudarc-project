package com.cloudarc.core.model;

import java.util.List;
import java.util.Map;

/**
 * What an extraction engine returns, whichever engine it was.
 *
 * @param engine           e.g. "pdfbox+rules" or "textract-expense"
 * @param confidenceMethod how to read the confidence numbers: a rule score is not an OCR probability
 */
public record Extraction(String engine, ConfidenceMethod confidenceMethod, int pageCount, String text,
                         Map<FieldName, FieldValue> fields, List<LineItem> lineItems, List<KeyValue> keyValues) {
    public enum ConfidenceMethod { RULE_SCORE, TEXTRACT }

    public Extraction {
        fields = fields == null ? Map.of() : fields;
        lineItems = lineItems == null ? List.of() : List.copyOf(lineItems);
        keyValues = keyValues == null ? List.of() : List.copyOf(keyValues);
    }
}
