package tech.kayys.numou.survey.bootstrap;

import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.ws.rs.NotAuthorizedException;
import io.quarkus.security.identity.SecurityIdentity;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.application.TenantContext;

import java.util.UUID;

/**
 * Converts identity attributes populated by the trusted Numou Identity/Security integration
 * into the explicit application context. Caller-supplied tenant headers are never consulted.
 */
@jakarta.enterprise.context.ApplicationScoped
public class TenantContextProducer {
    @Produces
    @RequestScoped
    TenantContext tenantContext(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            throw new NotAuthorizedException("Bearer");
        }
        Object tenantClaim = identity.getAttribute("tenant_id");
        if (tenantClaim == null || tenantClaim.toString().isBlank()) {
            throw new NotAuthorizedException("A trusted tenant claim is required");
        }
        try {
            TenantId tenantId = TenantId.of(UUID.fromString(tenantClaim.toString()));
            String actorId = identity.getPrincipal() == null ? null : identity.getPrincipal().getName();
            return new TenantContext(tenantId, actorId);
        } catch (IllegalArgumentException invalidTenant) {
            throw new NotAuthorizedException("The authenticated tenant claim is invalid");
        }
    }
}
