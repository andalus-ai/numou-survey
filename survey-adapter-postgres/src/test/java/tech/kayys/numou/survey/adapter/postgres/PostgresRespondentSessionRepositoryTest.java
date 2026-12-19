package tech.kayys.numou.survey.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.application.port.out.IdempotencyKeyDigestPort;
import tech.kayys.numou.survey.application.port.out.RespondentSessionRepository;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.SurveyId;
import tech.kayys.numou.survey.domain.response.Response;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the reservation adapter against PostgreSQL, including its real row locks,
 * constraints, arrays, JSONB and transaction rollback behavior.
 */
@Testcontainers
class PostgresRespondentSessionRepositoryTest {
    private static final String TENANT = "tenant-a";
    private static final String LINK = "link-a";
    private static final String GRANT = "grant-a";
    private static final String SURVEY = "survey-a";
    private static final String FINGERPRINT = "schema-fingerprint-a";

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    private static DataSource dataSource;
    private final RotatingDigestPort digestPort = new RotatingDigestPort();
    private PostgresRespondentSessionRepository repository;

    @BeforeAll
    static void migrate() throws Exception {
        try (var input = PostgresRespondentSessionRepositoryTest.class.getResourceAsStream(
                "/db/migration/V1__respondent_distribution_and_session.sql")) {
            assertNotNull(input, "V1 migration must be available");
            String migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            try (Connection connection = DriverManager.getConnection(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                 Statement statement = connection.createStatement()) {
                for (String fragment : migration.split(";")) {
                    String sql = fragment.lines()
                            .filter(line -> !line.stripLeading().startsWith("--"))
                            .reduce("", (left, line) -> left + line + "\n").trim();
                    if (!sql.isEmpty()) statement.execute(sql);
                }
            }
        }
        PGSimpleDataSource postgres = new PGSimpleDataSource();
        postgres.setURL(POSTGRES.getJdbcUrl());
        postgres.setUser(POSTGRES.getUsername());
        postgres.setPassword(POSTGRES.getPassword());
        dataSource = postgres;
    }

    @BeforeEach
    void resetDatabase() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE survey_respondent_session_receipt, survey_response, survey_respondent_grant, survey_distribution_link CASCADE");
            statement.execute("""
                    INSERT INTO survey_distribution_link
                    (tenant_id, distribution_link_id, survey_id, published_version,
                     schema_fingerprint, credential_reference, created_at, expires_at,
                     max_sessions, sessions_started, status)
                    VALUES ('tenant-a', 'link-a', 'survey-a', 1, 'schema-fingerprint-a',
                            'credential-link-a', now() - interval '1 minute',
                            now() + interval '1 day', 0, 0, 'ACTIVE')
                    """);
        }
        insertGrant(GRANT, LINK, TENANT, Instant.now().plusSeconds(3600), "ACTIVE");
        digestPort.setVersions("v1");
        repository = new PostgresRespondentSessionRepository(dataSource, digestPort);
    }

    @Test
    void sameIdempotencyKeyReplaysTheOriginalResponseWithoutConsumingQuotaTwice() throws Exception {
        Instant now = Instant.now();
        var first = repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "same-key",
                now, candidate("response-first", TENANT, now));
        var replay = repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "same-key",
                now.plusMillis(1), candidate("response-retry", TENANT, now.plusMillis(1)));

        assertTrue(first.created());
        assertFalse(replay.created());
        assertEquals("response-first", replay.response().id().value());
        assertEquals(1, scalar("SELECT sessions_started FROM survey_distribution_link"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_response"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_respondent_session_receipt"));
    }

    @Test
    void differentIdempotencyKeyConflictsAndRollsBackTheQuotaIncrement() throws Exception {
        Instant now = Instant.now();
        repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key-one",
                now, candidate("response-one", TENANT, now));

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key-two",
                        now.plusSeconds(1), candidate("response-two", TENANT, now.plusSeconds(1))));

        assertEquals(ErrorCode.CONFLICT, failure.code());
        assertEquals(1, scalar("SELECT sessions_started FROM survey_distribution_link"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_response"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_respondent_session_receipt"));
    }

    @Test
    void exhaustedLinkQuotaRejectsASecondGrant() throws Exception {
        execute("UPDATE survey_distribution_link SET max_sessions = 1 WHERE tenant_id = 'tenant-a' AND distribution_link_id = 'link-a'");
        insertGrant("grant-b", LINK, TENANT, Instant.now().plusSeconds(3600), "ACTIVE");
        Instant now = Instant.now();
        repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "first",
                now, candidate("response-a", TENANT, now));

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant("grant-b"), "second",
                        now.plusSeconds(1), candidate("response-b", TENANT, now.plusSeconds(1))));

        assertEquals(ErrorCode.LIMIT_EXCEEDED, failure.code());
        assertEquals(1, scalar("SELECT sessions_started FROM survey_distribution_link"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_response"));
    }

    @Test
    void revokedParentLinkInvalidatesAnOtherwiseActiveGrant() throws Exception {
        execute("UPDATE survey_distribution_link SET status = 'REVOKED', revoked_at = now() WHERE tenant_id = 'tenant-a' AND distribution_link_id = 'link-a'");

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key",
                        Instant.now(), candidate("response-revoked", TENANT, Instant.now())));

        assertEquals(ErrorCode.INVALID_STATE, failure.code());
        assertEquals(0, scalar("SELECT count(*) FROM survey_response"));
        assertEquals(0, scalar("SELECT sessions_started FROM survey_distribution_link"));
    }

    @Test
    void expiredParentLinkInvalidatesAnOtherwiseActiveGrant() throws Exception {
        execute("UPDATE survey_distribution_link SET expires_at = now() - interval '1 second' WHERE tenant_id = 'tenant-a' AND distribution_link_id = 'link-a'");

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key",
                        Instant.now(), candidate("response-link-expired", TENANT, Instant.now())));

        assertEquals(ErrorCode.INVALID_STATE, failure.code());
        assertEquals(0, scalar("SELECT count(*) FROM survey_response"));
    }

    @Test
    void revokedGrantCannotStartASession() throws Exception {
        execute("UPDATE survey_respondent_grant SET status = 'REVOKED', revoked_at = now() WHERE tenant_id = 'tenant-a' AND respondent_grant_id = 'grant-a'");

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key",
                        Instant.now(), candidate("response-grant-revoked", TENANT, Instant.now())));

        assertEquals(ErrorCode.INVALID_STATE, failure.code());
        assertEquals(0, scalar("SELECT count(*) FROM survey_response"));
    }

    @Test
    void expiredGrantCannotStartASession() throws Exception {
        execute("UPDATE survey_respondent_grant SET expires_at = now() - interval '1 second' WHERE tenant_id = 'tenant-a' AND respondent_grant_id = 'grant-a'");

        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "key",
                        Instant.now(), candidate("response-expired", TENANT, Instant.now())));

        assertEquals(ErrorCode.INVALID_STATE, failure.code());
        assertEquals(0, scalar("SELECT count(*) FROM survey_response"));
    }

    @Test
    void tenantScopedLookupCannotReserveAnotherTenantsLink() throws Exception {
        DomainException failure = assertThrows(DomainException.class, () ->
                repository.reserve(tenant("tenant-b"), link(LINK), grant(GRANT), "key",
                        Instant.now(), candidate("response-cross-tenant", "tenant-b", Instant.now())));

        assertEquals(ErrorCode.NOT_FOUND, failure.code());
        assertEquals(0, scalar("SELECT count(*) FROM survey_response"));
    }

    @Test
    void retainedPreviousDigestVersionStillReplaysAfterRotation() {
        Instant now = Instant.now();
        repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "rotating-key",
                now, candidate("response-before-rotation", TENANT, now));
        digestPort.setVersions("v2", "v1");

        var replay = repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "rotating-key",
                now.plusSeconds(1), candidate("response-after-rotation", TENANT, now.plusSeconds(1)));

        assertFalse(replay.created());
        assertEquals("response-before-rotation", replay.response().id().value());
        assertEquals(1, scalar("SELECT sessions_started FROM survey_distribution_link"));
    }

    @Test
    void concurrentSameKeyStartsResolveToOneResponse() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> concurrentReserve("response-concurrent-a", ready, start));
            var second = pool.submit(() -> concurrentReserve("response-concurrent-b", ready, start));
            ready.await();
            start.countDown();
            var a = first.get();
            var b = second.get();

            assertEquals(a.response().id(), b.response().id());
            assertEquals(1, (a.created() ? 1 : 0) + (b.created() ? 1 : 0));
            assertEquals(1, scalar("SELECT sessions_started FROM survey_distribution_link"));
            assertEquals(1, scalar("SELECT count(*) FROM survey_response"));
        } finally {
            pool.shutdownNow();
        }
    }

    private RespondentSessionRepository.ReservationResult concurrentReserve(
            String responseId, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        Instant now = Instant.now();
        return repository.reserve(tenant(TENANT), link(LINK), grant(GRANT), "concurrent-key",
                now, candidate(responseId, TENANT, now));
    }

    private static void insertGrant(String grantId, String linkId, String tenant,
                                    Instant expiresAt, String status) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO survey_respondent_grant
                    (tenant_id, respondent_grant_id, distribution_link_id, survey_id,
                     published_version, schema_fingerprint, credential_reference, scopes,
                     issued_at, expires_at, status)
                    VALUES (?, ?, ?, 'survey-a', 1, 'schema-fingerprint-a', ?,
                            ARRAY['START_SESSION'], ?, ?, ?)
                    """)) {
            Instant issued = Instant.now().minusSeconds(60);
            ps.setString(1, tenant);
            ps.setString(2, grantId);
            ps.setString(3, linkId);
            ps.setString(4, "credential-" + grantId);
            ps.setTimestamp(5, Timestamp.from(issued));
            ps.setTimestamp(6, Timestamp.from(expiresAt));
            ps.setString(7, status);
            ps.executeUpdate();
        }
    }

    private static Response candidate(String responseId, String tenant, Instant startedAt) {
        return Response.startForPublication(ResponseId.of(responseId), TenantId.of(tenant),
                SurveyId.of(SURVEY), 1, FINGERPRINT, null, 1, startedAt);
    }

    private static TenantId tenant(String value) { return TenantId.of(value); }
    private static DistributionLinkId link(String value) { return DistributionLinkId.of(value); }
    private static RespondentGrantId grant(String value) { return RespondentGrantId.of(value); }

    private static void execute(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static int scalar(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    private static final class RotatingDigestPort implements IdempotencyKeyDigestPort {
        private List<String> versions = new ArrayList<>(List.of("v1"));

        void setVersions(String... versions) {
            this.versions = List.of(versions);
        }

        @Override
        public List<KeyedDigest> digestsForLookup(String purpose, String rawKey) {
            return versions.stream().map(version -> new KeyedDigest(version, digest(version, purpose, rawKey))).toList();
        }

        private static byte[] digest(String version, String purpose, String rawKey) {
            try {
                return MessageDigest.getInstance("SHA-256")
                        .digest((version + ":" + purpose + ":" + rawKey).getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
