package com.cloudarc.core.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AmountsAndDatesTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "$1,234.56 | 1234.56", "1.234,56 € | 1234.56", "Rs. 1,18,000.00 | 118000.00", "USD 99 | 99",
        "£0.50 | 0.50", "1,234 | 1234", "1.234 | 1234", "12,50 | 12.50", "1 234,56 | 1234.56",
        "-$45.10 | -45.10", "$-45.10 | -45.10", "(45.10) | -45.10", "1,234,567.89 | 1234567.89", "7.5 | 7.5"})
    void readsAmounts(String raw, String expected) {
        assertEquals(expected, Amounts.parse(raw).orElse(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "12 March", "INV-1234", "10%", "4 x 5.00", "1.2.3.4.5a", "Net 30"})
    void refusesTextThatIsNotAnAmount(String raw) {
        assertTrue(Amounts.parse(raw).isEmpty());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2026-03-04 | true | 2026-03-04 | false", "03/04/2026 | true | 2026-03-04 | true",
        "03/04/2026 | false | 2026-04-03 | true", "25/12/2026 | true | 2026-12-25 | false",
        "07.05.2026 | true | 2026-05-07 | false", "1 March 2026 | true | 2026-03-01 | false",
        "18-Jun-2026 | true | 2026-06-18 | false", "Nov 14, 2026 | false | 2026-11-14 | false",
        "September 3rd, 2026 | true | 2026-09-03 | false", "4/4/26 | true | 2026-04-04 | false"})
    void readsDates(String raw, boolean monthFirst, String iso, boolean ambiguous) {
        Dates.Parsed p = Dates.find(raw, monthFirst).orElseThrow();
        assertEquals(iso, p.date().toString());
        assertEquals(ambiguous, p.ambiguous());
    }

    @Test
    void refusesImpossibleDates() {
        assertTrue(Dates.find("31/02/2026", false).isEmpty());
        assertTrue(Dates.find("12 Foo 2026", false).isEmpty());
    }
}
