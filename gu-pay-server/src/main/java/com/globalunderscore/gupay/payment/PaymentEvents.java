package com.globalunderscore.gupay.payment;

import java.util.Map;

import com.globalunderscore.gupay.merchant.MerchantEntity;
import com.globalunderscore.gupay.merchant.MerchantRepository;
import com.globalunderscore.gupay.refund.RefundEntity;
import com.globalunderscore.gupay.tenant.TenantRepository;
import com.globalunderscore.gupay.webhook.EventPublisher;
import com.globalunderscore.gupay.webhook.Events;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Builds the application-facing payment and refund data (webhooks and GET responses use the same shape). */
@Component
public class PaymentEvents {

    private static final TypeReference<Map<String, String>> METADATA = new TypeReference<>() {
    };

    private final EventPublisher publisher;
    private final TenantRepository tenants;
    private final MerchantRepository merchants;
    private final JsonMapper json;

    public PaymentEvents(EventPublisher publisher, TenantRepository tenants, MerchantRepository merchants, JsonMapper json) {
        this.publisher = publisher;
        this.tenants = tenants;
        this.merchants = merchants;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void payment(PaymentIntentEntity intent, PaymentAttemptEntity attempt, String type) {
        String tenantCode = tenants.findById(intent.getTenantId()).orElseThrow().getCode();
        publisher.publish(intent.getTenantId(), tenantCode, type, "PAYMENT", intent.getId(), paymentData(intent, attempt));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void refund(RefundEntity refund, PaymentIntentEntity intent, String type) {
        String tenantCode = tenants.findById(intent.getTenantId()).orElseThrow().getCode();
        publisher.publish(intent.getTenantId(), tenantCode, type, "REFUND", refund.getId(), refundData(refund, intent));
    }

    public Events.PaymentData paymentData(PaymentIntentEntity intent, PaymentAttemptEntity attempt) {
        String merchant = merchants.findById(intent.getMerchantId()).map(MerchantEntity::getCode).orElse(null);
        return new Events.PaymentData(intent.getId(), merchant, intent.getPurpose().name(), intent.getExternalReference(),
                intent.getStatus().name(), intent.getAmountMinor(), intent.getCurrency(), intent.getCustomerReference(),
                attempt == null ? null : attempt.getProvider().name(), attempt == null ? null : attempt.getProviderMethod(),
                attempt == null ? null : attempt.getProviderTransactionId(), intent.getSucceededAt(),
                attempt == null || attempt.getStatus() != AttemptStatus.FAILED ? null : attempt.getFailureCode(),
                metadata(intent));
    }

    public Events.RefundData refundData(RefundEntity refund, PaymentIntentEntity intent) {
        return new Events.RefundData(refund.getId(), intent.getId(), intent.getExternalReference(), refund.getStatus().name(),
                intent.getStatus().name(), refund.getAmountMinor(), refund.getCurrency(), refund.getReason(), refund.getFailureCode(),
                refund.getFinalisedAt());
    }

    public Map<String, String> metadata(PaymentIntentEntity intent) {
        return json.readValue(intent.getMetadata(), METADATA);
    }
}
