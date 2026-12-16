package tech.kayys.numou.survey.domain.distribution;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.Guard;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;
import java.util.Objects;

/**
 * A tenant-owned invitation to start respondent sessions for one immutable survey publication.
 * The raw credential is never part of this aggregate; only its non-secret reference is retained.
 */
public final class DistributionLink {
    private final DistributionLinkId id;
    private final TenantId tenantId;
    private final SurveyId surveyId;
    private final int publishedVersion;
    private final String schemaFingerprint;
    private final String credentialReference;
    private final Instant createdAt;
    private final Instant expiresAt;
    private final int maxSessions;
    private DistributionLinkStatus status;
    private int sessionsStarted;
    private Instant revokedAt;

    private DistributionLink(DistributionLinkId id, TenantId tenantId, SurveyId surveyId,
                             int publishedVersion, String schemaFingerprint, String credentialReference,
                             Instant createdAt, Instant expiresAt, int maxSessions) {
        this.id = Guard.notNull(id, "distribution link id");
        this.tenantId = Guard.notNull(tenantId, "tenant id");
        this.surveyId = Guard.notNull(surveyId, "survey id");
        if (publishedVersion < 1) throw new IllegalArgumentException("publishedVersion must be positive");
        this.publishedVersion = publishedVersion;
        this.schemaFingerprint = Guard.notBlank(schemaFingerprint, "schema fingerprint");
        this.credentialReference = Guard.notBlank(credentialReference, "credential reference");
        this.createdAt = Guard.notNull(createdAt, "createdAt");
        this.expiresAt = Guard.notNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(createdAt)) throw new IllegalArgumentException("expiresAt must be after createdAt");
        if (maxSessions < 0) throw new IllegalArgumentException("maxSessions cannot be negative");
        this.maxSessions = maxSessions;
        this.status = DistributionLinkStatus.ACTIVE;
    }

    public static DistributionLink create(DistributionLinkId id, TenantId tenantId, SurveyId surveyId,
                                          int publishedVersion, String schemaFingerprint,
                                          String credentialReference, Instant createdAt,
                                          Instant expiresAt, int maxSessions) {
        return new DistributionLink(id, tenantId, surveyId, publishedVersion, schemaFingerprint,
                credentialReference, createdAt, expiresAt, maxSessions);
    }

    private DistributionLink(DistributionLink source) {
        this(source.id, source.tenantId, source.surveyId, source.publishedVersion,
                source.schemaFingerprint, source.credentialReference, source.createdAt,
                source.expiresAt, source.maxSessions);
        this.status = source.status;
        this.sessionsStarted = source.sessionsStarted;
        this.revokedAt = source.revokedAt;
    }

    public DistributionLink copy() { return new DistributionLink(this); }

    /** Records a successfully authorized session start. Call only after credential validation. */
    public void recordSessionStarted(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status != DistributionLinkStatus.ACTIVE)
            throw new DomainException(ErrorCode.INVALID_STATE, "Distribution link is revoked");
        if (!now.isBefore(expiresAt))
            throw new DomainException(ErrorCode.INVALID_STATE, "Distribution link has expired");
        if (maxSessions > 0 && sessionsStarted >= maxSessions)
            throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Distribution link session limit reached");
        sessionsStarted++;
    }

    public void revoke(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == DistributionLinkStatus.REVOKED) return;
        status = DistributionLinkStatus.REVOKED;
        revokedAt = now;
    }

    public boolean isUsableAt(Instant now) {
        return status == DistributionLinkStatus.ACTIVE && now.isBefore(expiresAt)
                && (maxSessions == 0 || sessionsStarted < maxSessions);
    }

    public DistributionLinkId id() { return id; }
    public TenantId tenantId() { return tenantId; }
    public SurveyId surveyId() { return surveyId; }
    public int publishedVersion() { return publishedVersion; }
    public String schemaFingerprint() { return schemaFingerprint; }
    public String credentialReference() { return credentialReference; }
    public Instant createdAt() { return createdAt; }
    public Instant expiresAt() { return expiresAt; }
    /** Zero means unlimited. */
    public int maxSessions() { return maxSessions; }
    public int sessionsStarted() { return sessionsStarted; }
    public DistributionLinkStatus status() { return status; }
    public java.util.Optional<Instant> revokedAt() { return java.util.Optional.ofNullable(revokedAt); }
}
