package com.cloudarc.core.model;

import com.cloudarc.core.error.ValidationException;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** The named values CloudArc extracts from invoices and receipts. */
public enum FieldName {
    VENDOR_NAME("vendorName", Kind.TEXT),
    CUSTOMER_NAME("customerName", Kind.TEXT),
    INVOICE_NUMBER("invoiceNumber", Kind.TEXT),
    INVOICE_DATE("invoiceDate", Kind.DATE),
    DUE_DATE("dueDate", Kind.DATE),
    SUBTOTAL("subtotal", Kind.AMOUNT),
    TAX("tax", Kind.AMOUNT),
    TOTAL_AMOUNT("totalAmount", Kind.AMOUNT),
    CURRENCY("currency", Kind.CURRENCY);

    public enum Kind { TEXT, DATE, AMOUNT, CURRENCY }

    private final String json;
    private final Kind kind;

    FieldName(String json, Kind kind) {
        this.json = json;
        this.kind = kind;
    }

    @JsonValue
    public String json() {
        return json;
    }

    public Kind kind() {
        return kind;
    }

    @JsonCreator
    public static FieldName fromJson(String value) {
        for (FieldName f : values()) {
            if (f.json.equals(value)) {
                return f;
            }
        }
        throw new ValidationException("fields", "unknown field name");
    }
}
