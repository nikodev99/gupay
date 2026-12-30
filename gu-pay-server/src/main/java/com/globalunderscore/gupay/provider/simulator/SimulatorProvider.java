package com.globalunderscore.gupay.provider.simulator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.payment.PaymentEnums;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderObservation;
import com.globalunderscore.gupay.provider.ProviderObservation.State;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Development provider that behaves like an asynchronous mobile-money API: ACCEPTED at once, final after
 * {@code gupay.simulator.complete-after}. Numbers ending in 99 are refused by the payer, 98 lack funds, 97 stay in
 * reconciliation. Only loaded when {@code gupay.simulator.enabled=true}, which {@code StartupGuard} forbids outside dev.
 * Memory only: a restart forgets the transactions (their status then becomes NOT_FOUND).
 */
@Component
@ConditionalOnProperty(name = "gupay.simulator.enabled", havingValue = "true")
public class SimulatorProvider implements PaymentProvider {

    private record Tx(Instant at, long amountMinor, String currency, String msisdn, boolean refund) {
    }

    private final Map<UUID, Tx> transactions = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration completeAfter;

    public SimulatorProvider(Clock clock, GuPayProperties props) {
        this.clock = clock;
        this.completeAfter = props.simulator().completeAfter();
    }

    @Override
    public PaymentEnums.Provider code() {
        return PaymentEnums.Provider.SIMULATOR;
    }

    @Override
    public List<MethodOption> collectionMethods(ProviderAccountEntity account, String country, String currency) {
        if (!"COG".equals(country) || !"XAF".equals(currency)) {
            return List.of();
        }
        List<String> fr = List.of("Composez *105# si la demande n'apparaît pas", "Saisissez votre code secret pour valider");
        List<String> en = List.of("Dial *105# if the prompt does not appear", "Enter your PIN to approve");
        return List.of(
                new MethodOption("MTN_MOMO_COG", "MTN Mobile Money", null, Availability.OPERATIONAL, 100L, 2_000_000L, 0, fr, en),
                new MethodOption("AIRTEL_COG", "Airtel Money", null, Availability.OPERATIONAL, 100L, 2_000_000L, 0, fr, en));
    }

    @Override
    public Optional<String> callingCode(ProviderAccountEntity account, String country) {
        return "COG".equals(country) ? Optional.of("242") : Optional.empty();
    }

    @Override
    public Optional<PhoneLookup> predict(ProviderAccountEntity account, String msisdn) {
        if (msisdn.startsWith("24206")) {
            return Optional.of(new PhoneLookup(msisdn, "MTN_MOMO_COG", "COG"));
        }
        if (msisdn.startsWith("24205") || msisdn.startsWith("24204")) {
            return Optional.of(new PhoneLookup(msisdn, "AIRTEL_COG", "COG"));
        }
        return Optional.empty();
    }

    @Override
    public Submission initiateCollection(ProviderAccountEntity account, CollectionRequest request) {
        Tx previous = transactions.putIfAbsent(request.providerRequestId(),
                new Tx(clock.instant(), request.amountMinor(), request.currency(), request.msisdn(), false));
        return previous == null ? new Submission(Submission.Kind.ACCEPTED, "ACCEPTED", null, null)
                : new Submission(Submission.Kind.DUPLICATE, "DUPLICATE_IGNORED", null, null);
    }

    @Override
    public ProviderObservation collectionStatus(ProviderAccountEntity account, UUID providerRequestId) {
        return status(providerRequestId);
    }

    @Override
    public Submission initiateRefund(ProviderAccountEntity account, RefundRequest request) {
        transactions.putIfAbsent(request.providerRefundId(),
                new Tx(clock.instant(), request.amountMinor(), request.currency(), "", true));
        return new Submission(Submission.Kind.ACCEPTED, "ACCEPTED", null, null);
    }

    @Override
    public ProviderObservation refundStatus(ProviderAccountEntity account, UUID providerRefundId) {
        return status(providerRefundId);
    }

    @Override
    public List<WalletBalance> walletBalances(ProviderAccountEntity account) {
        return List.of();
    }

    @Override
    public List<SettlementRecord> settlements(ProviderAccountEntity account, LocalDate from, LocalDate to) {
        return List.of();
    }

    private ProviderObservation status(UUID id) {
        Tx tx = transactions.get(id);
        if (tx == null) {
            return ProviderObservation.notFound();
        }
        if (Duration.between(tx.at(), clock.instant()).compareTo(completeAfter) < 0) {
            return new ProviderObservation(ProviderObservation.State.PROCESSING, "PROCESSING", tx.amountMinor(), tx.currency(), null, null, null);
        }
        String reference = "SIM-" + id.toString().substring(0, 8).toUpperCase();
        if (tx.msisdn().endsWith("99")) {
            return new ProviderObservation(State.FAILED, "FAILED", tx.amountMinor(), tx.currency(), reference,
                    "PAYMENT_NOT_APPROVED", "The customer did not approve the payment");
        }
        if (tx.msisdn().endsWith("98")) {
            return new ProviderObservation(State.FAILED, "FAILED", tx.amountMinor(), tx.currency(), reference,
                    "INSUFFICIENT_BALANCE", "The customer does not have enough funds");
        }
        if (tx.msisdn().endsWith("97")) {
            return new ProviderObservation(State.IN_RECONCILIATION, "IN_RECONCILIATION", tx.amountMinor(), tx.currency(), null,
                    null, null);
        }
        return new ProviderObservation(State.COMPLETED, "COMPLETED", tx.amountMinor(), tx.currency(), reference, null, null);
    }
}
