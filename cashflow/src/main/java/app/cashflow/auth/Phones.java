package app.cashflow.auth;

import app.cashflow.common.ApiException;

/** Indian mobile numbers, stored as +91 and ten digits. */
public final class Phones {

    private Phones() {}

    public static String normalise(String input) {
        String digits = input == null ? "" : input.replaceAll("[\\s-]", "");
        if (digits.startsWith("+91")) {
            digits = digits.substring(3);
        } else if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (!digits.matches("[6-9]\\d{9}")) {
            throw ApiException.badRequest("Enter a 10-digit Indian mobile number");
        }
        return "+91" + digits;
    }
}
