package tech.kayys.numou.survey.application.port.in;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.application.TenantContext;
import tech.kayys.numou.survey.domain.distribution.RespondentGrantScope;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;
import java.util.Set;

/** Issue, resolve, and revoke narrowly scoped anonymous respondent capabilities. */
public interface RespondentAccessUseCase {
    /** Tenant-authorized operation. The returned secret is disclosed once and must not be logged. */
    IssuedRespondentGrant issue(TenantContext ctx, IssueRespondentGrant command);

    /** Public credential resolution. Tenant ownership is derived from the persisted grant, never caller input. */
    ResolvedRespondentGrant resolve(String presentedSecret);

    /** Tenant-authorized revocation. */
    void revoke(TenantContext ctx, RespondentGrantId grantId);

    record IssueRespondentGrant(DistributionLinkId distributionLinkId,
                                Set<RespondentGrantScope> scopes, Instant expiresAt) {
        public IssueRespondentGrant {
            scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        }
    }

    record IssuedRespondentGrant(RespondentGrantId grantId, SurveyId surveyId,
                                 int publishedVersion, Instant expiresAt, String oneTimeSecret) {}

    /** Includes trusted tenant scope resolved from the stored grant, never from request input. */
    record ResolvedRespondentGrant(TenantId tenantId, RespondentGrantId grantId,
                                   DistributionLinkId distributionLinkId, SurveyId surveyId,
                                   int publishedVersion, String schemaFingerprint,
                                   Set<RespondentGrantScope> scopes, Instant expiresAt) {
        public ResolvedRespondentGrant {
            if (tenantId == null || grantId == null || distributionLinkId == null || surveyId == null)
                throw new IllegalArgumentException("resolved grant identifiers are required");
            if (publishedVersion < 1) throw new IllegalArgumentException("publishedVersion must be positive");
            if (schemaFingerprint == null || schemaFingerprint.isBlank())
                throw new IllegalArgumentException("schemaFingerprint is required");
            scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        }
    }
}
