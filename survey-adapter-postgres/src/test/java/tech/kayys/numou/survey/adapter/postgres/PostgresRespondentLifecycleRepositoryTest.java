package tech.kayys.numou.survey.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgresRespondentLifecycleRepositoryTest {
    private static final String TENANT = "tenant-a";
    private static final String LINK = "link-a";
    private static final String GRANT = "grant-a";

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    private static DataSource dataSource;
    private PostgresRespondentLifecycleRepository repository;

    @BeforeAll
    static void migrate() throws Exception {
        executeMigration("/db/migration/V1__respondent_distribution_and_session.sql");
        executeMigration("/db/migration/V2__credential_revocation_outbox.sql");
        PGSimpleDataSource postgres = new PGSimpleDataSource();
        postgres.setURL(POSTGRES.getJdbcUrl());
        postgres.setUser(POSTGRES.getUsername());
        postgres.setPassword(POSTGRES.getPassword());
        dataSource = postgres;
    }

    private static void executeMigration(String resource) throws Exception {
        try (var input = PostgresRespondentLifecycleRepositoryTest.class.getResourceAsStream(resource)) {
            assertNotNull(input, resource + " must be available");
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
    }

    @BeforeEach
    void reset() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE survey_credential_revocation_outbox, survey_respondent_session_receipt, survey_response, survey_respondent_grant, survey_distribution_link CASCADE");
            statement.execute("""
                    INSERT INTO survey_distribution_link
                    (tenant_id, distribution_link_id, survey_id, published_version,
                     schema_fingerprint, credential_reference, created_at, expires_at,
                     max_sessions, sessions_started, status)
                    VALUES ('tenant-a', 'link-a', 'survey-a', 1, 'fingerprint-a',
                            'credential-link-a', now() - interval '1 minute',
                            now() + interval '1 day', 0, 0, 'ACTIVE')
                    """);
        }
        insertGrant(GRANT, "credential-grant-a");
        insertGrant("grant-b", "credential-grant-b");
        repository = new PostgresRespondentLifecycleRepository(dataSource);
    }

    @Test
    void parentRevocationAtomicallyRevokesAllActiveGrantsAndQueuesCredentials() throws Exception {
        int changed = repository.revokeDistributionLink(tenant(TENANT), link(LINK), Instant.now());

        assertEquals(2, changed);
        assertEquals(1, scalar("SELECT count(*) FROM survey_distribution_link WHERE status = 'REVOKED'"));
        assertEquals(2, scalar("SELECT count(*) FROM survey_respondent_grant WHERE status = 'REVOKED'"));
        assertEquals(3, scalar("SELECT count(*) FROM survey_credential_revocation_outbox"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_credential_revocation_outbox WHERE aggregate_type = 'DISTRIBUTION_LINK' AND credential_reference = 'credential-link-a'"));
        assertEquals(2, scalar("SELECT count(*) FROM survey_credential_revocation_outbox WHERE aggregate_type = 'RESPONDENT_GRANT'"));
        assertEquals(0, scalar("SELECT count(*) FROM survey_credential_revocation_outbox WHERE delivered_at IS NOT NULL"));
    }

    @Test
    void repeatedParentRevocationIsIdempotentAndDoesNotDuplicateOutboxRows() throws Exception {
        Instant now = Instant.now();
        assertEquals(2, repository.revokeDistributionLink(tenant(TENANT), link(LINK), now));
        assertEquals(0, repository.revokeDistributionLink(tenant(TENANT), link(LINK), now.plusSeconds(1)));

        assertEquals(3, scalar("SELECT count(*) FROM survey_credential_revocation_outbox"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_distribution_link WHERE revoked_at = TIMESTAMPTZ '" + now + "'"));
    }

    @Test
    void grantRevocationQueuesOnlyThatCredentialAndIsIdempotent() throws Exception {
        Instant now = Instant.now();
        assertTrue(repository.revokeRespondentGrant(tenant(TENANT), link(LINK), grant(GRANT), now));
        assertFalse(repository.revokeRespondentGrant(tenant(TENANT), link(LINK), grant(GRANT), now.plusSeconds(1)));

        assertEquals(1, scalar("SELECT count(*) FROM survey_respondent_grant WHERE respondent_grant_id = 'grant-a' AND status = 'REVOKED'"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_respondent_grant WHERE respondent_grant_id = 'grant-b' AND status = 'ACTIVE'"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_credential_revocation_outbox"));
        assertEquals(1, scalar("SELECT count(*) FROM survey_credential_revocation_outbox WHERE credential_reference = 'credential-grant-a'"));
    }

    @Test
    void grantFromAnotherParentCannotBeRevokedThroughThisLink() {
        DomainException failure = assertThrows(DomainException.class, () ->
                repository.revokeRespondentGrant(tenant(TENANT), link("other-link"), grant(GRANT), Instant.now()));
        assertEquals(ErrorCode.NOT_FOUND, failure.code());
        assertEquals(0, scalarUnchecked("SELECT count(*) FROM survey_credential_revocation_outbox"));
    }

    @Test
    void grantRevocationWaitsForParentLinkLockBeforeTouchingGrant() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection();
             Statement statement = blocker.createStatement()) {
            blocker.setAutoCommit(false);
            statement.executeQuery("SELECT distribution_link_id FROM survey_distribution_link WHERE tenant_id = 'tenant-a' AND distribution_link_id = 'link-a' FOR UPDATE").close();
            var future = executor.submit(() -> {
                started.countDown();
                return repository.revokeRespondentGrant(tenant(TENANT), link(LINK), grant(GRANT), Instant.now());
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Thread.sleep(200);
            assertFalse(future.isDone(), "grant revocation must wait on the parent link lock");
            blocker.commit();
            assertTrue(future.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, scalar("SELECT count(*) FROM survey_credential_revocation_outbox"));
    }

    @Test
    void linkRevocationWaitsForParentLockAndThenRevokesChildren() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection();
             Statement statement = blocker.createStatement()) {
            blocker.setAutoCommit(false);
            statement.executeQuery("SELECT distribution_link_id FROM survey_distribution_link WHERE tenant_id = 'tenant-a' AND distribution_link_id = 'link-a' FOR UPDATE").close();
            var future = executor.submit(() -> {
                started.countDown();
                return repository.revokeDistributionLink(tenant(TENANT), link(LINK), Instant.now());
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Thread.sleep(200);
            assertFalse(future.isDone(), "link revocation must serialize on the parent link row");
            blocker.commit();
            assertEquals(2, future.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(3, scalar("SELECT count(*) FROM survey_credential_revocation_outbox"));
    }

    private static void insertGrant(String grantId, String credentialReference) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO survey_respondent_grant
                    (tenant_id, respondent_grant_id, distribution_link_id, survey_id,
                     published_version, schema_fingerprint, credential_reference, scopes,
                     issued_at, expires_at, status)
                    VALUES ('tenant-a', ?, 'link-a', 'survey-a', 1, 'fingerprint-a', ?,
                            ARRAY['START_SESSION'], ?, ?, 'ACTIVE')
                    """)) {
            Instant now = Instant.now();
            ps.setString(1, grantId);
            ps.setString(2, credentialReference);
            ps.setTimestamp(3, Timestamp.from(now.minusSeconds(60)));
            ps.setTimestamp(4, Timestamp.from(now.plusSeconds(3600)));
            ps.executeUpdate();
        }
    }

    private static TenantId tenant(String value) { return TenantId.of(value); }
    private static DistributionLinkId link(String value) { return DistributionLinkId.of(value); }
    private static RespondentGrantId grant(String value) { return RespondentGrantId.of(value); }

    private static int scalar(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    private static int scalarUnchecked(String sql) {
        try { return scalar(sql); } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
