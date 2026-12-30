package com.globalunderscore.gupay.provider;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** A callback received from a provider, stored encrypted and never modified. */
@Entity
@Immutable
@Table(name = "provider_event")
public class ProviderEventEntity {

    public enum Kind { DEPOSIT, REFUND, PAYOUT, STATEMENT, UNKNOWN }

    public enum SignatureStatus { VALID, INVALID, NOT_SIGNED, NOT_REQUIRED }

    @Id
    private UUID id;
    @Column(nullable = false)
    private String provider;
    @Column(nullable = false)
    private String kind;
    @Column(name = "provider_request_id")
    private UUID providerRequestId;
    @Column(name = "signature_status", nullable = false)
    private String signatureStatus;
    @Column(name = "signature_detail")
    private String signatureDetail;
    @Column(name = "body_cipher", nullable = false)
    private String bodyCipher;
    @Column(name = "body_sha256", nullable = false)
    private String bodySha256;
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
    @Column(name = "remote_address")
    private String remoteAddress;

    protected ProviderEventEntity() {
    }

    public ProviderEventEntity(UUID id, String provider, Kind kind, UUID providerRequestId, SignatureStatus signatureStatus,
                               String signatureDetail, String bodyCipher, String bodySha256, Instant receivedAt,
                               String remoteAddress) {
        this.id = id;
        this.provider = provider;
        this.kind = kind.name();
        this.providerRequestId = providerRequestId;
        this.signatureStatus = signatureStatus.name();
        this.signatureDetail = signatureDetail == null || signatureDetail.length() <= 200 ? signatureDetail
                : signatureDetail.substring(0, 200);
        this.bodyCipher = bodyCipher;
        this.bodySha256 = bodySha256;
        this.receivedAt = receivedAt;
        this.remoteAddress = remoteAddress;
    }

    public UUID getId() { return id; }
    public String getProvider() { return provider; }
    public String getKind() { return kind; }
    public UUID getProviderRequestId() { return providerRequestId; }
    public String getSignatureStatus() { return signatureStatus; }
    public String getSignatureDetail() { return signatureDetail; }
    public String getBodyCipher() { return bodyCipher; }
    public String getBodySha256() { return bodySha256; }
    public Instant getReceivedAt() { return receivedAt; }
    public String getRemoteAddress() { return remoteAddress; }
}
