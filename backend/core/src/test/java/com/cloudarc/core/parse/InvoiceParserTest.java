package com.cloudarc.core.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cloudarc.core.model.FieldName;
import com.cloudarc.core.model.FieldValue;
import com.cloudarc.core.model.LineItem;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceParserTest {
    private static String value(InvoiceParser.Result r, FieldName f) {
        FieldValue v = r.fields().get(f);
        return v == null ? null : v.value();
    }

    @Test
    void readsLabelsBesideAndBelowTheirValues() {
        InvoiceParser.Result r = InvoiceParser.parse("""
                Acme Widgets LLC
                Bill to\tInvoice no.\tDue date
                Jane's Cafe\tA-77\t2026-02-01
                Issue date:\t2026-01-02
                Subtotal\t$10.00
                Tax (5%)\t$0.50
                Total\t$10.50
                """);
        assertEquals("Acme Widgets LLC", value(r, FieldName.VENDOR_NAME));
        assertEquals("Jane's Cafe", value(r, FieldName.CUSTOMER_NAME));
        assertEquals("A-77", value(r, FieldName.INVOICE_NUMBER));
        assertEquals("2026-01-02", value(r, FieldName.INVOICE_DATE));
        assertEquals("2026-02-01", value(r, FieldName.DUE_DATE));
        assertEquals("10.50", value(r, FieldName.TOTAL_AMOUNT));
        assertTrue(r.fields().get(FieldName.INVOICE_NUMBER).confidence()
                < r.fields().get(FieldName.INVOICE_DATE).confidence(), "a value below its label is weaker evidence");
    }

    @Test
    void leavesFieldsEmptyWhenTheDocumentDoesNotContainThem() {
        InvoiceParser.Result r = InvoiceParser.parse("Some Shop\nThanks for visiting\nTotal\t12.00\n");
        assertEquals("12.00", value(r, FieldName.TOTAL_AMOUNT));
        for (FieldName f : List.of(FieldName.INVOICE_NUMBER, FieldName.INVOICE_DATE, FieldName.DUE_DATE,
                FieldName.TAX, FieldName.SUBTOTAL, FieldName.CURRENCY, FieldName.CUSTOMER_NAME)) {
            assertNull(value(r, f), f + " must not be invented");
        }
    }

    @Test
    void doesNotMistakeATaxNumberOrColumnHeadingForTax() {
        InvoiceParser.Result r = InvoiceParser.parse("""
                Acme Ltd
                VAT number: 123456789
                Description\tTax\tTotal
                Thing\t2.00\t12.00
                Total\t12.00
                """);
        assertNull(value(r, FieldName.TAX));
        assertEquals("12.00", value(r, FieldName.TOTAL_AMOUNT));
    }

    @Test
    void addsSplitTaxesAndUsesSubtotalOnlyForSubtotal() {
        InvoiceParser.Result r = InvoiceParser.parse(
                "Taxable value\tRs. 1,000.00\nCGST @ 9%\tRs. 90.00\nSGST @ 9%\tRs. 90.00\nGrand total\tRs. 1,180.00");
        assertEquals("180.00", value(r, FieldName.TAX));
        assertEquals("1000.00", value(r, FieldName.SUBTOTAL));
        assertEquals("1180.00", value(r, FieldName.TOTAL_AMOUNT));
        assertEquals("INR", value(r, FieldName.CURRENCY));
    }

    @Test
    void prefersTheTotalOverAPartPaidBalance() {
        InvoiceParser.Result r = InvoiceParser.parse("Total\t$500.00\nPaid\t$200.00\nBalance due\t$300.00");
        assertEquals("500.00", value(r, FieldName.TOTAL_AMOUNT));
    }

    @Test
    void readsLineItemsWithWrappedDescriptionsAndRepeatedHeadings() {
        InvoiceParser.Result r = InvoiceParser.parse("""
                Description\tQty\tUnit price\tAmount
                Consulting, phase one\t2\t100.00\t200.00
                including travel
                Page 1 of 2
                Description\tQty\tUnit price\tAmount
                Support\t1\t50.00\t50.00
                Subtotal\t250.00
                Not an item\t1\t1.00\t1.00
                """);
        assertEquals(List.of("Consulting, phase one including travel", "Support"),
                r.lineItems().stream().map(LineItem::description).toList());
        assertEquals("200.00", r.lineItems().get(0).amount());
    }

    @Test
    void readsTillRollsWithoutAHeading() {
        InvoiceParser.Result r = InvoiceParser.parse("Cafe Uno\n2 x Espresso\t5.00\nMuffin\t3.00\nTotal\t8.00");
        assertEquals(2, r.lineItems().size());
        assertEquals("Espresso", r.lineItems().get(0).description());
        assertEquals("2", r.lineItems().get(0).quantity());
        assertNull(r.lineItems().get(1).quantity());
    }

    @Test
    void findsKeyValuePairsOnStatements() {
        var pairs = InvoiceParser.keyValues("Opening balance:\t$10.00\nPeriod: Jan 2026\nPlain sentence here.");
        assertEquals(2, pairs.size());
        assertEquals("$10.00", pairs.get(0).value());
        assertEquals("Period", pairs.get(1).key());
    }

    @Test
    void copesWithEmptyAndHostileInput() {
        assertTrue(InvoiceParser.parse("").fields().isEmpty());
        assertTimeoutSafe("a".repeat(50_000));
        assertTimeoutSafe("1,".repeat(20_000));
        assertTimeoutSafe(("Total " + " ".repeat(500) + "\n").repeat(500));
        assertFalse(InvoiceParser.parse("Total\t\nInvoice no:\t\n").fields().containsKey(FieldName.TOTAL_AMOUNT));
    }

    private static void assertTimeoutSafe(String input) {
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5),
                () -> InvoiceParser.parse(input));
    }
}
