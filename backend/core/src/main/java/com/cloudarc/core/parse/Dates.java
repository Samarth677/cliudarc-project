package com.cloudarc.core.parse;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds one date in a piece of text and converts it to ISO form. */
public final class Dates {
    private static final Pattern ISO = Pattern.compile("\\b(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})\\b");
    private static final Pattern NUMERIC = Pattern.compile("\\b(\\d{1,2})([-/.])(\\d{1,2})\\2(\\d{4}|\\d{2})\\b");
    private static final Pattern DAY_FIRST =
            Pattern.compile("\\b(\\d{1,2})(?:st|nd|rd|th)?[ -]([A-Za-z]{3,9})\\.?,?[ -](\\d{4})\\b");
    private static final Pattern MONTH_FIRST =
            Pattern.compile("\\b([A-Za-z]{3,9})\\.? (\\d{1,2})(?:st|nd|rd|th)?,? (\\d{4})\\b");
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep",
            "oct", "nov", "dec");

    private Dates() {
    }

    /** @param ambiguous true for something like 03/04/2026, where the order had to come from context */
    public record Parsed(LocalDate date, boolean ambiguous) {
    }

    public static Optional<Parsed> find(String text, boolean monthFirst) {
        Matcher m = ISO.matcher(text);
        if (m.find()) {
            return of(num(m, 1), num(m, 2), num(m, 3), false);
        }
        m = DAY_FIRST.matcher(text);
        if (m.find() && month(m.group(2)) > 0) {
            return of(num(m, 3), month(m.group(2)), num(m, 1), false);
        }
        m = MONTH_FIRST.matcher(text);
        if (m.find() && month(m.group(1)) > 0) {
            return of(num(m, 3), month(m.group(1)), num(m, 2), false);
        }
        m = NUMERIC.matcher(text);
        if (m.find()) {
            int a = num(m, 1);
            int b = num(m, 3);
            int year = num(m, 4) < 100 ? 2000 + num(m, 4) : num(m, 4);
            if (a > 12) {
                return of(year, b, a, false);
            }
            if (b > 12) {
                return of(year, a, b, false);
            }
            // Dotted dates are day-first by convention wherever they are used.
            boolean dotted = ".".equals(m.group(2));
            boolean useMonthFirst = monthFirst && !dotted;
            return of(year, useMonthFirst ? a : b, useMonthFirst ? b : a, a != b && !dotted);
        }
        return Optional.empty();
    }

    private static Optional<Parsed> of(int year, int month, int day, boolean ambiguous) {
        try {
            return Optional.of(new Parsed(LocalDate.of(year, month, day), ambiguous));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    private static int num(Matcher m, int group) {
        return Integer.parseInt(m.group(group));
    }

    private static int month(String name) {
        return MONTHS.indexOf(name.substring(0, 3).toLowerCase(Locale.ROOT)) + 1;
    }
}
