package tech.kayys.numou.survey.domain.distribution;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class DistributionLinkTest {
    private static final Instant CREATED = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant EXPIRY = CREATED.plusSeconds(3600);

    private DistributionLink link(int maxSessions) {
        return DistributionLink.create(DistributionLinkId.of("link-1"), TenantId.generate(),
                SurveyId.of("survey-1"), 3, "sha256:published-schema-v3",
                "credential-ref-1", CREATED, EXPIRY, maxSessions);
    }

    @Test
    void bindsLinkToOnePublishedSurveyVersionAndCountsAuthorizedStarts() {
        DistributionLink link = link(2);

        assertEquals(3, link.publishedVersion());
        assertEquals("sha256:published-schema-v3", link.schemaFingerprint());
        assertTrue(link.isUsableAt(CREATED));
        link.recordSessionStarted(CREATED.plusSeconds(1));
        link.recordSessionStarted(CREATED.plusSeconds(2));
        assertFalse(link.isUsableAt(CREATED.plusSeconds(3)));
        assertEquals(2, link.sessionsStarted());
    }

    @Test
    void rejectsExpiredRevokedAndOverLimitLinks() {
        DistributionLink limited = link(1);
        limited.recordSessionStarted(CREATED.plusSeconds(1));
        assertThrows(RuntimeException.class, () -> limited.recordSessionStarted(CREATED.plusSeconds(2)));

        DistributionLink expired = link(0);
        assertFalse(expired.isUsableAt(EXPIRY));
        assertThrows(RuntimeException.class, () -> expired.recordSessionStarted(EXPIRY));

        DistributionLink revoked = link(0);
        revoked.revoke(CREATED.plusSeconds(5));
        assertFalse(revoked.isUsableAt(CREATED.plusSeconds(6)));
        assertThrows(RuntimeException.class, () -> revoked.recordSessionStarted(CREATED.plusSeconds(6)));
    }

    @Test
    void copyPreservesLifecycleWithoutSharingMutableState() {
        DistributionLink original = link(0);
        original.recordSessionStarted(CREATED.plusSeconds(1));

        DistributionLink copy = original.copy();
        copy.revoke(CREATED.plusSeconds(2));

        assertEquals(1, original.sessionsStarted());
        assertTrue(original.isUsableAt(CREATED.plusSeconds(3)));
        assertFalse(copy.isUsableAt(CREATED.plusSeconds(3)));
    }

    @Test
    void rejectsInvalidExpiryAndVersion() {
        assertThrows(IllegalArgumentException.class, () -> DistributionLink.create(
                DistributionLinkId.of("bad"), TenantId.generate(), SurveyId.of("survey-1"),
                0, "fingerprint", "credential", CREATED, EXPIRY, 0));
        assertThrows(IllegalArgumentException.class, () -> DistributionLink.create(
                DistributionLinkId.of("bad"), TenantId.generate(), SurveyId.of("survey-1"),
                1, "fingerprint", "credential", CREATED, CREATED, 0));
    }
}
