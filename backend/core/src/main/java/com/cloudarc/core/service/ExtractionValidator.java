package com.cloudarc.core.service;

import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.model.ReviewWarning;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Cross-checks extracted values against each other. It reports problems and never corrects them. */
public final class ExtractionValidator {
    private static final BigDecimal TOLERANCE = new BigDecimal("0.02");
    private static final double LOW_CONFIDENCE = 0.75;

    private ExtractionValidator() {
    }

    public static List<ReviewWarning> check(DocumentType type, Map<FieldName, FieldValue> fields,
                                            List<LineItem> items, boolean itemsTruncated) {
        List<ReviewWarning> out = new ArrayList<>();
        for (FieldName f : type.expectedFields()) {
            if (!fields.containsKey(f)) {
                out.add(new ReviewWarning("MISSING_FIELD", f, "Not found in the document. Add it if you can see it."));
            }
        }
        fields.forEach((name, v) -> {
            if (v.confidence() != null && v.confidence() < LOW_CONFIDENCE) {
                out.add(new ReviewWarning("LOW_CONFIDENCE", name, "Low confidence. Check this against the PDF."));
            }
        });

        BigDecimal subtotal = amount(fields, FieldName.SUBTOTAL);
        BigDecimal tax = amount(fields, FieldName.TAX);
        BigDecimal total = amount(fields, FieldName.TOTAL_AMOUNT);
        if (subtotal != null && tax != null && total != null
                && subtotal.add(tax).subtract(total).abs().compareTo(TOLERANCE) > 0) {
            out.add(new ReviewWarning("TOTAL_MISMATCH", FieldName.TOTAL_AMOUNT,
                    "Subtotal plus tax is " + subtotal.add(tax).toPlainString() + ", but the total is "
                            + total.toPlainString() + ". A discount, tip or shipping charge may explain it."));
        }
        if (subtotal != null && !items.isEmpty()) {
            BigDecimal sum = BigDecimal.ZERO;
            boolean complete = true;
            for (LineItem i : items) {
                complete &= i.amount() != null;
                sum = i.amount() == null ? sum : sum.add(new BigDecimal(i.amount()));
            }
            if (complete && sum.subtract(subtotal).abs().compareTo(TOLERANCE) > 0) {
                out.add(new ReviewWarning("LINE_ITEMS_MISMATCH", FieldName.SUBTOTAL,
                        "Line items add up to " + sum.toPlainString() + ", but the subtotal is "
                                + subtotal.toPlainString() + "."));
            }
        }
        FieldValue issued = fields.get(FieldName.INVOICE_DATE);
        FieldValue due = fields.get(FieldName.DUE_DATE);
        if (issued != null && due != null
                && LocalDate.parse(due.value()).isBefore(LocalDate.parse(issued.value()))) {
            out.add(new ReviewWarning("DUE_BEFORE_ISSUE", FieldName.DUE_DATE,
                    "The due date is earlier than the invoice date."));
        }
        if (itemsTruncated) {
            out.add(new ReviewWarning("LINE_ITEMS_TRUNCATED", null,
                    "Only the first " + ProcessingService.MAX_LINE_ITEMS + " line items were kept."));
        }
        return out;
    }

    private static BigDecimal amount(Map<FieldName, FieldValue> fields, FieldName name) {
        FieldValue v = fields.get(name);
        return v == null ? null : new BigDecimal(v.value());
    }
}
