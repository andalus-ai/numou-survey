package tech.kayys.numou.survey.application.port.out;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.response.Response;

import java.time.Instant;
import java.util.Optional;

/**
 * Transactional respondent-session reservation.
 *
 * A conforming durable adapter locks/revalidates the tenant-scoped grant and parent link,
 * checks both expiries/revocation states and the link's session quota, increments link usage,
 * and creates the response + idempotency receipt in one transaction. It enforces one response
 * per grant and same-key replay. A different key for an already-bound grant conflicts.
 * Idempotency keys must be stored as keyed digests, never raw values. Read-then-save is invalid.
 */
public interface RespondentSessionRepository {
    ReservationResult reserve(TenantId tenantId, DistributionLinkId linkId,
                              RespondentGrantId grantId, String idempotencyKey,
                              Instant reservedAt, Response candidate);

    Optional<Response> findByGrantId(TenantId tenantId, RespondentGrantId grantId);

    /** Tenant-scoped lookup for subsequent session operations. */
    Optional<Response> findById(TenantId tenantId, ResponseId responseId);

    record ReservationResult(Response response, boolean created) {}
}
