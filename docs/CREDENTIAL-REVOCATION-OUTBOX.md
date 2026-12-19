# Credential Revocation Outbox

## Purpose and delivery guarantee

Respondent link/grant revocation commits its local state and opaque credential reference to the outbox in one PostgreSQL transaction. Dispatch is an at-least-once side effect after commit; it is not a distributed transaction. A worker must call the configured Numou Security credential provider and mark the row delivered only after that provider confirms revocation.

The provider's `revoke(reference, purpose)` operation must be idempotent. A worker can successfully revoke remotely and crash before its local acknowledgement; a later worker must be able to repeat the operation safely.

## Claim and fencing

- Claims use a single PostgreSQL transaction with `FOR UPDATE SKIP LOCKED`, bounded batch size, stable ordering, and a lease deadline.
- Each claim batch receives a fresh random lease token. Acknowledgement and failure updates require that exact token, preventing a stale worker from acknowledging a row after its lease has expired and another claim has taken ownership (including when a worker process identifier is reused).
- Expired leases are eligible for reclaim. Claim increments `attempt_count`; a crash therefore consumes an attempt and cannot leave the row permanently leased.
- The worker identifier is diagnostic ownership metadata, not the fencing token.

## Retry and terminal failure

- The application dispatcher computes capped exponential backoff from the claim attempt number.
- Failure clears the lease and records a bounded, sanitized error label. Exception messages are intentionally excluded because provider exceptions can contain sensitive payloads.
- At the configured maximum attempt count the adapter sets `failed_at`; terminal rows are excluded from future claims and require operator inspection/replay policy.
- Successful acknowledgement sets `delivered_at` and clears the lease and previous error.
- Delivery and terminal failure are mutually exclusive by database constraint.

## Security boundary

The dispatcher maps only `SURVEY_DISTRIBUTION_LINK` and `SURVEY_RESPONDENT_GRANT` to the corresponding `CredentialMaterialPort` purpose. It never reads or stores raw bearer credentials or keyed digests.

The active Numou Security repository was inspected: it does not yet expose a verified reusable capability-credential provider implementing purpose/resource-bound opaque credential issuance, lookup, and idempotent revocation. Consequently, this milestone supplies the dispatcher and provider port usage but does not claim a working Security adapter or external credential revocation in a deployed runtime. Do not wire a fake/local token store or use Vault recoverable secrets as a substitute.

## Operational integration still required

- Provide the real Numou Security adapter for `CredentialMaterialPort` and verify idempotent revoke semantics.
- Wire the dispatcher and PostgreSQL adapter in the Quarkus bootstrap with a unique worker identity, bounded batch size, lease duration, max attempts, and capped backoff.
- Add metrics for claim count, delivery latency, retries, expired-lease reclaim, terminal failures, and provider errors; alert on terminal rows and oldest pending age.
- Define a secured operator workflow for inspecting and replaying terminal rows without exposing credential material.
- Run Testcontainers tests and the full Maven reactor in CI before runtime enablement.
- Keep public respondent endpoints disabled until the shared Security credential primitive and complete respondent access path are verified.
