package tech.kayys.numou.survey.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgresCredentialRevocationOutboxAdapterTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static DataSource dataSource;
    private PostgresCredentialRevocationOutboxAdapter adapter;

    @BeforeAll
    static void migrate() throws Exception {
        for (String resource : new String[]{
                "/db/migration/V1__respondent_distribution_and_session.sql",
                "/db/migration/V2__credential_revocation_outbox.sql",
                "/db/migration/V3__credential_revocation_outbox_terminal_state.sql"}) {
            try (var input = PostgresCredentialRevocationOutboxAdapterTest.class.getResourceAsStream(resource)) {
                assertNotNull(input, resource);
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
        PGSimpleDataSource postgres = new PGSimpleDataSource();
        postgres.setURL(POSTGRES.getJdbcUrl());
        postgres.setUser(POSTGRES.getUsername());
        postgres.setPassword(POSTGRES.getPassword());
        dataSource = postgres;
    }

    @BeforeEach
    void reset() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("TRUNCATE survey_credential_revocation_outbox CASCADE");
        }
        adapter = new PostgresCredentialRevocationOutboxAdapter(dataSource);
        insert("credential-a", Instant.now().minusSeconds(1));
    }

    @Test
    void skipLockedClaimsAreExclusiveAcrossWorkersAndExpiredLeasesAreRecoverable() {
        Instant now = Instant.now();
        var first = adapter.claim("worker-a", 10, now, now.plusSeconds(30));
        assertEquals(1, first.size());
        assertEquals(1, first.getFirst().attemptCount());
        assertNotNull(first.getFirst().leaseToken());
        assertFalse(adapter.markDelivered(first.getFirst().outboxId(),
                first.getFirst().leaseToken(), now.plusSeconds(30)), "expired leases cannot be acknowledged");

        assertTrue(adapter.claim("worker-b", 10, now, now.plusSeconds(30)).isEmpty());

        var recovered = adapter.claim("worker-b", 10, now.plusSeconds(31), now.plusSeconds(60));
        assertEquals(1, recovered.size());
        assertEquals(2, recovered.getFirst().attemptCount());
        assertFalse(adapter.markDelivered(first.getFirst().outboxId(),
                first.getFirst().leaseToken(), now.plusSeconds(32)), "a stale fencing token cannot acknowledge a reclaimed lease");
    }

    @Test
    void retryBackoffAndTerminalFailureArePersisted() throws Exception {
        Instant now = Instant.now();
        var first = adapter.claim("worker-a", 1, now, now.plusSeconds(30)).getFirst();
        UUID id = first.outboxId();

        assertTrue(adapter.recordFailure(id, first.leaseToken(), now.plusSeconds(60),
                "provider unavailable", 2, now));
        assertTrue(adapter.claim("worker-b", 1, now.plusSeconds(31), now.plusSeconds(60)).isEmpty());

        var second = adapter.claim("worker-b", 1, now.plusSeconds(61), now.plusSeconds(90));
        assertEquals(1, second.size());
        assertEquals(2, second.getFirst().attemptCount());
        assertTrue(adapter.recordFailure(id, second.getFirst().leaseToken(), now.plusSeconds(120),
                "provider unavailable", 2, now.plusSeconds(61)));

        assertEquals(1, scalar("SELECT count(*) FROM survey_credential_revocation_outbox WHERE failed_at IS NOT NULL"));
        assertTrue(adapter.claim("worker-c", 1, now.plusSeconds(500), now.plusSeconds(530)).isEmpty());
    }

    @Test
    void onlyCurrentLeaseOwnerCanAcknowledgeDelivery() {
        Instant now = Instant.now();
        var claimed = adapter.claim("worker-a", 1, now, now.plusSeconds(30)).getFirst();
        UUID id = claimed.outboxId();

        assertFalse(adapter.markDelivered(id, UUID.randomUUID(), now.plusSeconds(1)));
        assertTrue(adapter.markDelivered(id, claimed.leaseToken(), now.plusSeconds(1)));
        assertTrue(adapter.claim("worker-b", 1, now.plusSeconds(60), now.plusSeconds(90)).isEmpty());
        assertEquals(1, scalarUnchecked("SELECT count(*) FROM survey_credential_revocation_outbox WHERE delivered_at IS NOT NULL"));
    }

    private static void insert(String reference, Instant availableAt) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO survey_credential_revocation_outbox
                    (outbox_id, tenant_id, aggregate_type, aggregate_id, credential_reference,
                     credential_purpose, created_at, available_at)
                    VALUES (?, 'tenant-a', 'RESPONDENT_GRANT', ?, ?, 'SURVEY_RESPONDENT_GRANT', ?, ?)
                    """)) {
            Instant created = Instant.now();
            ps.setObject(1, UUID.randomUUID());
            ps.setString(2, UUID.randomUUID().toString());
            ps.setString(3, reference);
            ps.setTimestamp(4, java.sql.Timestamp.from(created));
            ps.setTimestamp(5, java.sql.Timestamp.from(availableAt));
            ps.executeUpdate();
        }
    }

    private static int scalar(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
             var rs = s.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private static int scalarUnchecked(String sql) {
        try { return scalar(sql); } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
