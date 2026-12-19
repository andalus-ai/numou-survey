package tech.kayys.numou.survey.adapter.postgres;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.application.port.out.IdempotencyKeyDigestPort;
import tech.kayys.numou.survey.application.port.out.RespondentSessionRepository;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.SurveyId;
import tech.kayys.numou.survey.domain.response.Response;
import tech.kayys.numou.survey.domain.response.ResponseStatus;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC implementation of the respondent-session reservation port.
 *
 * The supplied digest provider must be backed by Numou Security. This adapter never stores
 * raw idempotency keys and deliberately contains no local cryptographic key material.
 */
public final class PostgresRespondentSessionRepository implements RespondentSessionRepository {
    private static final String PURPOSE = "numou-survey:respondent-session-start:v1";

    private final DataSource dataSource;
    private final IdempotencyKeyDigestPort digestPort;

    public PostgresRespondentSessionRepository(DataSource dataSource,
                                               IdempotencyKeyDigestPort digestPort) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.digestPort = Objects.requireNonNull(digestPort, "digestPort");
    }

    @Override
    public ReservationResult reserve(TenantId tenantId, DistributionLinkId linkId,
                                     RespondentGrantId grantId, String idempotencyKey,
                                     Instant reservedAt, Response candidate) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(linkId, "linkId");
        Objects.requireNonNull(grantId, "grantId");
        Objects.requireNonNull(reservedAt, "reservedAt");
        Objects.requireNonNull(candidate, "candidate");
        if (idempotencyKey == null || idempotencyKey.isBlank())
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Idempotency key is required");
        if (!candidate.tenantId().equals(tenantId) || !candidate.isPublicationBound())
            throw new DomainException(ErrorCode.INVALID_STATE, "Candidate response is not bound to the reservation tenant/publication");

        List<IdempotencyKeyDigestPort.KeyedDigest> digests =
                List.copyOf(digestPort.digestsForLookup(PURPOSE, idempotencyKey));
        if (digests.isEmpty())
            throw new DomainException(ErrorCode.INVALID_STATE, "Security digest provider returned no usable digest versions");

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                // Stable lock order: parent link first, then child grant.
                LinkRow link = lockLink(connection, tenantId.value(), linkId.value());
                GrantRow grant = lockGrant(connection, tenantId.value(), grantId.value(), linkId.value());
                validateReservation(link, grant, tenantId.value(), candidate, reservedAt);
                Optional<Response> replay = findReceipt(connection, tenantId.value(), grantId.value(), digests);
                if (replay.isPresent()) {
                    connection.commit();
                    return new ReservationResult(replay.get(), false);
                }
                if (link.maxSessions > 0 && link.sessionsStarted >= link.maxSessions)
                    throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Distribution link session limit reached");

                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE survey_distribution_link
                           SET sessions_started = sessions_started + 1, version = version + 1
                         WHERE tenant_id = ? AND distribution_link_id = ? AND status = 'ACTIVE'
                           AND expires_at > ?
                           AND (max_sessions = 0 OR sessions_started < max_sessions)
                        """)) {
                    update.setString(1, tenantId.value());
                    update.setString(2, linkId.value());
                    update.setTimestamp(3, Timestamp.from(reservedAt));
                    if (update.executeUpdate() != 1)
                        throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Distribution link is no longer usable or its session quota is exhausted");
                }

                insertResponse(connection, grantId.value(), candidate);
                IdempotencyKeyDigestPort.KeyedDigest current = digests.get(0);
                insertReceipt(connection, tenantId.value(), grantId.value(), candidate.id().value(),
                        current, reservedAt);
                connection.commit();
                candidate.acknowledgePersisted(1);
                return new ReservationResult(candidate, true);
            } catch (RuntimeException | SQLException failure) {
                rollback(connection, failure);
                if (failure instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    // PostgreSQL aborts the transaction after a uniqueness violation. Resolve
                    // the committed winner on a fresh connection; never return our candidate.
                    try {
                        Optional<Response> committed = findCommittedReceipt(
                                tenantId.value(), grantId.value(), digests);
                        if (committed.isPresent())
                            return new ReservationResult(committed.get(), false);
                        if (findByGrantId(tenantId, grantId).isPresent())
                            throw new DomainException(ErrorCode.CONFLICT,
                                    "Respondent grant is already bound to a different session");
                    } catch (DomainException conflict) {
                        throw conflict;
                    } catch (SQLException recoveryFailure) {
                        failure.addSuppressed(recoveryFailure);
                    }
                }
                throw translate(failure);
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    @Override
    public Optional<Response> findByGrantId(TenantId tenantId, RespondentGrantId grantId) {
        String sql = """
                SELECT r.response_id, r.tenant_id, r.survey_id, r.published_version,
                       r.schema_fingerprint, r.respondent_id, r.attempt, r.status,
                       r.started_at, r.submitted_at, r.aggregate_version
                  FROM survey_response r
                 WHERE r.tenant_id = ? AND r.respondent_grant_id = ?
                """;
        return queryOne(sql, tenantId.value(), grantId.value());
    }

    @Override
    public Optional<Response> findById(TenantId tenantId, ResponseId responseId) {
        String sql = """
                SELECT r.response_id, r.tenant_id, r.survey_id, r.published_version,
                       r.schema_fingerprint, r.respondent_id, r.attempt, r.status,
                       r.started_at, r.submitted_at, r.aggregate_version
                  FROM survey_response r
                 WHERE r.tenant_id = ? AND r.response_id = ?
                """;
        return queryOne(sql, tenantId.value(), responseId.value());
    }

    private LinkRow lockLink(Connection c, String tenant, String linkId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT survey_id, published_version, schema_fingerprint, expires_at,
                       max_sessions, sessions_started, status
                  FROM survey_distribution_link
                 WHERE tenant_id = ? AND distribution_link_id = ?
                 FOR UPDATE
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, linkId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new DomainException(ErrorCode.NOT_FOUND, "Distribution link not found");
                return new LinkRow(rs.getString("survey_id"), rs.getInt("published_version"),
                        rs.getString("schema_fingerprint"), rs.getTimestamp("expires_at").toInstant(),
                        rs.getInt("max_sessions"), rs.getInt("sessions_started"), rs.getString("status"));
            }
        }
    }

    private GrantRow lockGrant(Connection c, String tenant, String grantId, String linkId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT survey_id, published_version, schema_fingerprint, expires_at, status,
                       distribution_link_id, scopes
                  FROM survey_respondent_grant
                 WHERE tenant_id = ? AND respondent_grant_id = ?
                 FOR UPDATE
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, grantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new DomainException(ErrorCode.NOT_FOUND, "Respondent grant not found");
                if (!linkId.equals(rs.getString("distribution_link_id")))
                    throw new DomainException(ErrorCode.FORBIDDEN, "Respondent grant is not bound to this distribution link");
                return new GrantRow(rs.getString("survey_id"), rs.getInt("published_version"),
                        rs.getString("schema_fingerprint"), rs.getTimestamp("expires_at").toInstant(),
                        rs.getString("status"), rs.getArray("scopes"));
            }
        }
    }

    private void validateReservation(LinkRow link, GrantRow grant, String tenant,
                                     Response candidate, Instant now) throws SQLException {
        if (!"ACTIVE".equals(link.status) || !now.isBefore(link.expiresAt))
            throw new DomainException(ErrorCode.INVALID_STATE, "Distribution link is revoked or expired");
        if (!"ACTIVE".equals(grant.status) || !now.isBefore(grant.expiresAt))
            throw new DomainException(ErrorCode.INVALID_STATE, "Respondent grant is revoked or expired");
        if (!candidate.tenantId().value().equals(tenant)
                || !candidate.surveyId().value().equals(grant.surveyId)
                || candidate.publishedVersion() != grant.publishedVersion
                || !candidate.schemaFingerprint().orElse("").equals(grant.schemaFingerprint)
                || !grant.surveyId.equals(link.surveyId)
                || grant.publishedVersion != link.publishedVersion
                || !grant.schemaFingerprint.equals(link.schemaFingerprint)
                || !grant.hasStartScope())
            throw new DomainException(ErrorCode.INVALID_STATE, "Grant, distribution link, and response publication bindings differ");
    }

    private Optional<Response> findCommittedReceipt(String tenant, String grantId,
                                                       List<IdempotencyKeyDigestPort.KeyedDigest> digests)
            throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return findReceipt(connection, tenant, grantId, digests);
        }
    }

    private Optional<Response> findReceipt(Connection c, String tenant, String grantId,
                                           List<IdempotencyKeyDigestPort.KeyedDigest> digests) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT r.response_id, r.tenant_id, r.survey_id, r.published_version,
                       r.schema_fingerprint, r.respondent_id, r.attempt, r.status,
                       r.started_at, r.submitted_at, r.aggregate_version
                  FROM survey_respondent_session_receipt receipt
                  JOIN survey_response r
                    ON r.tenant_id = receipt.tenant_id AND r.response_id = receipt.response_id
                 WHERE receipt.tenant_id = ? AND receipt.respondent_grant_id = ?
                   AND receipt.digest_key_version = ? AND receipt.idempotency_digest = ?
                """)) {
            for (IdempotencyKeyDigestPort.KeyedDigest digest : digests) {
                ps.setString(1, tenant);
                ps.setString(2, grantId);
                ps.setString(3, digest.keyVersion());
                ps.setBytes(4, digest.digest());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return Optional.of(mapResponse(rs));
                }
            }
            return Optional.empty();
        }
    }

    private void insertResponse(Connection c, String grantId, Response response) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO survey_response
                    (tenant_id, response_id, survey_id, respondent_grant_id, published_version,
                     schema_fingerprint, respondent_id, attempt, status, started_at, answers, aggregate_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'IN_PROGRESS', ?, '{}'::jsonb, 1)
                """)) {
            ps.setString(1, response.tenantId().value());
            ps.setString(2, response.id().value());
            ps.setString(3, response.surveyId().value());
            ps.setString(4, grantId);
            ps.setInt(5, response.publishedVersion());
            ps.setString(6, response.schemaFingerprint().orElseThrow());
            ps.setString(7, response.respondentId().orElse(null));
            ps.setInt(8, response.attempt());
            ps.setTimestamp(9, Timestamp.from(response.startedAt()));
            ps.executeUpdate();
        }
    }

    private void insertReceipt(Connection c, String tenant, String grantId, String responseId,
                               IdempotencyKeyDigestPort.KeyedDigest digest, Instant now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO survey_respondent_session_receipt
                    (tenant_id, respondent_grant_id, digest_key_version, idempotency_digest, response_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, grantId);
            ps.setString(3, digest.keyVersion());
            ps.setBytes(4, digest.digest());
            ps.setString(5, responseId);
            ps.setTimestamp(6, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private Optional<Response> queryOne(String sql, String tenant, String id) {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, tenant);
            ps.setString(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapResponse(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw persistenceFailure(e);
        }
    }

    private Response mapResponse(ResultSet rs) throws SQLException {
        Timestamp submitted = rs.getTimestamp("submitted_at");
        return Response.restoreSession(
                ResponseId.of(rs.getString("response_id")),
                TenantId.of(rs.getString("tenant_id")),
                SurveyId.of(rs.getString("survey_id")),
                rs.getString("respondent_id"),
                rs.getInt("attempt"),
                rs.getTimestamp("started_at").toInstant(),
                rs.getInt("published_version"),
                rs.getString("schema_fingerprint"),
                ResponseStatus.valueOf(rs.getString("status")),
                submitted == null ? null : submitted.toInstant(),
                rs.getLong("aggregate_version"));
    }

    private RuntimeException translate(Exception failure) {
        if (failure instanceof DomainException domain) return domain;
        if (failure instanceof SQLException sql && "23505".equals(sql.getSQLState()))
            return new DomainException(ErrorCode.CONFLICT, "Respondent session reservation conflicts with an existing grant binding");
        if (failure instanceof SQLException sql) return persistenceFailure(sql);
        return new IllegalStateException("Respondent session reservation failed", failure);
    }

    private RuntimeException persistenceFailure(SQLException e) {
        return new IllegalStateException("PostgreSQL respondent session persistence failed", e);
    }

    private void rollback(Connection c, Exception original) {
        try { c.rollback(); } catch (SQLException rollbackFailure) { original.addSuppressed(rollbackFailure); }
    }

    private record LinkRow(String surveyId, int publishedVersion, String schemaFingerprint,
                           Instant expiresAt, int maxSessions, int sessionsStarted, String status) {}
    private record GrantRow(String surveyId, int publishedVersion, String schemaFingerprint,
                            Instant expiresAt, String status, Array scopes) {
        boolean hasStartScope() throws SQLException {
            Object raw = scopes.getArray();
            if (raw instanceof String[] values) {
                for (String value : values) if ("START_SESSION".equals(value)) return true;
            }
            return false;
        }
    }
}
