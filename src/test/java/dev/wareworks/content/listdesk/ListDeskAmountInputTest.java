package dev.wareworks.content.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The List Desk's typed amount (issue #59, spec §5.4, Review Focus 5). */
class ListDeskAmountInputTest {
    @Test
    void onlyDigitsAreTaken() {
        assertFalse(ListDeskAmountInput.accepts("", 'a', false));
        assertFalse(ListDeskAmountInput.accepts("12", 'E', false));
        assertFalse(ListDeskAmountInput.accepts("12", '-', false));
        assertTrue(ListDeskAmountInput.accepts("", '0', false));
    }

    @Test
    void atMostSevenDigits() {
        assertEquals(7, ListDeskMenuLayout.AMOUNT_DIGITS);
        assertTrue(ListDeskAmountInput.accepts("999999", '9', false));
        assertFalse(ListDeskAmountInput.accepts("9999999", '9', false));
        assertTrue(ListDeskAmountInput.accepts("9999999", '9', true), "a selected text is replaced");
    }

    @Test
    void aSelectedTextIsReplacedByTheFirstDigit() {
        assertTrue(ListDeskAmountInput.accepts("67", '6', true));
        // After the 6 replaced "67", the 4 is appended: "64".
        assertTrue(ListDeskAmountInput.accepts("6", '4', false));
        assertFalse(ListDeskAmountInput.accepts("67", 'x', true));
    }

    @Test
    void aPartlySelectedTextCountsWhatRemains() {
        // Seven digits with two selected: the typed digit replaces those two, six remain.
        assertTrue(ListDeskAmountInput.accepts("1234567", '8', 2));
        assertFalse(ListDeskAmountInput.accepts("1234567", '8', 0));
        assertTrue(ListDeskAmountInput.accepts("123456", '7', 0));
        assertFalse(ListDeskAmountInput.accepts("1234567", 'x', 2));
        assertTrue(ListDeskAmountInput.accepts("1234567", '8', 99), "a selection longer than the text is the text");
    }

    @Test
    void submitRestoresClampsAndParses() {
        assertEquals(67, ListDeskAmountInput.submit("", 67));
        assertEquals(67, ListDeskAmountInput.submit("abc", 67));
        assertEquals(67, ListDeskAmountInput.submit("1a", 67));
        assertEquals(1, ListDeskAmountInput.submit("0", 5));
        assertEquals(64, ListDeskAmountInput.submit("0064", 5));
        assertEquals(1_000_000, ListDeskAmountInput.submit("9999999", 5));
        assertEquals(1_000_000, ListDeskAmountInput.submit("99999999999999999999", 5), "past a long is clamped too");
    }
}
