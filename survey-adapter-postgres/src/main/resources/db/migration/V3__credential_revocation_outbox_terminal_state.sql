-- M2.16: distinguish terminal poison records from retryable/leased records.
ALTER TABLE survey_credential_revocation_outbox
    ADD COLUMN failed_at timestamptz;

-- A per-claim fencing token prevents a stale worker from acknowledging a reclaimed lease.
ALTER TABLE survey_credential_revocation_outbox
    ADD COLUMN lease_token uuid;

ALTER TABLE survey_credential_revocation_outbox
    ADD CONSTRAINT chk_survey_credential_outbox_terminal_state
    CHECK (NOT (delivered_at IS NOT NULL AND failed_at IS NOT NULL));

DROP INDEX IF EXISTS idx_survey_credential_revocation_outbox_pending;

CREATE INDEX idx_survey_credential_revocation_outbox_pending
    ON survey_credential_revocation_outbox (available_at, created_at, outbox_id)
    WHERE delivered_at IS NULL AND failed_at IS NULL;
