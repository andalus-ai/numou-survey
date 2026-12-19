package tech.kayys.numou.survey.adapter.postgres;

import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort;
import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort.CredentialPurpose;
import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort.RevocationCommand;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL SKIP LOCKED lease/ack adapter for the credential-revocation outbox. */
public final class PostgresCredentialRevocationOutboxAdapter implements CredentialRevocationOutboxPort {
    private final DataSource dataSource;

    public PostgresCredentialRevocationOutboxAdapter(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public List<RevocationCommand> claim(String workerId, int limit, Instant now, Instant leaseUntil) {
        requireWorker(workerId);
        if (limit < 1 || limit > 500) throw new IllegalArgumentException("limit must be 1..500");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(leaseUntil, "leaseUntil");
        if (!leaseUntil.isAfter(now)) throw new IllegalArgumentException("leaseUntil must be after now");

        UUID leaseToken = UUID.randomUUID();
        String sql = """
                WITH candidates AS (
                    SELECT outbox_id
                      FROM survey_credential_revocation_outbox
                     WHERE delivered_at IS NULL AND failed_at IS NULL
                       AND available_at <= ?
                       AND (lease_until IS NULL OR lease_until <= ?)
                     ORDER BY available_at, created_at, outbox_id
                     LIMIT ?
                     FOR UPDATE SKIP LOCKED
                )
                UPDATE survey_credential_revocation_outbox o
                   SET lease_owner = ?, lease_token = ?, lease_until = ?, attempt_count = attempt_count + 1
                  FROM candidates c
                 WHERE o.outbox_id = c.outbox_id
                RETURNING o.outbox_id, o.lease_token, o.credential_reference, o.credential_purpose, o.attempt_count
                """;
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setInt(3, limit);
                ps.setString(4, workerId);
                ps.setObject(5, leaseToken);
                ps.setTimestamp(6, Timestamp.from(leaseUntil));
                List<RevocationCommand> result = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(new RevocationCommand(rs.getObject("outbox_id", UUID.class),
                                rs.getObject("lease_token", UUID.class), rs.getString("credential_reference"),
                                parsePurpose(rs.getString("credential_purpose")),
                                rs.getInt("attempt_count")));
                    }
                }
                c.commit();
                return List.copyOf(result);
            } catch (SQLException | RuntimeException failure) {
                rollback(c, failure);
                throw failure;
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    @Override
    public boolean markDelivered(UUID outboxId, UUID leaseToken, Instant deliveredAt) {
        Objects.requireNonNull(outboxId, "outboxId");
        Objects.requireNonNull(leaseToken, "leaseToken");
        Objects.requireNonNull(deliveredAt, "deliveredAt");
        return update("""
                UPDATE survey_credential_revocation_outbox
                   SET delivered_at = ?, lease_owner = NULL, lease_token = NULL, lease_until = NULL, last_error = NULL
                 WHERE outbox_id = ? AND lease_token = ? AND lease_until > ? AND delivered_at IS NULL AND failed_at IS NULL
                """, ps -> {
            ps.setTimestamp(1, Timestamp.from(deliveredAt));
            ps.setObject(2, outboxId);
            ps.setObject(3, leaseToken);
            ps.setTimestamp(4, Timestamp.from(deliveredAt));
        });
    }

    @Override
    public boolean recordFailure(UUID outboxId, UUID leaseToken, Instant retryAt,
                                 String safeError, int maxAttempts, Instant failedAt) {
        Objects.requireNonNull(outboxId, "outboxId");
        Objects.requireNonNull(leaseToken, "leaseToken");
        Objects.requireNonNull(retryAt, "retryAt");
        Objects.requireNonNull(failedAt, "failedAt");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be positive");
        String error = safeError == null ? "credential revocation failed" : safeError;
        if (error.length() > 1800) error = error.substring(0, 1800);
        final String boundedError = error;
        return update("""
                UPDATE survey_credential_revocation_outbox
                   SET failed_at = CASE WHEN attempt_count >= ? THEN ? ELSE NULL END,
                       available_at = CASE WHEN attempt_count >= ? THEN available_at ELSE ? END,
                       last_error = ?, lease_owner = NULL, lease_token = NULL, lease_until = NULL
                 WHERE outbox_id = ? AND lease_token = ? AND lease_until > ? AND delivered_at IS NULL AND failed_at IS NULL
                """, ps -> {
            ps.setInt(1, maxAttempts);
            ps.setTimestamp(2, Timestamp.from(failedAt));
            ps.setInt(3, maxAttempts);
            ps.setTimestamp(4, Timestamp.from(retryAt));
            ps.setString(5, boundedError);
            ps.setObject(6, outboxId);
            ps.setObject(7, leaseToken);
            ps.setTimestamp(8, Timestamp.from(failedAt));
        });
    }

    private boolean update(String sql, SqlBinder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            return ps.executeUpdate() == 1;
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    private CredentialPurpose parsePurpose(String value) {
        return switch (value) {
            case "SURVEY_DISTRIBUTION_LINK" -> CredentialPurpose.SURVEY_DISTRIBUTION_LINK;
            case "SURVEY_RESPONDENT_GRANT" -> CredentialPurpose.SURVEY_RESPONDENT_GRANT;
            default -> throw new IllegalStateException("Unsupported credential purpose in outbox: " + value);
        };
    }

    private void requireWorker(String workerId) {
        if (workerId == null || workerId.isBlank() || workerId.length() > 128)
            throw new IllegalArgumentException("workerId must contain 1..128 characters");
    }

    private void rollback(Connection c, Exception failure) {
        try { c.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
    }

    private IllegalStateException persistenceFailure(SQLException failure) {
        return new IllegalStateException("PostgreSQL credential revocation outbox operation failed", failure);
    }

    @FunctionalInterface private interface SqlBinder { void bind(PreparedStatement ps) throws SQLException; }
}
