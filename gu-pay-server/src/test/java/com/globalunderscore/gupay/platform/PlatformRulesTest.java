package com.globalunderscore.gupay.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.globalunderscore.gupay.platform.crypto.SecretCipher;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.platform.net.OutboundUrlPolicy;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlatformRulesTest {

    @Test
    void xafHasNoDecimalsAndConvertsExactly() {
        assertEquals(0, CurrencyRules.exponent("XAF"));
        assertEquals("15000", CurrencyRules.toDecimalString(15_000, "XAF", 0));
        assertEquals(15_000L, CurrencyRules.fromDecimalString("15000", "XAF"));
        assertThrows(IllegalArgumentException.class, () -> CurrencyRules.fromDecimalString("150.5", "XAF"));
    }

    @Test
    void twoDecimalCurrencyRespectsProviderDecimals() {
        assertEquals("150.25", CurrencyRules.toDecimalString(15_025, "EUR", 2));
        assertEquals("150", CurrencyRules.toDecimalString(15_000, "EUR", 0));
        assertThrows(IllegalArgumentException.class, () -> CurrencyRules.toDecimalString(15_025, "EUR", 0));
        assertEquals(10_000L, CurrencyRules.fromDecimalString("100.00", "EUR"));
        assertFalse(CurrencyRules.isValid("XYZ"));
        assertFalse(CurrencyRules.isValid("xaf"));
    }

    @Test
    void congoNumbersKeepTheirLeadingZero() {
        assertEquals("242066123456", PhoneNumbers.normalise("06 612 34 56", "242"));
        assertEquals("242066123456", PhoneNumbers.normalise("+242 06 612 34 56", "242"));
        assertEquals("242066123456", PhoneNumbers.normalise("00242066123456", "242"));
        assertEquals("242066123456", PhoneNumbers.normalise("242066123456", "242"));
        assertThrows(IllegalArgumentException.class, () -> PhoneNumbers.normalise("+237 6 99 99 99 99", "242"));
        assertThrows(IllegalArgumentException.class, () -> PhoneNumbers.normalise("06-ABC", "242"));
        assertEquals("+242 06•••••56", PhoneNumbers.mask("242066123456", "242"));
    }

    @Test
    void cipherRoundTripsAndRotatesKeys() {
        String k1 = Base64.getEncoder().encodeToString(new byte[32]);
        byte[] raw2 = new byte[32];
        raw2[0] = 7;
        String k2 = Base64.getEncoder().encodeToString(raw2);
        SecretCipher old = new SecretCipher(Map.of(1, k1), 1);
        String stored = old.encrypt("242066123456");
        assertTrue(stored.startsWith("k1:"));
        SecretCipher rotated = new SecretCipher(Map.of(1, k1, 2, k2), 2);
        assertEquals("242066123456", rotated.decrypt(stored));
        assertTrue(rotated.encrypt("x").startsWith("k2:"));
        String tampered = stored.substring(0, stored.length() - 3) + (stored.endsWith("A") ? "BBB" : "AAA");
        assertThrows(IllegalStateException.class, () -> rotated.decrypt(tampered));
    }

    @Test
    void uuidV7IsTimeOrderedAndVersioned() {
        UUID a = Ids.next(Instant.parse("2026-12-23T10:00:00Z"));
        UUID b = Ids.next(Instant.parse("2026-12-23T10:00:01Z"));
        assertEquals(7, a.version());
        assertEquals(2, a.variant());
        assertTrue(a.compareTo(b) < 0);
    }

    @Test
    void webhookUrlsMustBeHttpsUnderApprovedDomains() throws Exception {
        OutboundUrlPolicy policy = new OutboundUrlPolicy(List.of("globalunderscore.com"), false, false);
        assertNull(policy.rejectRegistration("https://fms.globalunderscore.com/api/gu-pay/events"));
        assertNull(policy.rejectRegistration("https://globalunderscore.com/hooks"));
        assertTrue(policy.rejectRegistration("http://fms.globalunderscore.com/x") != null);
        assertTrue(policy.rejectRegistration("https://evilglobalunderscore.com/x") != null);
        assertTrue(policy.rejectRegistration("https://10.0.0.5/x") != null);
        assertTrue(policy.rejectRegistration("https://user:pw@fms.globalunderscore.com/x") != null);
        assertTrue(policy.rejectRegistration("https://localhost/x") != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("127.0.0.1"))) != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("10.1.2.3"))) != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("100.64.1.1"))) != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("169.254.169.254"))) != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("::ffff:10.0.0.1"))) != null);
        assertTrue(policy.rejectResolved(List.of(InetAddress.getByName("fd00::1"))) != null);
        assertNull(policy.rejectResolved(List.of(InetAddress.getByName("41.202.207.1"))));
        OutboundUrlPolicy dev = new OutboundUrlPolicy(List.of("globalunderscore.com"), true, true);
        assertNull(dev.rejectRegistration("http://localhost:8080/api/gu-pay/events"));
        assertEquals("https://fms.globalunderscore.com", OutboundUrlPolicy.originOf("https://FMS.globalunderscore.com/x?y"));
    }

    @Test
    void statusChecksSlowDownAndWebhookRetriesEnd() {
        assertEquals(Duration.ofSeconds(45), Backoff.nextStatusCheck(0, Duration.ZERO));
        assertEquals(Duration.ofMinutes(30), Backoff.nextStatusCheck(40, Duration.ofHours(2)));
        assertEquals(Duration.ofHours(3), Backoff.nextStatusCheck(3, Duration.ofHours(30)));
        assertEquals(Duration.ZERO, Backoff.webhookDelay(1).orElseThrow());
        long second = Backoff.webhookDelay(2).orElseThrow().toMillis();
        assertTrue(second >= 24_000 && second <= 36_000);
        assertTrue(Backoff.webhookDelay(Backoff.maxWebhookAttempts() + 1).isEmpty());
    }
}
