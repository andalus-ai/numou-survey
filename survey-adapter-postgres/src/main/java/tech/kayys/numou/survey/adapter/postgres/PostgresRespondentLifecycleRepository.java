package tech.kayys.numou.survey.adapter.postgres;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.application.port.out.RespondentLifecycleRepository;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.id.DistributionLinkId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;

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

/**
 * PostgreSQL lifecycle writer. All multi-row operations lock the parent link before
 * child grants and persist credential-revocation commands in the same transaction.
 */
public final class PostgresRespondentLifecycleRepository implements RespondentLifecycleRepository {
    private static final String LINK_CREDENTIAL_PURPOSE = "SURVEY_DISTRIBUTION_LINK";
    private static final String GRANT_CREDENTIAL_PURPOSE = "SURVEY_RESPONDENT_GRANT";

    private final DataSource dataSource;

    public PostgresRespondentLifecycleRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public int revokeDistributionLink(TenantId tenantId, DistributionLinkId linkId, Instant revokedAt) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(linkId, "linkId");
        Objects.requireNonNull(revokedAt, "revokedAt");

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                LinkRow link = lockLink(connection, tenantId.value(), linkId.value());
                if ("REVOKED".equals(link.status)) {
                    connection.commit();
                    return 0;
                }

                List<GrantRow> grants = lockChildGrants(connection, tenantId.value(), linkId.value());
                updateLinkRevoked(connection, tenantId.value(), linkId.value(), revokedAt);
                enqueueCredentialRevocation(connection, tenantId.value(), "DISTRIBUTION_LINK",
                        linkId.value(), link.credentialReference, LINK_CREDENTIAL_PURPOSE, revokedAt);

                int revoked = 0;
                for (GrantRow grant : grants) {
                    if (revokeGrantRow(connection, tenantId.value(), grant.id, revokedAt)) {
                        revoked++;
                        enqueueCredentialRevocation(connection, tenantId.value(), "RESPONDENT_GRANT",
                                grant.id, grant.credentialReference, GRANT_CREDENTIAL_PURPOSE, revokedAt);
                    }
                }
                connection.commit();
                return revoked;
            } catch (RuntimeException | SQLException failure) {
                rollback(connection, failure);
                throw translate(failure);
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    @Override
    public boolean revokeRespondentGrant(TenantId tenantId, DistributionLinkId linkId,
                                         RespondentGrantId grantId, Instant revokedAt) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(linkId, "linkId");
        Objects.requireNonNull(grantId, "grantId");
        Objects.requireNonNull(revokedAt, "revokedAt");

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                // Match the reservation and parent-revocation order: link, then grant.
                lockLink(connection, tenantId.value(), linkId.value());
                GrantRow grant = lockGrant(connection, tenantId.value(), linkId.value(), grantId.value());
                if ("REVOKED".equals(grant.status)) {
                    connection.commit();
                    return false;
                }
                boolean changed = revokeGrantRow(connection, tenantId.value(), grant.id, revokedAt);
                if (changed) {
                    enqueueCredentialRevocation(connection, tenantId.value(), "RESPONDENT_GRANT",
                            grant.id, grant.credentialReference, GRANT_CREDENTIAL_PURPOSE, revokedAt);
                }
                connection.commit();
                return changed;
            } catch (RuntimeException | SQLException failure) {
                rollback(connection, failure);
                throw translate(failure);
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    private LinkRow lockLink(Connection connection, String tenant, String linkId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT credential_reference, status
                  FROM survey_distribution_link
                 WHERE tenant_id = ? AND distribution_link_id = ?
                 FOR UPDATE
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, linkId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new DomainException(ErrorCode.NOT_FOUND, "Distribution link not found");
                return new LinkRow(rs.getString("credential_reference"), rs.getString("status"));
            }
        }
    }

    private List<GrantRow> lockChildGrants(Connection connection, String tenant, String linkId)
            throws SQLException {
        List<GrantRow> grants = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT respondent_grant_id, credential_reference, status
                  FROM survey_respondent_grant
                 WHERE tenant_id = ? AND distribution_link_id = ?
                 ORDER BY respondent_grant_id
                 FOR UPDATE
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, linkId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    grants.add(new GrantRow(rs.getString("respondent_grant_id"),
                            rs.getString("credential_reference"), rs.getString("status")));
                }
            }
        }
        return grants;
    }

    private GrantRow lockGrant(Connection connection, String tenant, String linkId, String grantId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT credential_reference, status
                  FROM survey_respondent_grant
                 WHERE tenant_id = ? AND distribution_link_id = ? AND respondent_grant_id = ?
                 FOR UPDATE
                """)) {
            ps.setString(1, tenant);
            ps.setString(2, linkId);
            ps.setString(3, grantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next())
                    throw new DomainException(ErrorCode.NOT_FOUND, "Respondent grant not found for distribution link");
                return new GrantRow(grantId, rs.getString("credential_reference"), rs.getString("status"));
            }
        }
    }

    private void updateLinkRevoked(Connection connection, String tenant, String linkId, Instant now)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE survey_distribution_link
                   SET status = 'REVOKED', revoked_at = ?, version = version + 1
                 WHERE tenant_id = ? AND distribution_link_id = ? AND status = 'ACTIVE'
                """)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setString(2, tenant);
            ps.setString(3, linkId);
            if (ps.executeUpdate() != 1)
                throw new DomainException(ErrorCode.CONFLICT, "Distribution link lifecycle state changed unexpectedly");
        }
    }

    private boolean revokeGrantRow(Connection connection, String tenant, String grantId, Instant now)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE survey_respondent_grant
                   SET status = 'REVOKED', revoked_at = ?, version = version + 1
                 WHERE tenant_id = ? AND respondent_grant_id = ? AND status = 'ACTIVE'
                """)) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setString(2, tenant);
            ps.setString(3, grantId);
            return ps.executeUpdate() == 1;
        }
    }

    private void enqueueCredentialRevocation(Connection connection, String tenant, String aggregateType,
                                             String aggregateId, String credentialReference,
                                             String credentialPurpose, Instant now) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO survey_credential_revocation_outbox
                    (outbox_id, tenant_id, aggregate_type, aggregate_id, credential_reference,
                     credential_purpose, created_at, available_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, aggregate_type, aggregate_id, credential_purpose) DO NOTHING
                """)) {
            ps.setObject(1, UUID.randomUUID());
            ps.setString(2, tenant);
            ps.setString(3, aggregateType);
            ps.setString(4, aggregateId);
            ps.setString(5, credentialReference);
            ps.setString(6, credentialPurpose);
            ps.setTimestamp(7, Timestamp.from(now));
            ps.setTimestamp(8, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private void rollback(Connection connection, Exception failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private RuntimeException translate(Exception failure) {
        if (failure instanceof DomainException domain) return domain;
        if (failure instanceof SQLException sql) return persistenceFailure(sql);
        return new IllegalStateException("Respondent lifecycle persistence failed", failure);
    }

    private RuntimeException persistenceFailure(SQLException failure) {
        return new IllegalStateException("PostgreSQL respondent lifecycle persistence failed", failure);
    }

    private record LinkRow(String credentialReference, String status) {}
    private record GrantRow(String id, String credentialReference, String status) {}
}
