package com.cloudarc.core.service;

import com.cloudarc.core.error.ValidationException;
import com.cloudarc.core.model.FieldName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Validates values typed by a reviewer and converts them to the same canonical form extraction uses. */
final class FieldInput {
    private static final int MAX_TEXT = 300;

    private FieldInput() {
    }

    static String normalize(FieldName name, String raw) {
        return switch (name.kind()) {
            case TEXT -> text(name.json(), raw);
            case DATE -> {
                try {
                    yield LocalDate.parse(raw.trim()).toString();
                } catch (DateTimeParseException e) {
                    throw new ValidationException(name.json(), "must be a date like 2026-01-31");
                }
            }
            case AMOUNT -> amount(name.json(), raw);
            case CURRENCY -> {
                String code = raw.trim().toUpperCase(Locale.ROOT);
                if (!code.matches("[A-Z]{3}")) {
                    throw new ValidationException(name.json(), "must be a three-letter code like USD");
                }
                yield code;
            }
        };
    }

    static String text(String field, String raw) {
        String v = raw.replaceAll("\\p{Cntrl}", " ").trim();
        if (v.length() > MAX_TEXT) {
            throw new ValidationException(field, "must be at most " + MAX_TEXT + " characters");
        }
        return v;
    }

    static String amount(String field, String raw) {
        String v = raw.trim().replace(",", "");
        if (!v.matches("-?\\d{1,15}(\\.\\d{1,4})?")) {
            throw new ValidationException(field, "must be a number like 1250.00");
        }
        return new BigDecimal(v).toPlainString();
    }
}
