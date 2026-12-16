package tech.kayys.numou.survey.domain.distribution;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.Guard;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * A short-lived, resource-bound capability derived from one distribution link.
 * It is not an authenticated Numou principal and carries no tenant membership.
 */
public final class RespondentGrant {
    private final RespondentGrantId id;
    private final DistributionLinkId distributionLinkId;
    private final TenantId tenantId;
    private final SurveyId surveyId;
    private final int publishedVersion;
    private final String schemaFingerprint;
    private final String credentialReference;
    private final Set<RespondentGrantScope> scopes;
    private final Instant issuedAt;
    private final Instant expiresAt;
    private RespondentGrantStatus status;
    private Instant revokedAt;

    private RespondentGrant(RespondentGrantId id, DistributionLinkId distributionLinkId,
                            TenantId tenantId, SurveyId surveyId, int publishedVersion,
                            String schemaFingerprint, String credentialReference,
                            Set<RespondentGrantScope> scopes, Instant issuedAt, Instant expiresAt) {
        this.id = Guard.notNull(id, "grant id");
        this.distributionLinkId = Guard.notNull(distributionLinkId, "distribution link id");
        this.tenantId = Guard.notNull(tenantId, "tenant id");
        this.surveyId = Guard.notNull(surveyId, "survey id");
        if (publishedVersion < 1) throw new IllegalArgumentException("publishedVersion must be positive");
        this.publishedVersion = publishedVersion;
        this.schemaFingerprint = Guard.notBlank(schemaFingerprint, "schema fingerprint");
        this.credentialReference = Guard.notBlank(credentialReference, "credential reference");
        if (scopes == null || scopes.isEmpty()) throw new IllegalArgumentException("at least one scope is required");
        this.scopes = Set.copyOf(EnumSet.copyOf(scopes));
        this.issuedAt = Guard.notNull(issuedAt, "issuedAt");
        this.expiresAt = Guard.notNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(issuedAt)) throw new IllegalArgumentException("expiresAt must be after issuedAt");
        this.status = RespondentGrantStatus.ACTIVE;
    }

    public static RespondentGrant fromLink(RespondentGrantId id, DistributionLink link,
                                           String credentialReference, Set<RespondentGrantScope> scopes,
                                           Instant issuedAt, Instant expiresAt) {
        Guard.notNull(link, "distribution link");
        if (!link.isUsableAt(issuedAt))
            throw new DomainException(ErrorCode.INVALID_STATE, "Distribution link is not usable");
        if (expiresAt.isAfter(link.expiresAt()))
            throw new IllegalArgumentException("grant cannot outlive its distribution link");
        return new RespondentGrant(id, link.id(), link.tenantId(), link.surveyId(),
                link.publishedVersion(), link.schemaFingerprint(), credentialReference,
                scopes, issuedAt, expiresAt);
    }

    public void revoke(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == RespondentGrantStatus.REVOKED) return;
        status = RespondentGrantStatus.REVOKED;
        revokedAt = now;
    }

    public boolean allows(RespondentGrantScope scope, Instant now) {
        Objects.requireNonNull(now, "now");
        return status == RespondentGrantStatus.ACTIVE && now.isBefore(expiresAt) && scopes.contains(scope);
    }

    public RespondentGrantId id() { return id; }
    public DistributionLinkId distributionLinkId() { return distributionLinkId; }
    public TenantId tenantId() { return tenantId; }
    public SurveyId surveyId() { return surveyId; }
    public int publishedVersion() { return publishedVersion; }
    public String schemaFingerprint() { return schemaFingerprint; }
    public String credentialReference() { return credentialReference; }
    public Set<RespondentGrantScope> scopes() { return scopes; }
    public Instant issuedAt() { return issuedAt; }
    public Instant expiresAt() { return expiresAt; }
    public RespondentGrantStatus status() { return status; }
    public java.util.Optional<Instant> revokedAt() { return java.util.Optional.ofNullable(revokedAt); }
}
