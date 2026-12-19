# Respondent Lifecycle Transaction Consistency

## Status and scope

This document defines the persistence contract for distribution-link and respondent-grant lifecycle changes that can race with respondent-session reservation. It does not claim that lifecycle writer adapters currently exist. The active PostgreSQL adapter currently contains the session-reservation repository; lifecycle write ports/adapters and runtime wiring remain future work.

The goal is a single serialization order for all operations that touch a distribution link and any of its grants. PostgreSQL row locks, not application-side read-then-write checks, establish the order.

## Canonical lock order

For every transaction that reads or mutates both a distribution link and one or more child grants:

1. Lock the tenant-scoped parent distribution-link row with `SELECT ... FOR UPDATE`.
2. Lock the relevant tenant-scoped grant row(s) with `SELECT ... FOR UPDATE`, ordered by `respondent_grant_id` when more than one is involved.
3. Revalidate tenant, parent-link binding, publication version, schema fingerprint, status, and expiry using one transaction timestamp.
4. Apply state changes and commit.

Never lock a grant and then attempt to lock its parent link. Never perform an unlocked pre-check and treat it as authorization for a later write.

Session reservation already follows parent-link then grant. Lifecycle writers must follow the same order. A grant-only revocation should still lock its parent link first, then the grant; otherwise it can deadlock with a transaction that has locked the link and is waiting for that grant.

## Operation contracts

### Revoke a distribution link

Within one database transaction:

- Lock the link row first.
- If absent or already revoked, apply the defined idempotent not-found/already-revoked result without changing child state.
- Lock all child grants in deterministic ID order.
- Mark the link revoked and set `revoked_at` once.
- Revoke active child grants and set their `revoked_at` in the same transaction; do not rewrite prior revocation timestamps.
- Commit the parent and child changes atomically.

The database status is the authoritative access gate. External credential revocation is a separate side effect and cannot be assumed atomic with PostgreSQL. Persist an outbox command in the same transaction (once an outbox capability is implemented), then revoke external credentials idempotently with retry. Until that exists, never report the external credential as revoked merely because the database transaction committed.

### Revoke a respondent grant

Within one database transaction:

- Lock the parent link first, then the target grant.
- Verify that the grant belongs to that link and tenant.
- Mark the grant revoked and set `revoked_at` once.
- Commit before attempting external credential revocation; use a durable outbox when available.

A reservation that obtains the parent lock first may commit before revocation. In that case the session start linearizes before the revocation. If revocation obtains the parent lock first, reservation waits and then observes the revoked state and fails. This is the intended deterministic race outcome.

### Expiry

Expiry is evaluated against a single trusted transaction timestamp at the point of reservation or lifecycle operation. Expiry does not require a background status update: an ACTIVE row whose `expires_at` is in the past is unusable. A cleanup job may later mark records expired only if it preserves the same parent-then-child lock order and does not treat cleanup as the authorization boundary.

Use strict `expires_at > transaction_timestamp` semantics consistently. Avoid mixing application clock checks and database clock checks within one transaction. The adapter should receive or obtain one authoritative timestamp and reuse it for all predicates in that transaction.

### Session reservation

Reservation retains the existing atomic contract:

- Lock parent link, then grant.
- Revalidate both statuses, expiry, scope, tenant and immutable publication binding.
- Check accepted idempotency digest versions.
- Enforce quota and insert response plus receipt in one transaction.
- On any failure, roll back quota and response changes.
- Resolve uniqueness races only by finding the exact committed receipt after rollback.

A previously committed session is not deleted or rewritten by later revocation. Revocation prevents new sessions and subsequent operations according to their own authorization checks; it does not silently erase response data.

## Credential and outbox boundary

Credential-provider calls must not be made while holding database row locks. The intended sequence is database state transition plus outbox record in one transaction, followed by asynchronous idempotent credential revocation. Retries must be safe. Do not store raw credentials or keyed digests in Survey.

If no outbox implementation is available, the database status remains the immediate authorization authority and the external credential cleanup is an explicitly tracked operational gap. Do not add a best-effort remote call inside the transaction and imply atomicity.

## Required concurrency tests before lifecycle runtime activation

Use PostgreSQL/Testcontainers, separate connections, barriers/latches, and bounded timeouts. Cover both lock acquisition orders for each race:

1. Reservation locks link first; link revocation waits; reservation commits; revocation then commits and prevents later starts.
2. Link revocation locks link first; reservation waits; reservation then rejects without response, receipt, or quota increment.
3. Reservation locks link first; grant revocation waits; reservation commits; grant revocation then commits.
4. Grant revocation locks link first; reservation waits; reservation rejects.
5. Two grant revocations under one link lock grants in deterministic order and do not deadlock.
6. Parent-link revocation atomically revokes all active child grants.
7. Grant-only revocation cannot deadlock with link revocation or reservation.
8. Expiry boundary behavior is deterministic at, before, and after the transaction timestamp.
9. Retry after a committed database revocation safely completes external credential revocation through the outbox.
10. Tenant-scoped operations cannot lock or mutate another tenant's link/grant.

Tests must assert final link/grant status, timestamps, session quota, response count, receipt count, and outbox delivery state. Add bounded deadlock/statement timeouts so a lock-order regression fails rather than hanging.

## Activation gate

Do not implement or enable lifecycle REST routes, public respondent routes, or PostgreSQL runtime selection until:

- lifecycle write ports and JDBC adapters implement this lock order;
- the PostgreSQL concurrency suite above runs successfully in CI;
- credential revocation is durably coordinated through an outbox or an explicitly accepted alternative;
- shared Numou Security credential/digest integration is available;
- full response aggregate persistence and respondent answer/submit authorization are complete.

Current state: contract documented; lifecycle writer implementation and race tests are not yet present.