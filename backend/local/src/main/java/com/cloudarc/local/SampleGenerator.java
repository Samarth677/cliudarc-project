package com.cloudarc.local;

import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.util.Json;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Creates the synthetic PDFs in {@code samples/} and {@code expected.json}, the answers a person would give.
 * Every company, address and number is invented. The same input always gives the same documents.
 */
final class SampleGenerator {
    private static final PDFont REGULAR = PDType1Font.HELVETICA;
    private static final PDFont BOLD = PDType1Font.HELVETICA_BOLD;
    private static final PDFont MONO = PDType1Font.COURIER;
    private static final Color INK = new Color(0x1f2937);
    private static final Color MUTED = new Color(0x6b7280);

    private final Path out;
    private final List<Map<String, Object>> manifest = new ArrayList<>();

    SampleGenerator(Path out) {
        this.out = out;
    }

    private record Item(String description, String quantity, String price) {
        BigDecimal amount() {
            return new BigDecimal(quantity).multiply(new BigDecimal(price)).setScale(2, RoundingMode.HALF_UP);
        }
    }

    void run() throws IOException {
        Files.createDirectories(out);
        officeSupplies();
        designStudio();
        germanTools();
        indianLogistics();
        multiPage();
        missingFields();
        discounted();
        cafeReceipt();
        hardwareReceipt();
        parkingReceipt();
        accountSummary();
        policyMemo();
        scannedInvoice();
        Files.writeString(out.resolve("expected.json"),
                Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(manifest) + "\n",
                StandardCharsets.UTF_8);
        System.out.println("Wrote " + manifest.size() + " sample PDFs to " + out);
    }

    // --- invoices -------------------------------------------------------------------------------------------

    /** Classic layout: letterhead left, label and value pairs right, customer beside them. */
    private void officeSupplies() throws IOException {
        List<Item> items = List.of(new Item("Ergonomic desk chair", "4", "219.00"),
                new Item("Monitor arm, dual", "4", "84.50"), new Item("A4 paper, 80 gsm, box of 5 reams", "12", "27.95"),
                new Item("Whiteboard markers, assorted, pack of 12", "6", "14.25"));
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "8.25");
        Function<BigDecimal, String> usd = v -> "$" + us(v);
        try (Canvas c = new Canvas(PDRectangle.LETTER)) {
            c.box(0, 0, 612, 6, new Color(0x1d4ed8));
            c.text(48, 60, BOLD, 17, "Halden Office Supply LLC");
            c.muted(48, 78, "2200 Commerce Park Drive, Columbus, OH 43215");
            c.muted(48, 92, "accounts@haldenoffice.example");
            c.right(564, 60, BOLD, 22, "INVOICE");
            c.pair(380, 480, 110, "Invoice number:", "HOS-20418");
            c.pair(380, 480, 126, "Invoice date:", "03/14/2026");
            c.pair(380, 480, 142, "Due date:", "04/13/2026");
            c.text(48, 126, BOLD, 10, "Bill to");
            c.text(48, 142, REGULAR, 10, "Marlowe Dental Group");
            c.text(48, 156, REGULAR, 10, "118 Riverside Avenue");
            float y = c.table(200, items, usd, "Description", "Qty", "Unit price", "Amount");
            y = c.totals(y + 24, new String[][] {{"Subtotal", usd.apply(sub)}, {"Sales tax (8.25%)", usd.apply(tax)},
                    {"Total", usd.apply(sub.add(tax))}});
            c.muted(48, y + 50, "Payment by ACH or check. Late balances accrue 1.5% per month.");
            c.save("invoice-office-supplies.pdf");
        }
        invoice("invoice-office-supplies.pdf", "Halden Office Supply LLC", "Marlowe Dental Group", "HOS-20418",
                "2026-03-14", "2026-04-13", sub, tax, sub.add(tax), "USD", items);
    }

    /** Labels in one row with their values in the row below. */
    private void designStudio() throws IOException {
        List<Item> items = List.of(new Item("Brand identity workshop", "2", "950.00"),
                new Item("Packaging concepts, three routes", "1", "2400.00"),
                new Item("Artwork revisions", "7.5", "85.00"));
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "20");
        Function<BigDecimal, String> gbp = v -> "£" + us(v);
        try (Canvas c = new Canvas(PDRectangle.A4)) {
            c.text(56, 74, BOLD, 26, "Lumen & Pike Studio Ltd");
            c.muted(56, 94, "Unit 4, Tannery Yard, Bristol BS1 6QH");
            c.line(56, 116, 539);
            float[] x = {56, 190, 310, 430};
            String[] labels = {"Billed to", "Invoice no.", "Issued", "Payment due"};
            String[] values = {"Orchard Tea Company", "LP-0093", "1 March 2026", "31 March 2026"};
            for (int i = 0; i < 4; i++) {
                c.muted(x[i], 138, labels[i]);
                c.text(x[i], 154, BOLD, 10, values[i]);
            }
            float y = c.table(196, items, gbp, "Service", "Hours", "Rate", "Total");
            c.totals(y + 24, new String[][] {{"Net total", gbp.apply(sub)}, {"VAT 20%", gbp.apply(tax)},
                    {"Total amount", gbp.apply(sub.add(tax))}});
            c.muted(56, 780, "VAT registration GB 000 0000 00. Registered in England and Wales.");
            c.save("invoice-design-studio.pdf");
        }
        invoice("invoice-design-studio.pdf", "Lumen & Pike Studio Ltd", "Orchard Tea Company", "LP-0093",
                "2026-03-01", "2026-03-31", sub, tax, sub.add(tax), "GBP", items);
    }

    /** Decimal commas and dotted dates. */
    private void germanTools() throws IOException {
        List<Item> items = List.of(new Item("Drehmomentschlüssel 40-200 Nm", "3", "129.90"),
                new Item("Hartmetallbohrer-Satz, 25-teilig", "5", "248.00"),
                new Item("Werkstattwagen, 7 Schubladen", "1", "1189.00"));
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "19");
        DecimalFormatSymbols s = new DecimalFormatSymbols(Locale.GERMANY);
        Function<BigDecimal, String> eur = v -> new DecimalFormat("#,##0.00", s).format(v) + " €";
        try (Canvas c = new Canvas(PDRectangle.A4)) {
            c.right(539, 60, BOLD, 15, "Brückner Werkzeuge GmbH");
            c.rightMuted(539, 76, "Industriestraße 18, 70565 Stuttgart");
            c.text(56, 130, BOLD, 10, "Invoice to:");
            c.text(56, 146, REGULAR, 10, "Alder Precision B.V.");
            c.text(56, 160, REGULAR, 10, "Havenweg 7, 3011 Rotterdam");
            c.text(56, 210, BOLD, 18, "Invoice");
            c.text(56, 232, REGULAR, 10, "Invoice No: 2026/0417");
            c.text(230, 232, REGULAR, 10, "Date: 07.05.2026");
            c.text(380, 232, REGULAR, 10, "Due by: 06.06.2026");
            float y = c.table(264, items, eur, "Article", "Quantity", "Price", "Amount");
            c.totals(y + 24, new String[][] {{"Net amount", eur.apply(sub)}, {"VAT (19%)", eur.apply(tax)},
                    {"Invoice total", eur.apply(sub.add(tax))}});
            c.save("invoice-german-tools.pdf");
        }
        invoice("invoice-german-tools.pdf", "Brückner Werkzeuge GmbH", "Alder Precision B.V.", "2026/0417",
                "2026-05-07", "2026-06-06", sub, tax, sub.add(tax), "EUR", items);
    }

    /** Lakh grouping and a tax split into two halves. */
    private void indianLogistics() throws IOException {
        List<Item> items = List.of(new Item("Container haulage, Mundra to Indore", "3", "38500.00"),
                new Item("Warehousing, per pallet week", "42", "310.00"),
                new Item("Documentation handling", "3", "1250.00"));
        BigDecimal sub = sum(items);
        BigDecimal half = percent(sub, "9");
        BigDecimal tax = half.multiply(BigDecimal.valueOf(2));
        Function<BigDecimal, String> inr = v -> "Rs. " + lakh(v);
        try (Canvas c = new Canvas(PDRectangle.A4)) {
            c.box(0, 0, 595, 92, new Color(0x7c2d12));
            c.color(48, 48, BOLD, 17, "Saffron Route Logistics Pvt Ltd", Color.WHITE);
            c.color(48, 66, REGULAR, 9, "Plot 12, Transport Nagar, Indore 452010", new Color(0xfed7aa));
            c.text(48, 124, BOLD, 13, "TAX INVOICE");
            c.pair(48, 150, 150, "Tax Invoice No:", "SRL/26-27/1182");
            c.pair(48, 150, 166, "Date of issue:", "18-Jun-2026");
            c.pair(48, 150, 182, "Due date:", "03-Jul-2026");
            c.pair(320, 400, 150, "Customer:", "Kestrel Ceramics Exports");
            float y = c.table(220, items, inr, "Particulars", "Qty", "Rate", "Amount");
            c.totals(y + 24, new String[][] {{"Taxable value", inr.apply(sub)}, {"CGST @ 9%", inr.apply(half)},
                    {"SGST @ 9%", inr.apply(half)}, {"Grand total", inr.apply(sub.add(tax))}});
            c.save("invoice-logistics-gst.pdf");
        }
        invoice("invoice-logistics-gst.pdf", "Saffron Route Logistics Pvt Ltd", "Kestrel Ceramics Exports",
                "SRL/26-27/1182", "2026-06-18", "2026-07-03", sub, tax, sub.add(tax), "INR", items);
    }

    /** A table that runs over several pages, with its heading repeated on each. */
    private void multiPage() throws IOException {
        String[] parts = {"Hex bolt M8 x 40, zinc", "Bearing 6204-2RS", "Conveyor belt splice kit", "Cable gland PG21",
                "Proximity sensor, 12 mm", "Hydraulic hose, 1/2 in", "Safety relay module", "Linear rail, 600 mm"};
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < 72; i++) {
            items.add(new Item(parts[i % parts.length] + ", lot " + (101 + i), String.valueOf(2 + i * 7 % 19),
                    new BigDecimal(3 + i * 13 % 90).add(new BigDecimal(i * 37 % 100).movePointLeft(2))
                            .setScale(2).toPlainString()));
        }
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "6.5");
        Function<BigDecimal, String> usd = v -> "$" + us(v);
        try (Canvas c = new Canvas(PDRectangle.LETTER)) {
            c.text(48, 60, BOLD, 16, "Ironbark Industrial Parts Inc.");
            c.muted(48, 78, "940 Foundry Road, Tulsa, OK 74103");
            c.pair(380, 480, 60, "Invoice #:", "IB-771204");
            c.pair(380, 480, 76, "Issue date:", "2026-08-21");
            c.pair(380, 480, 92, "Payment due:", "2026-09-20");
            c.text(48, 110, BOLD, 10, "Sold to:");
            c.text(110, 110, REGULAR, 10, "Pinecrest Packaging Co.");
            float y = c.table(140, items, usd, "Item description", "Qty", "Unit price", "Line total");
            c.totals(y + 24, new String[][] {{"Subtotal", usd.apply(sub)}, {"Tax (6.5%)", usd.apply(tax)},
                    {"Total due", usd.apply(sub.add(tax))}});
            c.save("invoice-multipage-parts.pdf");
        }
        invoice("invoice-multipage-parts.pdf", "Ironbark Industrial Parts Inc.", "Pinecrest Packaging Co.",
                "IB-771204", "2026-08-21", "2026-09-20", sub, tax, sub.add(tax), "USD", items);
    }

    /** Has no invoice number, due date, customer or tax. The right answer for each of those is "not found". */
    private void missingFields() throws IOException {
        List<Item> items = List.of(new Item("Garden clearance, half day", "1", "180.00"),
                new Item("Green waste disposal", "2", "35.00"));
        BigDecimal sub = sum(items);
        try (Canvas c = new Canvas(PDRectangle.A4)) {
            c.text(56, 80, MONO, 16, "Tomasz Wren Gardening");
            c.text(56, 100, MONO, 10, "Invoice");
            c.text(56, 130, MONO, 10, "Date: 9 April 2026");
            float y = c.table(170, items, v -> "GBP " + us(v), "Description", "Qty", "Price", "Amount");
            c.totals(y + 24, new String[][] {{"Total", "GBP " + us(sub)}});
            c.text(56, y + 90, MONO, 10, "Cash or bank transfer, thank you.");
            c.save("invoice-missing-fields.pdf");
        }
        invoice("invoice-missing-fields.pdf", "Tomasz Wren Gardening", null, null, "2026-04-09", null, null, null,
                sub, "GBP", items);
    }

    /** A discount means subtotal plus tax does not equal the total. The date could be read two ways. */
    private void discounted() throws IOException {
        List<Item> items = List.of(new Item("Annual platform subscription", "1", "4800.00"),
                new Item("Onboarding package", "1", "750.00"));
        BigDecimal sub = sum(items);
        BigDecimal discount = new BigDecimal("480.00");
        BigDecimal tax = percent(sub.subtract(discount), "7");
        BigDecimal total = sub.subtract(discount).add(tax);
        Function<BigDecimal, String> usd = v -> "USD " + us(v);
        try (Canvas c = new Canvas(PDRectangle.LETTER)) {
            c.text(48, 60, BOLD, 15, "Quillwork Software, Inc.");
            c.right(564, 60, REGULAR, 15, "Invoice");
            c.pair(48, 150, 100, "Invoice number", "QW-5531");
            c.pair(48, 150, 116, "Date of issue", "05/06/2026");
            c.pair(48, 150, 132, "Date due", "06/05/2026");
            c.pair(320, 400, 100, "Bill to", "Harrow Street Books");
            float y = c.table(176, items, usd, "Description", "Qty", "Unit price", "Amount");
            c.totals(y + 24, new String[][] {{"Subtotal", usd.apply(sub)},
                    {"Loyalty discount", "-" + usd.apply(discount)}, {"Sales tax (7%)", usd.apply(tax)},
                    {"Total", usd.apply(total)}, {"Amount due", usd.apply(total)}});
            c.save("invoice-discounted-saas.pdf");
        }
        invoice("invoice-discounted-saas.pdf", "Quillwork Software, Inc.", "Harrow Street Books", "QW-5531",
                "2026-05-06", "2026-06-05", sub, tax, total, "USD", items);
    }

    // --- receipts -------------------------------------------------------------------------------------------

    /** Till roll with no table heading. */
    private void cafeReceipt() throws IOException {
        List<Item> items = List.of(new Item("Flat white", "2", "4.50"), new Item("Almond croissant", "1", "4.25"),
                new Item("Sparkling water", "1", "2.75"));
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "10.25");
        try (Canvas c = new Canvas(new PDRectangle(230, 380))) {
            c.center(115, 34, BOLD, 13, "Copper Kettle Cafe");
            c.center(115, 50, MONO, 8, "417 N Wells St, Chicago");
            c.center(115, 72, MONO, 8, "Receipt #: 88214");
            c.center(115, 84, MONO, 8, "2026-10-02 08:47");
            float y = 112;
            for (Item i : items) {
                c.text(20, y, MONO, 9, i.quantity() + " x " + i.description());
                c.right(210, y, MONO, 9, us(i.amount()));
                y += 14;
            }
            y += 8;
            for (String[] t : new String[][] {{"Subtotal", us(sub)}, {"Tax", us(tax)}, {"TOTAL", "$" + us(sub.add(tax))}}) {
                c.text(20, y, MONO, 9, t[0]);
                c.right(210, y, MONO, 9, t[1]);
                y += 14;
            }
            c.center(115, y + 24, MONO, 8, "Thank you, see you soon");
            c.save("receipt-cafe.pdf");
        }
        receipt("receipt-cafe.pdf", "Copper Kettle Cafe", "88214", "2026-10-02", sub, tax, sub.add(tax), "USD", items);
    }

    private void hardwareReceipt() throws IOException {
        List<Item> items = List.of(new Item("Cordless drill 18V", "1", "89.99"), new Item("Wood screws 4x40", "3", "6.49"),
                new Item("Sandpaper 120 grit", "2", "4.99"), new Item("Safety glasses", "1", "12.00"));
        BigDecimal sub = sum(items);
        BigDecimal tax = percent(sub, "13");
        try (Canvas c = new Canvas(new PDRectangle(300, 420))) {
            c.center(150, 36, BOLD, 14, "Birchwood Hardware Ltd");
            c.center(150, 52, REGULAR, 8, "55 Queen Street, Kingston, ON");
            c.text(20, 80, REGULAR, 8, "Transaction no: 0045-7719");
            c.right(280, 80, REGULAR, 8, "Date: Nov 14, 2026");
            float y = 108;
            c.text(20, y, BOLD, 8, "Item");
            c.right(160, y, BOLD, 8, "Qty");
            c.right(220, y, BOLD, 8, "Price");
            c.right(280, y, BOLD, 8, "Total");
            for (Item i : items) {
                y += 15;
                c.text(20, y, REGULAR, 8, i.description());
                c.right(160, y, REGULAR, 8, i.quantity());
                c.right(220, y, REGULAR, 8, i.price());
                c.right(280, y, REGULAR, 8, us(i.amount()));
            }
            y += 12;
            for (String[] t : new String[][] {{"Sub-total", us(sub)}, {"HST 13%", us(tax)}, {"Total CAD", us(sub.add(tax))}}) {
                y += 15;
                c.text(150, y, BOLD, 8, t[0]);
                c.right(280, y, REGULAR, 8, t[1]);
            }
            c.save("receipt-hardware.pdf");
        }
        receipt("receipt-hardware.pdf", "Birchwood Hardware Ltd", "0045-7719", "2026-11-14", sub, tax, sub.add(tax),
                "CAD", items);
    }

    /** The least a receipt can say: no items, no tax, no number. */
    private void parkingReceipt() throws IOException {
        try (Canvas c = new Canvas(new PDRectangle(220, 240))) {
            c.center(110, 40, BOLD, 13, "Quayside Parking");
            c.center(110, 60, REGULAR, 9, "Level 3, Bay 41");
            c.center(110, 90, REGULAR, 10, "22 Sep 2026  14:05 to 17:20");
            c.text(40, 130, BOLD, 12, "Total");
            c.right(180, 130, BOLD, 12, "€9.75");
            c.center(110, 170, REGULAR, 8, "Paid by card");
            c.save("receipt-parking.pdf");
        }
        receipt("receipt-parking.pdf", "Quayside Parking", null, "2026-09-22", null, null, new BigDecimal("9.75"),
                "EUR", List.of());
    }

    // --- other documents ------------------------------------------------------------------------------------

    private void accountSummary() throws IOException {
        String[][] rows = {{"Account holder", "Marlowe Dental Group"}, {"Statement period", "1 Jul 2026 to 30 Sep 2026"},
                {"Opening balance", "$48,210.55"}, {"Total deposits", "$126,940.00"},
                {"Total withdrawals", "$119,385.20"}, {"Service charges", "$45.00"}, {"Closing balance", "$55,720.35"}};
        try (Canvas c = new Canvas(PDRectangle.LETTER)) {
            c.text(56, 72, BOLD, 18, "Fernhill Community Bank");
            c.muted(56, 92, "Quarterly account summary");
            float y = 140;
            for (String[] r : rows) {
                c.pair(56, 220, y, r[0] + ":", r[1]);
                y += 22;
            }
            c.muted(56, y + 30, "Synthetic document created for software testing.");
            c.save("financial-account-summary.pdf");
        }
        entry("financial-account-summary.pdf", DocumentType.FINANCIAL).put("keyValueCount", rows.length);
    }

    private void policyMemo() throws IOException {
        String[] paragraphs = {
            "This memo sets out how teams claim travel costs from 1 January. It replaces the 2024 guidance.",
            "Book trains and flights through the travel desk at least ten days ahead. Later bookings need a manager's "
                    + "approval, because short-notice fares cost about twice as much.",
            "Keep a receipt for every purchase over 25 dollars. Photos are fine as long as the date, supplier and "
                    + "total are readable.",
            "Submit claims within 30 days of returning. Finance pays approved claims with the next payroll run."};
        try (Canvas c = new Canvas(PDRectangle.LETTER)) {
            c.text(72, 90, BOLD, 18, "Travel expense policy");
            float y = 124;
            for (int page = 0; page < 2; page++) {
                for (String p : paragraphs) {
                    y = c.paragraph(72, y, 468, p) + 12;
                }
                if (page == 0) {
                    c.newPage();
                    c.text(72, 90, BOLD, 14, "Summary for new starters");
                    y = 118;
                }
            }
            c.save("general-travel-policy.pdf");
        }
        entry("general-travel-policy.pdf", DocumentType.GENERAL);
    }

    /** The first sample as a picture, with no text layer. Local mode is expected to refuse it. */
    private void scannedInvoice() throws IOException {
        BufferedImage scan;
        try (PDDocument source = PDDocument.load(out.resolve("invoice-office-supplies.pdf").toFile())) {
            scan = new PDFRenderer(source).renderImageWithDPI(0, 110, org.apache.pdfbox.rendering.ImageType.GRAY);
        }
        try (PDDocument d = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            d.addPage(page);
            try (PDPageContentStream s = new PDPageContentStream(d, page)) {
                s.drawImage(LosslessFactory.createFromImage(d, scan), 0, 0, 612, 792);
            }
            d.setDocumentId(1L);
            d.save(out.resolve("scanned-invoice-no-text.pdf").toFile());
        }
        entry("scanned-invoice-no-text.pdf", DocumentType.INVOICE).put("expectedError", "NO_TEXT_LAYER");
    }

    // --- manifest -------------------------------------------------------------------------------------------

    private Map<String, Object> entry(String file, DocumentType type) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("file", file);
        e.put("type", type.name());
        manifest.add(e);
        return e;
    }

    private void invoice(String file, String vendor, String customer, String number, String date, String due,
                         BigDecimal sub, BigDecimal tax, BigDecimal total, String currency, List<Item> items) {
        expect(entry(file, DocumentType.INVOICE), vendor, customer, number, date, due, sub, tax, total, currency, items);
    }

    private void receipt(String file, String vendor, String number, String date, BigDecimal sub, BigDecimal tax,
                         BigDecimal total, String currency, List<Item> items) {
        expect(entry(file, DocumentType.RECEIPT), vendor, null, number, date, null, sub, tax, total, currency, items);
    }

    private static void expect(Map<String, Object> e, String vendor, String customer, String number, String date,
                               String due, BigDecimal sub, BigDecimal tax, BigDecimal total, String currency,
                               List<Item> items) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("vendorName", vendor);
        f.put("customerName", customer);
        f.put("invoiceNumber", number);
        f.put("invoiceDate", date);
        f.put("dueDate", due);
        f.put("subtotal", sub == null ? null : sub.toPlainString());
        f.put("tax", tax == null ? null : tax.toPlainString());
        f.put("totalAmount", total.toPlainString());
        f.put("currency", currency);
        e.put("fields", f);
        e.put("lineItems", items.stream().map(i -> List.of(i.description(), i.amount().toPlainString())).toList());
    }

    private static BigDecimal sum(List<Item> items) {
        return items.stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal percent(BigDecimal v, String rate) {
        return v.multiply(new BigDecimal(rate)).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
    }

    private static String us(BigDecimal v) {
        return new DecimalFormat("#,##0.00", new DecimalFormatSymbols(Locale.US)).format(v);
    }

    private static String lakh(BigDecimal v) {
        String[] p = v.setScale(2).toPlainString().split("\\.");
        String head = p[0].length() > 3 ? p[0].substring(0, p[0].length() - 3) : "";
        String tail = p[0].substring(head.length());
        return (head.isEmpty() ? "" : head.replaceAll("(?<=\\d)(?=(\\d\\d)+$)", ",") + ",") + tail + "." + p[1];
    }

    /** Small drawing helper with the origin at the top left. */
    private static final class PageWriter {
        final PDPageContentStream stream;
        final float height;

        PageWriter(PDPageContentStream stream, float height) {
            this.stream = stream;
            this.height = height;
        }
    }

    private final class Canvas implements AutoCloseable {
        private final PDDocument doc = new PDDocument();
        private final PDRectangle size;
        private PageWriter page;

        Canvas(PDRectangle size) throws IOException {
            this.size = size;
            newPage();
        }

        void newPage() throws IOException {
            if (page != null) {
                page.stream.close();
            }
            PDPage p = new PDPage(size);
            doc.addPage(p);
            page = new PageWriter(new PDPageContentStream(doc, p), size.getHeight());
        }

        void color(float x, float y, PDFont font, float pt, String s, Color color) throws IOException {
            page.stream.beginText();
            page.stream.setNonStrokingColor(color);
            page.stream.setFont(font, pt);
            page.stream.newLineAtOffset(x, page.height - y);
            page.stream.showText(s);
            page.stream.endText();
        }

        void text(float x, float y, PDFont font, float pt, String s) throws IOException {
            color(x, y, font, pt, s, INK);
        }

        void muted(float x, float y, String s) throws IOException {
            color(x, y, REGULAR, 9, s, MUTED);
        }

        void right(float x, float y, PDFont font, float pt, String s) throws IOException {
            text(x - width(font, pt, s), y, font, pt, s);
        }

        void rightMuted(float x, float y, String s) throws IOException {
            muted(x - width(REGULAR, 9, s), y, s);
        }

        void center(float x, float y, PDFont font, float pt, String s) throws IOException {
            text(x - width(font, pt, s) / 2, y, font, pt, s);
        }

        void pair(float x, float valueX, float y, String label, String value) throws IOException {
            color(x, y, REGULAR, 10, label, MUTED);
            text(valueX, y, REGULAR, 10, value);
        }

        void line(float x1, float y, float x2) throws IOException {
            box(x1, y, x2 - x1, 0.6f, new Color(0xd1d5db));
        }

        void box(float x, float y, float w, float h, Color color) throws IOException {
            page.stream.setNonStrokingColor(color);
            page.stream.addRect(x, page.height - y - h, w, h);
            page.stream.fill();
        }

        float paragraph(float x, float y, float width, String s) throws IOException {
            StringBuilder line = new StringBuilder();
            for (String word : s.split(" ")) {
                if (width(REGULAR, 11, line + word) > width) {
                    text(x, y, REGULAR, 11, line.toString().trim());
                    line.setLength(0);
                    y += 16;
                }
                line.append(word).append(' ');
            }
            text(x, y, REGULAR, 11, line.toString().trim());
            return y + 16;
        }

        /** Draws rows, continuing on new pages as needed, and returns the y position after the last one. */
        float table(float y, List<Item> items, Function<BigDecimal, String> money, String... head) throws IOException {
            float left = 48;
            float right = size.getWidth() - 48;
            float[] ends = {right - 190, right - 95, right};
            heading(y, left, ends, head);
            for (Item i : items) {
                y += 20;
                if (y > size.getHeight() - 70) {
                    muted(left, size.getHeight() - 36, "Page " + doc.getNumberOfPages());
                    newPage();
                    y = 60;
                    heading(y, left, ends, head);
                    y += 20;
                }
                text(left, y, REGULAR, 9.5f, i.description());
                right(ends[0], y, REGULAR, 9.5f, i.quantity());
                right(ends[1], y, REGULAR, 9.5f, money.apply(new BigDecimal(i.price())));
                right(ends[2], y, REGULAR, 9.5f, money.apply(i.amount()));
            }
            line(left, y + 9, right);
            return y;
        }

        private void heading(float y, float left, float[] ends, String[] head) throws IOException {
            text(left, y, BOLD, 9.5f, head[0]);
            for (int i = 0; i < 3; i++) {
                right(ends[i], y, BOLD, 9.5f, head[i + 1]);
            }
            line(left, y + 6, ends[2]);
        }

        float totals(float y, String[][] rows) throws IOException {
            float right = size.getWidth() - 48;
            for (int i = 0; i < rows.length; i++) {
                PDFont font = i == rows.length - 1 ? BOLD : REGULAR;
                text(right - 210, y, font, 10, rows[i][0]);
                right(right, y, font, 10, rows[i][1]);
                y += 18;
            }
            return y;
        }

        private float width(PDFont font, float pt, String s) throws IOException {
            return font.getStringWidth(s) / 1000 * pt;
        }

        void save(String file) throws IOException {
            page.stream.close();
            page = null;
            doc.setDocumentId(1L); // A fixed ID keeps regenerated files byte-for-byte identical.
            doc.save(out.resolve(file).toFile());
        }

        @Override
        public void close() throws IOException {
            doc.close();
        }
    }
}
