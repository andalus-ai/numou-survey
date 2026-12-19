-- M2.15 durable credential-revocation outbox.
-- The outbox stores opaque credential references only; never raw credentials or digests.
CREATE TABLE survey_credential_revocation_outbox (
    outbox_id             uuid PRIMARY KEY,
    tenant_id             varchar(128) NOT NULL,
    aggregate_type        varchar(40) NOT NULL CHECK (aggregate_type IN ('DISTRIBUTION_LINK', 'RESPONDENT_GRANT')),
    aggregate_id          varchar(128) NOT NULL,
    credential_reference  varchar(256) NOT NULL,
    credential_purpose    varchar(80) NOT NULL,
    created_at            timestamptz NOT NULL,
    available_at          timestamptz NOT NULL,
    attempt_count         integer NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    lease_owner           varchar(128),
    lease_until           timestamptz,
    delivered_at          timestamptz,
    last_error            varchar(2000),
    UNIQUE (tenant_id, aggregate_type, aggregate_id, credential_purpose),
    CHECK ((lease_owner IS NULL) = (lease_until IS NULL))
);

CREATE INDEX idx_survey_credential_revocation_outbox_pending
    ON survey_credential_revocation_outbox (available_at, created_at)
    WHERE delivered_at IS NULL;
