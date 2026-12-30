package com.globalunderscore.gupay.platform;

/**
 * Mobile-money phone numbers in the provider format: digits only, country calling code first, no "+".
 * The national part is kept as typed: in Congo-Brazzaville the leading 0 is part of the 9-digit number
 * (+242 06 xxx xx xx), so it must not be stripped. Final validation is the provider's (PawaPay predict-provider).
 */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /**
     * @param input        what the payer typed ("06 612 34 56", "+242 066123456", "00242...")
     * @param callingCode  country calling code of the payment country, e.g. "242"
     * @return MSISDN digits, e.g. "242066123456"
     * @throws IllegalArgumentException when the input cannot be a phone number
     */
    public static String normalise(String input, String callingCode) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("empty phone number");
        }
        String trimmed = input.strip();
        if (!trimmed.matches("[+0-9 ().-]+")) {
            throw new IllegalArgumentException("unexpected characters in phone number");
        }
        String msisdn = getMsisdn(callingCode, trimmed);
        int national = msisdn.length() - callingCode.length();
        if (national < 6 || msisdn.length() > 15) {
            throw new IllegalArgumentException("invalid phone number length");
        }
        return msisdn;
    }

    private static String getMsisdn(String callingCode, String trimmed) {
        boolean international = trimmed.startsWith("+");
        String digits = trimmed.replaceAll("[^0-9]", "");
        if (digits.startsWith("00" + callingCode)) {
            digits = digits.substring(2);
            international = true;
        }
        String msisdn;
        if (international) {
            if (!digits.startsWith(callingCode)) {
                throw new IllegalArgumentException("the number belongs to another country");
            }
            msisdn = digits;
        } else if (digits.startsWith(callingCode) && digits.length() >= callingCode.length() + 8) {
            msisdn = digits;
        } else {
            msisdn = callingCode + digits;
        }
        return msisdn;
    }

    /** "+242 06•••••56": enough for the payer and support to recognise it, not enough to reuse it. */
    public static String mask(String msisdn, String callingCode) {
        if (msisdn == null) {
            return null;
        }
        String national = msisdn.startsWith(callingCode) ? msisdn.substring(callingCode.length()) : msisdn;
        if (national.length() <= 4) {
            return "+" + callingCode + " " + "•".repeat(national.length());
        }
        return "+" + callingCode + " " + national.substring(0, 2) + "•".repeat(national.length() - 4)
                + national.substring(national.length() - 2);
    }
}
