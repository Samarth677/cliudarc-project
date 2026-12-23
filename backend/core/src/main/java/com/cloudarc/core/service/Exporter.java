package com.cloudarc.core.service;

import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.KeyValue;
import com.cloudarc.core.model.LineItem;
import com.cloudarc.core.util.Json;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Produces the downloadable JSON and CSV. Values the document did not contain are null or empty. */
public final class Exporter {
    private Exporter() {
    }

    public static String json(DocumentRecord d) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("documentId", d.id());
        out.put("documentType", d.type());
        out.put("filename", d.filename());
        out.put("status", d.status());
        out.put("demo", d.demo());
        out.put("createdAt", d.createdAt());
        out.put("processingMillis", d.processingMillis());
        out.put("engine", d.engine());
        out.put("confidence", d.confidence());
        out.put("confidenceMethod", d.confidenceMethod());
        Map<String, Object> fields = new LinkedHashMap<>();
        for (FieldName f : FieldName.values()) {
            fields.put(f.json(), d.fields().get(f));
        }
        out.put("fields", fields);
        out.put("lineItems", d.lineItems());
        out.put("keyValues", d.keyValues());
        out.put("warnings", d.warnings());
        try {
            return Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(out);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * One row per line item with the document's fields repeated, so the file pivots cleanly in a spreadsheet.
     * Documents without line items produce one row.
     */
    public static String csv(DocumentRecord d) {
        StringBuilder b = new StringBuilder("document_id,filename,document_type");
        for (FieldName f : FieldName.values()) {
            b.append(',').append(f.name().toLowerCase(java.util.Locale.ROOT));
        }
        b.append(",line_description,line_quantity,line_unit_price,line_amount\r\n");
        List<LineItem> items = d.lineItems().isEmpty()
                ? List.of(new LineItem(null, null, null, null, null)) : d.lineItems();
        for (LineItem i : items) {
            b.append(cell(d.id())).append(',').append(cell(d.filename())).append(',').append(d.type());
            for (FieldName f : FieldName.values()) {
                FieldValue v = d.fields().get(f);
                b.append(',').append(cell(v == null ? null : v.value()));
            }
            for (String s : new String[] {i.description(), i.quantity(), i.unitPrice(), i.amount()}) {
                b.append(',').append(cell(s));
            }
            b.append("\r\n");
        }
        if (!d.keyValues().isEmpty()) {
            b.append("\r\nkey,value\r\n");
            for (KeyValue kv : d.keyValues()) {
                b.append(cell(kv.key())).append(',').append(cell(kv.value())).append("\r\n");
            }
        }
        return b.toString();
    }

    /** Quotes when needed, and defuses text that a spreadsheet would run as a formula. */
    static String cell(String s) {
        if (s == null) {
            return "";
        }
        boolean number = s.matches("-?\\d+(\\.\\d+)?");
        String v = !number && !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? "'" + s : s;
        return v.matches("(?s).*[\",\r\n].*") ? '"' + v.replace("\"", "\"\"") + '"' : v;
    }
}
