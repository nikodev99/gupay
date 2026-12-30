package com.globalunderscore.gupay.provider.pawapay;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.globalunderscore.gupay.config.GuPayProperties;
import com.globalunderscore.gupay.merchant.ProviderAccountEntity;
import com.globalunderscore.gupay.platform.money.CurrencyRules;
import com.globalunderscore.gupay.provider.PaymentProvider;
import com.globalunderscore.gupay.provider.PaymentProvider.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import static com.globalunderscore.gupay.provider.pawapay.PawaPayClient.text;

/**
 * Cache of PawaPay's active configuration ({@code GET /v2/active-conf}): which providers, currencies and operations are
 * enabled for GU's account, limits, decimals, availability and PIN prompt instructions. GU Pay never assumes an
 * operator is enabled: it reads it here.
 */
@Component
public class PawaPayConfiguration {

    private record Cached(JsonNode body, Instant fetchedAt) {
    }

    private final PawaPayClient client;
    private final GuPayProperties props;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public PawaPayConfiguration(PawaPayClient client, GuPayProperties props, Clock clock) {
        this.client = client;
        this.props = props;
        this.clock = clock;
    }

    public JsonNode raw(ProviderAccountEntity account) {
        Instant now = clock.instant();
        Cached cached = cache.get(account.getId());
        if (cached == null || cached.fetchedAt().plus(props.pawapay().configurationTtl()).isBefore(now)) {
            PawaPayClient.Response response = client.get(account, "/v2/active-conf");
            if (!response.ok()) {
                if (cached != null) {
                    return cached.body();
                }
                return client.json().createObjectNode();
            }
            cached = new Cached(response.body(), now);
            cache.put(account.getId(), cached);
        }
        return cached.body();
    }

    public void invalidate(UUID accountId) {
        cache.remove(accountId);
    }

    public Optional<String> callingCode(ProviderAccountEntity account, String country) {
        return country(account, country).map(c -> text(c.path("prefix")));
    }

    /** Deposit methods for a country and currency, with limits converted to minor units. */
    public List<PaymentProvider.MethodOption> depositMethods(ProviderAccountEntity account, String country, String currency) {
        return methods(account, country, currency, "DEPOSIT");
    }

    /** Decimals PawaPay accepts for an operation (TWO_PLACES → 2, NONE → 0). Unknown → currency exponent. */
    public int decimals(ProviderAccountEntity account, String country, String currency, String providerMethod, String operation) {
        return methods(account, country, currency, operation).stream()
                .filter(m -> m.providerMethod().equals(providerMethod)).findFirst()
                .map(PaymentProvider.MethodOption::decimals).orElse(CurrencyRules.exponent(currency));
    }

    private List<MethodOption> methods(ProviderAccountEntity account, String country, String currency, String operation) {
        List<MethodOption> out = new ArrayList<>();
        Optional<JsonNode> c = country(account, country);
        if (c.isEmpty()) {
            return out;
        }
        for (JsonNode provider : c.get().path("providers")) {
            for (JsonNode cur : provider.path("currencies")) {
                if (!currency.equals(text(cur.path("currency")))) {
                    continue;
                }
                JsonNode op = cur.path("operationTypes").path(operation);
                if (op.isMissingNode() || !op.isObject()) {
                    continue;
                }
                int decimals = "TWO_PLACES".equals(text(op.path("decimalsInAmount"))) ? 2 : 0;
                out.add(new MethodOption(
                        text(provider.path("provider")),
                        Optional.ofNullable(text(provider.path("nameDisplayedToCustomer"))).orElse(text(provider.path("displayName"))),
                        text(provider.path("logo")),
                        availability(text(op.path("status"))),
                        limit(op, "minAmount", "minTransactionLimit", currency),
                        limit(op, "maxAmount", "maxTransactionLimit", currency),
                        decimals,
                        instructions(op.path("pinPromptInstructions"), "fr"),
                        instructions(op.path("pinPromptInstructions"), "en")));
            }
        }
        return out;
    }

    private Optional<JsonNode> country(ProviderAccountEntity account, String country) {
        for (JsonNode c : raw(account).path("countries")) {
            if (country.equals(text(c.path("country")))) {
                return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    private static Availability availability(String status) {
        if ("OPERATIONAL".equals(status)) {
            return Availability.OPERATIONAL;
        }
        return "DELAYED".equals(status) ? Availability.DELAYED : Availability.CLOSED;
    }

    /** The schema says minAmount/maxAmount; PawaPay's own example shows minTransactionLimit: both are read. */
    private static Long limit(JsonNode op, String name, String alternative, String currency) {
        String value = Optional.ofNullable(text(op.path(name))).orElse(text(op.path(alternative)));
        if (value == null) {
            return null;
        }
        try {
            return CurrencyRules.fromDecimalString(value, currency);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<String> instructions(JsonNode prompt, String language) {
        List<String> lines = new ArrayList<>();
        for (JsonNode channel : prompt.path("channels")) {
            for (JsonNode line : channel.path("instructions").path(language)) {
                String text = text(line.path("text"));
                if (text != null) {
                    lines.add(text);
                }
            }
            if (!lines.isEmpty()) {
                break;                                      // first channel with instructions (USSD or APP)
            }
        }
        return lines;
    }
}
