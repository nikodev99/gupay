package com.globalunderscore.gupay.platform.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * ISO 4217 exponents and exact conversions between minor units and decimal strings.
 * No floating point anywhere: amounts are {@code long} minor units, conversions go through {@link BigDecimal}.
 */
public final class CurrencyRules {

    private CurrencyRules() {
    }

    /** Number of decimals of the currency (XAF 0, EUR 2). */
    public static int exponent(String currencyCode) {
        Currency currency = currency(currencyCode);
        int digits = currency.getDefaultFractionDigits();
        if (digits < 0) {
            throw new IllegalArgumentException("currency without minor unit: " + currencyCode);
        }
        return digits;
    }

    public static boolean isValid(String currencyCode) {
        if (currencyCode == null || !currencyCode.matches("[A-Z]{3}")) {
            return false;
        }
        try {
            return Currency.getInstance(currencyCode).getDefaultFractionDigits() >= 0;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Minor units to the decimal string a provider expects.
     *
     * @param providerDecimals decimals the provider accepts for this method (PawaPay: NONE = 0, TWO_PLACES = 2)
     * @throws IllegalArgumentException if the amount cannot be expressed with that many decimals
     */
    public static String toDecimalString(long minor, String currencyCode, int providerDecimals) {
        int exponent = exponent(currencyCode);
        BigDecimal value = BigDecimal.valueOf(minor, exponent);
        if (value.stripTrailingZeros().scale() > providerDecimals) {
            throw new IllegalArgumentException("amount " + value.toPlainString() + " " + currencyCode
                    + " needs more than " + providerDecimals + " decimal(s)");
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return (stripped.scale() < 0 ? stripped.setScale(0, RoundingMode.HALF_UP) : stripped).toPlainString();
    }

    /** Exact parse of a provider decimal string into minor units; fails rather than rounding. */
    public static long fromDecimalString(String decimal, String currencyCode) {
        if (decimal == null || !decimal.matches("-?[0-9]+(\\.[0-9]+)?")) {
            throw new IllegalArgumentException("not a decimal amount: " + decimal);
        }
        BigDecimal moved = new BigDecimal(decimal).movePointRight(exponent(currencyCode));
        try {
            return moved.stripTrailingZeros().longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("amount " + decimal + " has more decimals than " + currencyCode + " allows");
        }
    }

    private static Currency currency(String currencyCode) {
        if (currencyCode == null || !currencyCode.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("not an ISO 4217 code: " + currencyCode);
        }
        return Currency.getInstance(currencyCode);
    }
}
