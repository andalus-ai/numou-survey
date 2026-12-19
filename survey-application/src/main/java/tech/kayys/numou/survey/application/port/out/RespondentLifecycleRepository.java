package tech.kayys.numou.survey.application.port.out;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;

import java.time.Instant;

/**
 * Atomic lifecycle writes for respondent distribution links and grants.
 * Implementations serialize these operations with session reservation by locking
 * the parent distribution link before any child grant.
 */
public interface RespondentLifecycleRepository {
    /** Revokes the link and all active child grants; returns the number of grants newly revoked. */
    int revokeDistributionLink(TenantId tenantId, DistributionLinkId linkId, Instant revokedAt);

    /** Revokes one grant only when it belongs to the supplied tenant and parent link. */
    boolean revokeRespondentGrant(TenantId tenantId, DistributionLinkId linkId,
                                  RespondentGrantId grantId, Instant revokedAt);
}
