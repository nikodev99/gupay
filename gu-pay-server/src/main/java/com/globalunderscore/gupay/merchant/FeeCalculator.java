package com.globalunderscore.gupay.merchant;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Expected provider fee from a fee rule: percent (basis points) of the amount, rounded half-up, plus a fixed part. */
public final class FeeCalculator {

    private FeeCalculator() {
    }

    public static long expectedFee(long amountMinor, int percentBps, long fixedMinor) {
        long percentPart = BigDecimal.valueOf(amountMinor).multiply(BigDecimal.valueOf(percentBps))
                .divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
        return Math.addExact(percentPart, fixedMinor);
    }
}
