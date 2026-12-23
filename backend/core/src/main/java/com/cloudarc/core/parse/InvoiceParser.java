package com.cloudarc.core.parse;

import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.KeyValue;
import com.cloudarc.core.model.LineItem;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based extraction for invoices and receipts, used in local mode. It looks for a known label and reads the
 * value beside or below it. A field with no matching rule stays empty.
 *
 * <p>Confidence is a fixed score per rule that says how direct the evidence was. It is not a probability and is
 * not comparable with Textract's numbers, which is why the two are labelled differently in the product.
 */
public final class InvoiceParser {
    private static final double SAME_CELL = 0.97;
    private static final double NEXT_CELL = 0.95;
    private static final double BELOW = 0.85;
    private static final double INFERRED = 0.70;
    private static final double WEAK = 0.60;

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String RATE = "(?:\\s*[(@]?\\s*\\d+(?:[.,]\\d+)?\\s*%\\s*\\)?)?";

    private static final Pattern NUMBER_LABEL = Pattern.compile(
            "(?:tax )?(?:invoice|inv|receipt|bill|order|transaction|check|ref(?:erence)?)\\s*(?:number|num|no\\.?|nr\\.?|#|id)"
                    + "|invoice(?=\\s*[:#])|receipt(?=\\s*[:#])", CI);
    private static final Pattern DATE_LABEL = Pattern.compile(
            "(?:invoice|issue|issued|receipt|bill(?:ing)?|order|transaction)\\s*(?:date|on)|date(?: of issue| issued)?|issued",
            CI);
    private static final Pattern DUE_LABEL = Pattern.compile(
            "(?:payment |date )?due(?: date| by| on)?|pay by", CI);
    private static final Pattern VENDOR_LABEL = Pattern.compile("from|vendor|seller|supplier|merchant|sold by", CI);
    private static final Pattern CUSTOMER_LABEL = Pattern.compile(
            "bill(?:ed)? to|invoice(?:d)? to|sold to|customer(?: name)?|client(?: name)?|prepared for|attention", CI);
    private static final Pattern SUBTOTAL_LABEL = Pattern.compile(
            "sub[ -]?total|net (?:amount|total)|taxable (?:amount|value)|total (?:excl\\.?|excluding|before) (?:tax|vat)", CI);
    private static final Pattern TAX_LABEL = Pattern.compile(
            "(?:sales |total )?tax|vat|(?:c|s|i)?gst|hst", CI);
    /** In order of trust: "amount due" may be what is left after a part payment, so it comes last. */
    private static final List<Pattern> TOTAL_LABELS = List.of(
            Pattern.compile("grand total|invoice total|total amount|total (?:incl\\.?|including) (?:tax|vat|gst)", CI),
            Pattern.compile("total", CI),
            Pattern.compile("total due|amount due|balance due|total payable|amount payable", CI));
    private static final Pattern TITLE = Pattern.compile(
            "(?:tax |sales |commercial |pro ?forma )?(?:invoice|receipt|bill)|page \\d+.*|original|copy", CI);
    private static final Pattern COMPANY = Pattern.compile(
            ".*\\b(?:inc|llc|ltd|limited|gmbh|corp|corporation|co|company|pvt|plc|bv|sa|sarl|ag|llp)\\b\\.?$", CI);
    private static final Pattern PAGE_NOISE = Pattern.compile("page \\d+( of \\d+)?|continued.*", CI);
    private static final Pattern ISO_CURRENCY =
            Pattern.compile("\\b(" + Amounts.CODES + ")\\b");
    private static final Pattern END_OF_ITEMS = Pattern.compile(
            "(?:sub[ -]?total|net (?:amount|total)|taxable|total|amount due|balance|(?:sales )?tax|vat|[csi]?gst|discount|shipping|tip"
                    + "|notes?|payment|thank).*", CI);

    private InvoiceParser() {
    }

    public record Result(Map<FieldName, FieldValue> fields, List<LineItem> lineItems) {
    }

    public static Result parse(String text) {
        TextLayout page = TextLayout.of(text);
        Map<FieldName, FieldValue> out = new EnumMap<>(FieldName.class);

        currency(text).ifPresent(v -> out.put(FieldName.CURRENCY, v));
        boolean monthFirst = out.get(FieldName.CURRENCY) == null
                || out.get(FieldName.CURRENCY).value().equals("USD");

        labelled(page, NUMBER_LABEL, InvoiceParser::identifier, false)
                .ifPresent(v -> out.put(FieldName.INVOICE_NUMBER, v));
        date(page, DATE_LABEL, monthFirst).or(() -> firstDate(page, monthFirst))
                .ifPresent(v -> out.put(FieldName.INVOICE_DATE, v));
        date(page, DUE_LABEL, monthFirst).ifPresent(v -> out.put(FieldName.DUE_DATE, v));
        labelled(page, CUSTOMER_LABEL, InvoiceParser::name, false).ifPresent(v -> out.put(FieldName.CUSTOMER_NAME, v));
        labelled(page, VENDOR_LABEL, InvoiceParser::name, false).or(() -> letterhead(page))
                .ifPresent(v -> out.put(FieldName.VENDOR_NAME, v));

        labelled(page, withRate(SUBTOTAL_LABEL), Amounts::parse, true).ifPresent(v -> out.put(FieldName.SUBTOTAL, v));
        tax(page).ifPresent(v -> out.put(FieldName.TAX, v));
        for (Pattern p : TOTAL_LABELS) {
            Optional<FieldValue> total = labelled(page, withCurrency(p), Amounts::parse, true);
            if (total.isPresent()) {
                out.put(FieldName.TOTAL_AMOUNT, total.get());
                break;
            }
        }
        return new Result(out, lineItems(page));
    }

    /** Collects "Label: value" pairs from documents that have no fixed schema, such as statements. */
    public static List<KeyValue> keyValues(String text) {
        Pattern pair = Pattern.compile("([A-Za-z][A-Za-z0-9 /&().'-]{1,48}?)\\s*:\\s*(\\S.{0,199})");
        Map<String, KeyValue> out = new LinkedHashMap<>();
        for (List<String> line : TextLayout.of(text).lines()) {
            for (int c = 0; c < line.size() && out.size() < 200; c++) {
                String cell = line.get(c);
                Matcher m = pair.matcher(cell);
                if (m.matches()) {
                    out.putIfAbsent(m.group(1).trim(), new KeyValue(m.group(1).trim(), m.group(2).trim(), SAME_CELL));
                } else if (cell.endsWith(":") && cell.length() < 50 && c + 1 < line.size()) {
                    String key = cell.substring(0, cell.length() - 1).trim();
                    out.putIfAbsent(key, new KeyValue(key, line.get(++c), NEXT_CELL));
                }
            }
        }
        return List.copyOf(out.values());
    }

    // --- label matching -------------------------------------------------------------------------------------

    private static Pattern withRate(Pattern label) {
        return Pattern.compile("(?:" + label.pattern() + ")" + RATE, CI);
    }

    private static Pattern withCurrency(Pattern label) {
        return Pattern.compile("(?:" + label.pattern() + ")(?:\\s*\\(?[A-Z]{3}\\)?)?", CI);
    }

    /**
     * Finds the label at the start of a cell, then tries the rest of that cell, the cell to its right and the cell
     * below, in that order. The reader decides whether the text there is acceptable.
     *
     * @param last use the final match on the page; totals sit at the bottom, below any "Total" column heading
     */
    private static Optional<FieldValue> labelled(TextLayout page, Pattern label,
                                                 Function<String, Optional<String>> reader, boolean last) {
        Pattern cellPattern = Pattern.compile("^(?:" + label.pattern() + ")(?![A-Za-z])\\s*[:#.\\-]*\\s*(?<rest>.*)$", CI);
        Optional<FieldValue> best = Optional.empty();
        for (int l = 0; l < page.lines().size(); l++) {
            List<String> line = page.lines().get(l);
            for (int c = 0; c < line.size(); c++) {
                Matcher m = cellPattern.matcher(line.get(c));
                if (!m.matches()) {
                    continue;
                }
                Optional<FieldValue> hit = read(page, l, c, m.group("rest").trim(), reader);
                if (hit.isPresent()) {
                    if (!last) {
                        return hit;
                    }
                    best = hit;
                }
            }
        }
        return best;
    }

    private static Optional<FieldValue> read(TextLayout page, int l, int c, String rest,
                                             Function<String, Optional<String>> reader) {
        if (!rest.isEmpty()) {
            return reader.apply(rest).map(v -> FieldValue.extracted(v, SAME_CELL));
        }
        String right = page.cell(l, c + 1);
        if (right != null) {
            Optional<String> v = reader.apply(right);
            if (v.isPresent()) {
                return v.map(x -> FieldValue.extracted(x, NEXT_CELL));
            }
        }
        String below = page.cell(l + 1, c);
        return below == null ? Optional.empty() : reader.apply(below).map(v -> FieldValue.extracted(v, BELOW));
    }

    // --- value readers --------------------------------------------------------------------------------------

    private static Optional<String> identifier(String s) {
        String token = s.split("\\s")[0].replaceAll("[,;:]+$", "");
        return token.matches("#?[A-Za-z0-9][A-Za-z0-9/_.-]{1,39}") && token.matches(".*\\d.*")
                ? Optional.of(token.replaceFirst("^#", "")) : Optional.empty();
    }

    private static Optional<String> name(String s) {
        boolean plausible = s.length() >= 2 && s.length() <= 80 && s.matches(".*[A-Za-z]{2}.*") && !s.endsWith(":")
                && !s.matches("(?i)(invoice|date|due|ship to|bill to|page|number|id|no)\\b.*")
                && Dates.find(s, true).isEmpty();
        return plausible ? Optional.of(s) : Optional.empty();
    }

    private static Optional<FieldValue> date(TextLayout page, Pattern label, boolean monthFirst) {
        boolean[] ambiguous = new boolean[1];
        return labelled(page, label, s -> Dates.find(s, monthFirst).map(d -> {
            ambiguous[0] = d.ambiguous();
            return d.date().toString();
        }), false).map(v -> ambiguous[0] ? FieldValue.extracted(v.value(), WEAK) : v);
    }

    /** Receipts usually print a bare date. It is only used when exactly one date appears in the document. */
    private static Optional<FieldValue> firstDate(TextLayout page, boolean monthFirst) {
        List<Dates.Parsed> found = page.lines().stream().flatMap(List::stream)
                .map(c -> Dates.find(c, monthFirst)).flatMap(Optional::stream).distinct().toList();
        return found.size() != 1 ? Optional.empty() : Optional.of(FieldValue.extracted(
                found.get(0).date().toString(), found.get(0).ambiguous() ? WEAK : INFERRED + 0.05));
    }

    /** The vendor is usually the first real text on page one. A company suffix makes that much more certain. */
    private static Optional<FieldValue> letterhead(TextLayout page) {
        String first = null;
        for (int l = 0; l < Math.min(5, page.lines().size()); l++) {
            for (String cell : page.lines().get(l)) {
                if (TITLE.matcher(cell).matches() || cell.contains(":") || name(cell).isEmpty()
                        || cell.matches(".*\\d{3,}.*") || cell.contains("@") || Amounts.parse(cell).isPresent()
                        || startsWithLabel(cell)) {
                    continue;
                }
                if (COMPANY.matcher(cell).matches()) {
                    return Optional.of(FieldValue.extracted(cell, 0.88));
                }
                first = first == null ? cell : first;
            }
        }
        return Optional.ofNullable(first).map(v -> FieldValue.extracted(v, INFERRED + 0.05));
    }

    private static boolean startsWithLabel(String cell) {
        return NUMBER_LABEL.matcher(cell).lookingAt() || DATE_LABEL.matcher(cell).lookingAt()
                || DUE_LABEL.matcher(cell).lookingAt() || CUSTOMER_LABEL.matcher(cell).lookingAt();
    }

    /** Adds up split taxes (for example CGST and SGST) when there is no single tax line. */
    private static Optional<FieldValue> tax(TextLayout page) {
        Pattern label = withRate(TAX_LABEL);
        Pattern cellPattern = Pattern.compile("^(" + label.pattern() + ")(?![A-Za-z])\\s*:?\\s*(?<rest>.*)$", CI);
        Map<String, BigDecimal> parts = new LinkedHashMap<>();
        double confidence = 1;
        for (int l = 0; l < page.lines().size(); l++) {
            List<String> line = page.lines().get(l);
            for (int c = 0; c < line.size(); c++) {
                Matcher m = cellPattern.matcher(line.get(c));
                if (!m.matches()) {
                    continue;
                }
                // Reading below is not allowed here: a "Tax" column heading would pick up the first row.
                String rest = m.group("rest").trim();
                String candidate = rest.isEmpty() ? page.cell(l, c + 1) : rest;
                Optional<String> v = candidate == null ? Optional.empty() : Amounts.parse(candidate);
                if (v.isPresent()) {
                    parts.put(m.group(1).toLowerCase(java.util.Locale.ROOT), new BigDecimal(v.get()));
                    confidence = Math.min(confidence, rest.isEmpty() ? NEXT_CELL : SAME_CELL);
                }
            }
        }
        if (parts.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal sum = parts.entrySet().stream().filter(e -> e.getKey().startsWith("total tax")).findFirst()
                .map(Map.Entry::getValue).orElse(parts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        return Optional.of(FieldValue.extracted(sum.toPlainString(), parts.size() > 1 ? BELOW : confidence));
    }

    private static Optional<FieldValue> currency(String text) {
        Matcher m = ISO_CURRENCY.matcher(text);
        if (m.find()) {
            return Optional.of(FieldValue.extracted(m.group(1), NEXT_CELL));
        }
        if (text.contains("€")) {
            return Optional.of(FieldValue.extracted("EUR", NEXT_CELL));
        }
        if (text.contains("£")) {
            return Optional.of(FieldValue.extracted("GBP", 0.90));
        }
        if (text.contains("₹") || text.matches("(?s).*\\bRs\\.? ?\\d.*")) {
            return Optional.of(FieldValue.extracted("INR", 0.90));
        }
        // A bare dollar sign is used by many countries, so this is an inference.
        return text.contains("$") ? Optional.of(FieldValue.extracted("USD", 0.76)) : Optional.empty();
    }

    // --- line items -----------------------------------------------------------------------------------------

    private enum Column { DESCRIPTION, QUANTITY, UNIT_PRICE, AMOUNT, OTHER }

    private static Column column(String heading) {
        String h = heading.toLowerCase(java.util.Locale.ROOT);
        if (h.matches("(item )?description|items?|product|service|details|particulars|article")) {
            return Column.DESCRIPTION;
        }
        if (h.matches("qty\\.?|quantity|hours|hrs|units?")) {
            return Column.QUANTITY;
        }
        if (h.matches("(unit )?(price|rate|cost)|price each|each|unit price.*|rate.*")) {
            return Column.UNIT_PRICE;
        }
        return h.matches("(line )?(total|amount)( \\(?[a-z]{3}\\)?)?") ? Column.AMOUNT : Column.OTHER;
    }

    private static List<LineItem> lineItems(TextLayout page) {
        List<LineItem> items = new ArrayList<>();
        List<Column> columns = null;
        for (List<String> line : page.lines()) {
            List<Column> heading = line.stream().map(InvoiceParser::column).toList();
            if (heading.contains(Column.DESCRIPTION) && heading.contains(Column.AMOUNT)) {
                columns = heading; // Also handles the heading being repeated on every page.
                continue;
            }
            if (columns == null || PAGE_NOISE.matcher(line.get(0)).matches()) {
                continue;
            }
            if (END_OF_ITEMS.matcher(line.get(0)).matches() && line.size() < columns.size()) {
                break;
            }
            if (line.size() == columns.size()) {
                row(line, columns).ifPresent(items::add);
            } else if (line.size() == 1 && !items.isEmpty() && Amounts.parse(line.get(0)).isEmpty()) {
                // A lone cell under a row is that row's description wrapping onto another line.
                LineItem prev = items.remove(items.size() - 1);
                items.add(new LineItem(prev.description() + " " + line.get(0), prev.quantity(), prev.unitPrice(),
                        prev.amount(), prev.confidence()));
            }
        }
        return columns == null ? tillRoll(page) : items;
    }

    /** Receipts often have no table heading: just "2 x Flat white ... 9.00" lines above the first total. */
    private static List<LineItem> tillRoll(TextLayout page) {
        Pattern quantity = Pattern.compile("(\\d{1,3}) ?[xX] (.+)");
        List<LineItem> items = new ArrayList<>();
        for (List<String> line : page.lines()) {
            String first = line.get(0);
            if (END_OF_ITEMS.matcher(first).matches()) {
                return items; // Only trust these rows if a total follows them.
            }
            Optional<String> amount = Amounts.parse(line.get(line.size() - 1));
            if (line.size() != 2 || amount.isEmpty() || !amount.get().contains(".") || startsWithLabel(first)
                    || !first.matches(".*[A-Za-z]{2}.*")) {
                continue;
            }
            Matcher m = quantity.matcher(first);
            boolean counted = m.matches();
            items.add(new LineItem(counted ? m.group(2) : first, counted ? m.group(1) : null, null, amount.get(),
                    INFERRED));
        }
        return List.of();
    }

    private static Optional<LineItem> row(List<String> line, List<Column> columns) {
        Map<Column, String> cells = new EnumMap<>(Column.class);
        for (int c = 0; c < line.size(); c++) {
            cells.put(columns.get(c), line.get(c));
        }
        Optional<String> amount = Amounts.parse(cells.get(Column.AMOUNT));
        if (amount.isEmpty()) {
            return Optional.empty();
        }
        String quantity = number(cells.get(Column.QUANTITY));
        String price = number(cells.get(Column.UNIT_PRICE));
        // When all three numbers are present they have to agree, which is strong evidence of a correct read.
        boolean consistent = quantity != null && price != null && new BigDecimal(quantity)
                .multiply(new BigDecimal(price)).subtract(new BigDecimal(amount.get())).abs().doubleValue() < 0.02;
        return Optional.of(new LineItem(cells.get(Column.DESCRIPTION), quantity, price, amount.get(),
                consistent ? 0.98 : BELOW));
    }

    private static String number(String raw) {
        return raw == null ? null : Amounts.parse(raw.replaceAll("(?i)\\s*(hrs?|hours?|pcs|kg|x)$", "")).orElse(null);
    }
}
