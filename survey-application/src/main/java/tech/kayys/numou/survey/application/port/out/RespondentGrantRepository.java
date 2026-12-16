package tech.kayys.numou.survey.application.port.out;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.distribution.RespondentGrant;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;

import java.util.Optional;

/** Durable storage for respondent grants. Implementations must enforce unique credential references. */
public interface RespondentGrantRepository {
    RespondentGrant save(RespondentGrant grant);

    Optional<RespondentGrant> findById(TenantId tenantId, RespondentGrantId id);

    Optional<RespondentGrant> findByCredentialReference(String credentialReference);
}
