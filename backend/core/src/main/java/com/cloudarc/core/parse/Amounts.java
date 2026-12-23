package com.cloudarc.core.parse;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads money in the formats invoices use: 1,234.56 / 1.234,56 / 1 234,56 / 1,18,000.00, with optional currency. */
public final class Amounts {
    private static final String NUMBER = "\\d{1,3}(?:[,.' \\u00a0]\\d{2,3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?";
    /** Listed rather than "any three capitals", which would read INV-1234 as an amount. */
    static final String CODES = "USD|EUR|GBP|INR|CAD|AUD|JPY|CHF|SGD|NZD|SEK|NOK|DKK";
    private static final String MARK = "(?:[$€£¥₹]|Rs\\.?|" + CODES + "|US\\$|CA\\$|A\\$)";
    private static final Pattern MONEY = Pattern.compile(
            "^(\\()?(-)?\\s*" + MARK + "?\\s*(-)?(" + NUMBER + ")\\s*" + MARK + "?(\\))?$");

    private Amounts() {
    }

    /** Parses a string that consists only of an amount. Anything else is empty rather than a guess. */
    public static Optional<String> parse(String raw) {
        Matcher m = MONEY.matcher(raw.trim());
        if (!m.matches()) {
            return Optional.empty();
        }
        String plain = plain(m.group(4));
        boolean negative = m.group(2) != null || m.group(3) != null || m.group(1) != null && m.group(5) != null;
        return Optional.of(negative ? "-" + plain : plain);
    }

    private static String plain(String n) {
        String s = n.replaceAll("[' \\u00a0]", "");
        int comma = s.lastIndexOf(',');
        int dot = s.lastIndexOf('.');
        int last = Math.max(comma, dot);
        if (last < 0) {
            return s;
        }
        char separator = s.charAt(last);
        int digitsAfter = s.length() - last - 1;
        boolean both = comma >= 0 && dot >= 0;
        boolean repeated = s.indexOf(separator) != last;
        // Three digits after a lone separator is a thousands group ("1,234"), not a decimal part.
        boolean decimal = both || !repeated && digitsAfter != 3;
        String whole = (decimal ? s.substring(0, last) : s).replaceAll("[.,]", "");
        return decimal ? whole + "." + s.substring(last + 1) : whole;
    }
}
