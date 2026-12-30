package com.globalunderscore.gupay.provider.pawapay;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.payment.PaymentEnums.Provider;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.ProviderObservation;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import static com.globalunderscore.gupay.provider.pawapay.PawaPayClient.text;

/**
 * PawaPay Merchant API v2 adapter (deposits, refunds, status checks, predict-provider, wallet balances, settlements).
 * Contracts as documented on docs.pawapay.io/v2 (checked 23/12/2026). Only what GU's live account has enabled is used:
 * methods come from the active configuration, never from a hard-coded list.
 */
@Component
public class PawaPayProvider implements PaymentProvider {

    private final PawaPayClient client;
    private final PawaPayConfiguration configuration;

    public PawaPayProvider(PawaPayClient client, PawaPayConfiguration configuration) {
        this.client = client;
        this.configuration = configuration;
    }

    @Override
    public Provider code() {
        return Provider.PAWAPAY;
    }

    @Override
    public List<MethodOption> collectionMethods(ProviderAccountEntity account, String country, String currency) {
        return configuration.depositMethods(account, country, currency);
    }

    @Override
    public Optional<String> callingCode(ProviderAccountEntity account, String country) {
        return configuration.callingCode(account, country);
    }

    @Override
    public Optional<PhoneLookup> predict(ProviderAccountEntity account, String msisdn) {
        ObjectNode body = client.json().createObjectNode();
        body.put("phoneNumber", msisdn);
        PawaPayClient.Response response = client.post(account, "/v2/predict-provider", body);
        if (!response.ok()) {
            return Optional.empty();
        }
        String provider = text(response.body().path("provider"));
        String phone = text(response.body().path("phoneNumber"));
        String country = text(response.body().path("country"));
        return provider == null || phone == null ? Optional.empty() : Optional.of(new PhoneLookup(phone, provider, country));
    }

    @Override
    public Submission initiateCollection(ProviderAccountEntity account, CollectionRequest request) {
        int decimals = configuration.decimals(account, request.country(), request.currency(), request.providerMethod(), "DEPOSIT");
        ObjectNode body = client.json().createObjectNode();
        body.put("depositId", request.providerRequestId().toString());
        ObjectNode payer = body.putObject("payer");
        payer.put("type", "MMO");
        ObjectNode details = payer.putObject("accountDetails");
        details.put("phoneNumber", request.msisdn());
        details.put("provider", request.providerMethod());
        body.put("amount", CurrencyRules.toDecimalString(request.amountMinor(), request.currency(), decimals));
        body.put("currency", request.currency());
        body.put("customerMessage", request.customerMessage());
        body.put("clientReferenceId", request.clientReference());
        return submission(client.post(account, "/v2/deposits", body));
    }

    @Override
    public ProviderObservation collectionStatus(ProviderAccountEntity account, UUID providerRequestId) {
        return observation(client.get(account, "/v2/deposits/" + providerRequestId));
    }

    @Override
    public Submission initiateRefund(ProviderAccountEntity account, RefundRequest request) {
        ObjectNode body = client.json().createObjectNode();
        body.put("refundId", request.providerRefundId().toString());
        body.put("depositId", request.providerDepositId().toString());
        // amount with decimals as accepted for refunds; XAF has none
        body.put("amount", CurrencyRules.toDecimalString(request.amountMinor(), request.currency(),
                CurrencyRules.exponent(request.currency())));
        body.put("currency", request.currency());
        body.put("clientReferenceId", request.clientReference());
        Submission result = submission(client.post(account, "/v2/refunds", body));
        if (result.kind() == Submission.Kind.REJECTED && PawaPayStatuses.refundNotSupported(result.failureCode())) {
            return new Submission(Submission.Kind.NOT_SUPPORTED, result.rawStatus(), result.failureCode(), result.failureMessage());
        }
        return result;
    }

    @Override
    public ProviderObservation refundStatus(ProviderAccountEntity account, UUID providerRefundId) {
        return observation(client.get(account, "/v2/refunds/" + providerRefundId));
    }

    @Override
    public List<WalletBalance> walletBalances(ProviderAccountEntity account) {
        PawaPayClient.Response response = client.get(account, "/v2/wallet-balances");
        List<WalletBalance> out = new ArrayList<>();
        if (!response.ok()) {
            return out;
        }
        for (JsonNode b : response.body().path("balances")) {
            String currency = text(b.path("currency"));
            String balance = text(b.path("balance"));
            if (balance == null || !CurrencyRules.isValid(currency)) {
                continue;
            }
            out.add(new WalletBalance(text(b.path("country")), currency, text(b.path("provider")),
                    CurrencyRules.fromDecimalString(balance, currency)));
        }
        return out;
    }

    @Override
    public List<SettlementRecord> settlements(ProviderAccountEntity account, LocalDate from, LocalDate to) {
        PawaPayClient.Response response = client.get(account, "/v2/settlements?startDate=" + from + "&endDate=" + to);
        List<SettlementRecord> out = new ArrayList<>();
        if (!response.ok()) {
            return out;
        }
        for (JsonNode s : response.body().path("settlements")) {
            for (JsonNode d : s.path("destinations")) {
                String accountCurrency = text(d.path("accountCurrency"));
                List<SettlementWallet> wallets = new ArrayList<>();
                for (JsonNode w : d.path("wallets")) {
                    String currency = text(w.path("currency"));
                    String amount = text(w.path("amount"));
                    wallets.add(new SettlementWallet(text(w.path("country")), currency, text(w.path("provider")),
                            text(w.path("status")), amount == null || currency == null ? null
                            : CurrencyRules.fromDecimalString(amount, currency)));
                }
                String masked = String.join(" ", nonNull(text(d.path("bankAccount").path("bankName")),
                        text(d.path("bankAccount").path("accountNumber"))));
                out.add(new SettlementRecord(text(s.path("settlementId")), text(s.path("status")),
                        LocalDate.parse(text(s.path("date")).substring(0, 10)), accountCurrency, masked,
                        minorOrNull(text(d.path("settledAmount")), accountCurrency),
                        minorOrNull(text(d.path("bankFeeAmount")), accountCurrency), wallets));
            }
        }
        return out;
    }

    // --------------------------------------------------------------------------------------------- mapping

    private static Submission submission(PawaPayClient.Response response) {
        JsonNode body = response.body();
        String status = text(body.path("status"));
        String code = text(body.path("failureReason").path("failureCode"));
        String message = text(body.path("failureReason").path("failureMessage"));
        if (response.status() == 200 && status != null) {
            return switch (status) {
                case "ACCEPTED" -> new Submission(Submission.Kind.ACCEPTED, status, null, null);
                case "DUPLICATE_IGNORED" -> new Submission(Submission.Kind.DUPLICATE, status, null, null);
                case "REJECTED" -> new Submission(Submission.Kind.REJECTED, status, code, message);
                default -> Submission.unknown("unexpected initiation status " + status);
            };
        }
        if (response.status() >= 400 && response.status() < 500) {
            // 400 invalid request, 401/403 credentials or operation not allowed: nothing was created at PawaPay
            return new Submission(Submission.Kind.REJECTED, "HTTP_" + response.status(),
                    code == null ? "HTTP_" + response.status() : code, message);
        }
        return Submission.unknown("HTTP " + response.status());
    }

    private static ProviderObservation observation(PawaPayClient.Response response) {
        JsonNode body = response.body();
        if (!response.ok()) {
            throw new ProviderUnavailableException("PawaPay status check answered HTTP " + response.status(), null);
        }
        if ("NOT_FOUND".equals(text(body.path("status")))) {
            return ProviderObservation.notFound();
        }
        return fromTransaction(body.path("data"));
    }

    /** Also used for callbacks (same object as the status check's {@code data}). */
    static ProviderObservation fromTransaction(JsonNode data) {
        String status = text(data.path("status"));
        String currency = text(data.path("currency"));
        String amount = text(data.path("amount"));
        Long minor = null;
        if (amount != null && CurrencyRules.isValid(currency)) {
            try {
                minor = CurrencyRules.fromDecimalString(amount, currency);
            } catch (IllegalArgumentException e) {
                minor = null;
            }
        }
        return new ProviderObservation(PawaPayStatuses.transaction(status), status, minor, currency,
                text(data.path("providerTransactionId")), text(data.path("failureReason").path("failureCode")),
                text(data.path("failureReason").path("failureMessage")));
    }

    private static Long minorOrNull(String decimal, String currency) {
        if (decimal == null || !CurrencyRules.isValid(currency)) {
            return null;
        }
        return CurrencyRules.fromDecimalString(decimal, currency);
    }

    private static List<String> nonNull(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            if (v != null) {
                out.add(v);
            }
        }
        return out;
    }
}
