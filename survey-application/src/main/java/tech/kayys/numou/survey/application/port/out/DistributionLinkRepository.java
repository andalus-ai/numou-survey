package tech.kayys.numou.survey.application.port.out;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.distribution.DistributionLink;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;

import java.util.Optional;

/** Persistence boundary for tenant-owned distribution links. */
public interface DistributionLinkRepository {
    Optional<DistributionLink> findById(TenantId tenantId, DistributionLinkId id);
}
