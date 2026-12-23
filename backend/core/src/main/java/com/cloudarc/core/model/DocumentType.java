package com.cloudarc.core.model;

import com.cloudarc.core.error.ValidationException;
import java.util.List;
import java.util.Locale;

/** Category chosen at upload time. It decides which extraction strategy runs. */
public enum DocumentType {
    INVOICE("Invoice", List.of(FieldName.VENDOR_NAME, FieldName.INVOICE_NUMBER, FieldName.INVOICE_DATE,
            FieldName.TOTAL_AMOUNT)),
    RECEIPT("Receipt", List.of(FieldName.VENDOR_NAME, FieldName.INVOICE_DATE, FieldName.TOTAL_AMOUNT)),
    FINANCIAL("Financial document", List.of()),
    GENERAL("General PDF", List.of());

    private final String label;
    private final List<FieldName> expectedFields;

    DocumentType(String label, List<FieldName> expectedFields) {
        this.label = label;
        this.expectedFields = expectedFields;
    }

    public String label() {
        return label;
    }

    /** Fields whose absence is reported to the reviewer. They are never filled in by guessing. */
    public List<FieldName> expectedFields() {
        return expectedFields;
    }

    /** True when named invoice fields and line items are extracted, rather than only text and key-value pairs. */
    public boolean hasStructuredFields() {
        return this == INVOICE || this == RECEIPT;
    }

    public static DocumentType parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new ValidationException("documentType", "must be one of INVOICE, RECEIPT, FINANCIAL, GENERAL");
        }
    }
}
