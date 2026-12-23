package vn.partner.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Format, Luhn and the printed table of test cards; runs without Docker. */
class CardsTest {
    @Test
    void luhn() {
        assertTrue(Cards.luhn("9704000000000018"));
        assertTrue(Cards.luhn("4111111111111111"));
        assertFalse(Cards.luhn("9704000000000019"));
        assertFalse(Cards.luhn("4111111111111112"));
    }

    @Test
    void eachTestCard() {
        assertEquals(Cards.Outcome.OK, Cards.check(Cards.Method.ATM, "9704 0000 0000 0018", "NGUYEN VAN A", "03/24", null));
        assertEquals(Cards.Outcome.NO_BALANCE, Cards.check(Cards.Method.ATM, "9704000000000026", "A", "03/24", null));
        assertEquals(Cards.Outcome.LOCKED, Cards.check(Cards.Method.ATM, "9704-0000-0000-0034", "A", "03/24", null));
        assertEquals(Cards.Outcome.OK, Cards.check(Cards.Method.INTL, "4111111111111111", "A", "12/30", "123"));
    }

    @Test
    void anythingElseIsInvalid() {
        // Passes Luhn but is not in the table.
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.ATM, "9704000000000042", "A", "03/24", null));
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.ATM, "9704000000000019", "A", "03/24", null)); // bad Luhn
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.ATM, "4111111111111111", "A", "03/24", null)); // Visa on the ATM form
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.INTL, "9704000000000018", "A", "12/30", "123"));
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.ATM, "9704000000000018", " ", "03/24", null)); // no holder
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.ATM, "9704000000000018", "A", "13/24", null)); // month 13
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.INTL, "4111111111111111", "A", "12/30", "12")); // short CVV
        assertEquals(Cards.Outcome.INVALID, Cards.check(Cards.Method.INTL, null, null, null, null));
    }
}
