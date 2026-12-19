package tech.kayys.numou.survey.adapter.postgres;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Executes the checked-in PostgreSQL migration against a real PostgreSQL engine.
 * This deliberately validates the canonical schema contract before repository-level
 * concurrency tests and runtime wiring are introduced.
 */
@Testcontainers
class RespondentPersistenceSchemaTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @BeforeAll
    static void applyMigration() throws Exception {
        String migration;
        try (var input = RespondentPersistenceSchemaTest.class.getResourceAsStream(
                "/db/migration/V1__respondent_distribution_and_session.sql")) {
            assertNotNull(input, "V1 migration must be on the test classpath");
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {
            for (String sql : migration.split(";")) {
                String executable = stripCommentLines(sql).trim();
                if (!executable.isEmpty()) statement.execute(executable);
            }
        }
    }

    @Test
    void migrationCreatesAllRespondentPersistenceTables() throws SQLException {
        try (Connection connection = connection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            for (String table : List.of(
                    "survey_distribution_link",
                    "survey_respondent_grant",
                    "survey_response",
                    "survey_respondent_session_receipt")) {
                try (ResultSet result = metadata.getTables(null, "public", table, new String[]{"TABLE"})) {
                    assertTrue(result.next(), "Missing table: " + table);
                }
            }
        }
    }

    @Test
    void migrationEnforcesTenantScopedForeignKeysAndUniqueBindings() throws SQLException {
        try (Connection connection = connection()) {
            assertTrue(hasForeignKey(connection, "survey_respondent_grant",
                    "survey_distribution_link"));
            assertTrue(hasForeignKey(connection, "survey_response",
                    "survey_respondent_grant"));
            assertTrue(hasUniqueIndex(connection, "survey_response",
                    "tenant_id", "respondent_grant_id"));
            assertTrue(hasUniqueIndex(connection, "survey_respondent_session_receipt",
                    "tenant_id", "respondent_grant_id", "digest_key_version", "idempotency_digest"));
        }
    }

    @Test
    void migrationRejectsInvalidQuotaAndNonFixedSizeDigests() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO survey_distribution_link
                    (tenant_id, distribution_link_id, survey_id, published_version,
                     schema_fingerprint, credential_reference, created_at, expires_at,
                     max_sessions, sessions_started, status)
                    VALUES ('tenant-a', 'link-a', 'survey-a', 1, 'fp-a', 'cred-link-a',
                            now(), now() + interval '1 day', 0, 0, 'ACTIVE')
                    """);
            statement.executeUpdate("""
                    INSERT INTO survey_respondent_grant
                    (tenant_id, respondent_grant_id, distribution_link_id, survey_id,
                     published_version, schema_fingerprint, credential_reference, scopes,
                     issued_at, expires_at, status)
                    VALUES ('tenant-a', 'grant-a', 'link-a', 'survey-a', 1, 'fp-a',
                            'cred-grant-a', ARRAY['START_SESSION'], now(),
                            now() + interval '1 day', 'ACTIVE')
                    """);
            statement.executeUpdate("""
                    INSERT INTO survey_response
                    (tenant_id, response_id, survey_id, respondent_grant_id, published_version,
                     schema_fingerprint, attempt, status, started_at)
                    VALUES ('tenant-a', 'response-a', 'survey-a', 'grant-a', 1, 'fp-a',
                            1, 'IN_PROGRESS', now())
                    """);
            assertThrows(SQLException.class, () -> statement.executeUpdate("""
                    INSERT INTO survey_distribution_link
                    (tenant_id, distribution_link_id, survey_id, published_version,
                     schema_fingerprint, credential_reference, created_at, expires_at,
                     max_sessions, sessions_started, status)
                    VALUES ('tenant-a', 'link-bad', 'survey-a', 1, 'fp-a', 'cred-link-bad',
                            now(), now() + interval '1 day', 1, 2, 'ACTIVE')
                    """));
            assertThrows(SQLException.class, () -> statement.executeUpdate("""
                    INSERT INTO survey_respondent_session_receipt
                    (tenant_id, respondent_grant_id, digest_key_version, idempotency_digest,
                     response_id, created_at)
                    VALUES ('tenant-a', 'missing-grant', 'v1', decode('abcd', 'hex'),
                            'missing-response', now())
                    """));
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static boolean hasForeignKey(Connection connection, String table, String target)
            throws SQLException {
        try (ResultSet keys = connection.getMetaData().getImportedKeys(null, "public", table)) {
            while (keys.next()) {
                if (target.equalsIgnoreCase(keys.getString("PKTABLE_NAME"))) return true;
            }
        }
        return false;
    }

    private static boolean hasUniqueIndex(Connection connection, String table, String... columns)
            throws SQLException {
        Map<String, Set<String>> indexedColumns = new HashMap<>();
        try (ResultSet indexes = connection.getMetaData().getIndexInfo(null, "public", table, true, false)) {
            while (indexes.next()) {
                String indexName = indexes.getString("INDEX_NAME");
                String column = indexes.getString("COLUMN_NAME");
                if (indexName != null && column != null) {
                    indexedColumns.computeIfAbsent(indexName, ignored -> new HashSet<>()).add(column);
                }
            }
        }
        Set<String> expected = Set.of(columns);
        return indexedColumns.values().stream().anyMatch(expected::equals);
    }

    private static String stripCommentLines(String sql) {
        return sql.lines()
                .filter(line -> !line.stripLeading().startsWith("--"))
                .reduce("", (left, right) -> left + right + "\n");
    }
}
