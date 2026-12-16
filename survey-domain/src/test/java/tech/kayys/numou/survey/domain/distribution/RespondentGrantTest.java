package tech.kayys.numou.survey.domain.distribution;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

class RespondentGrantTest {
    private static final Instant ISSUED = Instant.parse("2026-12-10T10:00:00Z");
    private static final Instant LINK_EXPIRY = ISSUED.plusSeconds(3600);

    private DistributionLink link() {
        return DistributionLink.create(DistributionLinkId.of("link-1"), TenantId.generate(),
                SurveyId.of("survey-1"), 4, "schema-v4-fingerprint",
                "link-credential-ref", ISSUED.minusSeconds(60), LINK_EXPIRY, 10);
    }

    @Test
    void grantInheritsImmutableResourceBindingAndOnlyExplicitScopes() {
        var link = link();
        var grant = RespondentGrant.fromLink(RespondentGrantId.of("grant-1"), link,
                "grant-credential-ref", EnumSet.of(RespondentGrantScope.START_SESSION,
                        RespondentGrantScope.WRITE_ANSWERS), ISSUED, ISSUED.plusSeconds(900));

        assertEquals(link.id(), grant.distributionLinkId());
        assertEquals(link.tenantId(), grant.tenantId());
        assertEquals(link.surveyId(), grant.surveyId());
        assertEquals(4, grant.publishedVersion());
        assertEquals("schema-v4-fingerprint", grant.schemaFingerprint());
        assertTrue(grant.allows(RespondentGrantScope.START_SESSION, ISSUED));
        assertFalse(grant.allows(RespondentGrantScope.SUBMIT_RESPONSE, ISSUED));
    }

    @Test
    void grantCannotOutliveLinkOrBeIssuedFromUnusableLink() {
        var link = link();
        assertThrows(IllegalArgumentException.class, () -> RespondentGrant.fromLink(
                RespondentGrantId.of("too-long"), link, "credential",
                EnumSet.of(RespondentGrantScope.START_SESSION), ISSUED,
                LINK_EXPIRY.plusSeconds(1)));

        link.revoke(ISSUED.minusSeconds(1));
        assertThrows(RuntimeException.class, () -> RespondentGrant.fromLink(
                RespondentGrantId.of("revoked-link"), link, "credential",
                EnumSet.of(RespondentGrantScope.START_SESSION), ISSUED, ISSUED.plusSeconds(60)));
    }

    @Test
    void expiryAndRevocationRemoveAllCapabilities() {
        var grant = RespondentGrant.fromLink(RespondentGrantId.of("grant-1"), link(),
                "grant-credential-ref", EnumSet.allOf(RespondentGrantScope.class),
                ISSUED, ISSUED.plusSeconds(60));

        assertFalse(grant.allows(RespondentGrantScope.READ_SESSION, ISSUED.plusSeconds(60)));
        grant.revoke(ISSUED.plusSeconds(10));
        grant.revoke(ISSUED.plusSeconds(11));

        assertEquals(RespondentGrantStatus.REVOKED, grant.status());
        assertEquals(ISSUED.plusSeconds(10), grant.revokedAt().orElseThrow());
        assertFalse(grant.allows(RespondentGrantScope.READ_SESSION, ISSUED.plusSeconds(12)));
    }

    @Test
    void scopesAreDefensivelyCopied() {
        var scopes = EnumSet.of(RespondentGrantScope.START_SESSION);
        var grant = RespondentGrant.fromLink(RespondentGrantId.of("grant-1"), link(),
                "grant-credential-ref", scopes, ISSUED, ISSUED.plusSeconds(60));
        scopes.add(RespondentGrantScope.SUBMIT_RESPONSE);

        assertEquals(1, grant.scopes().size());
        assertThrows(UnsupportedOperationException.class,
                () -> grant.scopes().add(RespondentGrantScope.SUBMIT_RESPONSE));
    }
}
