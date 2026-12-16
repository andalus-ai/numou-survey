package tech.kayys.numou.survey.application.port.out;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.response.Response;

import java.util.Optional;

/**
 * Atomic respondent-session reservation. A durable adapter must enforce one response per
 * tenant + grant and idempotent replay for the same tenant + grant + key. A different key
 * for an already-bound grant conflicts. Insert and uniqueness checks must share one transaction;
 * read-then-save implementations are not conforming.
 */
public interface RespondentSessionRepository {
    ReservationResult reserve(TenantId tenantId, RespondentGrantId grantId,
                              String idempotencyKey, Response candidate);

    Optional<Response> findByGrantId(TenantId tenantId, RespondentGrantId grantId);

    /** Tenant-scoped lookup for subsequent session operations. */
    Optional<Response> findById(TenantId tenantId, ResponseId responseId);

    record ReservationResult(Response response, boolean created) {}
}
