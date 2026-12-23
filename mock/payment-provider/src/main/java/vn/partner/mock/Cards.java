package vn.partner.mock;

import java.util.Map;

/** Test cards of the checkout page: format and Luhn first, then the printed table decides. No other card exists here. */
final class Cards {
    /** ATM: domestic card with issue date. INTL: Visa/Master/JCB with expiry and CVV. */
    enum Method { ATM, INTL }
    /** OK goes on to the OTP; the two declines fail the charge; INVALID is only an error on the form, nothing is recorded. */
    enum Outcome { OK, NO_BALANCE, LOCKED, INVALID }

    static final String OTP = "123456";
    static final int OTP_TRIES = 3;

    /** Printed on the page in this order. */
    static final Map<String, Outcome> ATM = Map.of("9704000000000018", Outcome.OK, "9704000000000026", Outcome.NO_BALANCE, "9704000000000034", Outcome.LOCKED);
    static final Map<String, Outcome> INTL = Map.of("4111111111111111", Outcome.OK);

    private Cards() {}

    static Outcome check(Method method, String number, String holder, String date, String cvv) {
        String digits = number == null ? "" : number.replaceAll("[\\s-]", "");
        boolean wellFormed = digits.matches("\\d{16}") && luhn(digits) && holder != null && !holder.isBlank()
                && date != null && date.trim().matches("(0[1-9]|1[0-2])/\\d{2}")
                && (method == Method.ATM || cvv != null && cvv.trim().matches("\\d{3}"));
        if (!wellFormed) return Outcome.INVALID;
        return (method == Method.ATM ? ATM : INTL).getOrDefault(digits, Outcome.INVALID);
    }

    static boolean luhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int d = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) d = d * 2 > 9 ? d * 2 - 9 : d * 2;
            sum += d;
        }
        return sum % 10 == 0;
    }
}
