# Distribution Link Domain

## Scope

M2.4 introduces the Survey-owned domain representation for a public distribution link. It does not enable public HTTP routes, issue bearer credentials, or claim production persistence.

A distribution link grants a narrowly scoped ability to begin respondent sessions for exactly one tenant, survey, and immutable publication. It is not a tenant identity and cannot be used for authoring or result access.

## Domain invariants

- Every link belongs to one `TenantId` and one `SurveyId`.
- The target is pinned to a positive published survey version and a schema fingerprint. A later survey revision must not retarget an existing link.
- The aggregate stores only a non-secret credential reference. Raw credentials and keyed digests belong behind the credential/security adapter boundary.
- Expiry must be after creation. A zero session limit means unlimited; positive limits are enforced by the aggregate.
- Revocation is terminal and idempotent. An expired or revoked link cannot start a new session.
- `recordSessionStarted` is called only after the credential has been validated and the session-start operation has been authorized. Concurrent usage-limit enforcement still requires an atomic repository operation/transaction.

## Application and adapter responsibilities

The next application-port increment should expose tenant-authorized create, inspect, and revoke operations plus a public resolution operation that does not accept a caller-provided tenant ID. A validated link credential must resolve to the stored link and establish tenant ownership from that record.

The credential adapter must integrate with the Numou Security capability primitive when available. Until that contract exists, do not ship an in-house generic token platform. A Survey-specific adapter must support high-entropy issuance, one-time secret delivery, versioned keyed digest lookup, purpose/resource binding, expiry, revocation, and rate-limit integration.

The durable repository must support tenant-scoped authoring lookups and atomic session reservation. A read-then-increment implementation is unsafe under concurrent requests. Production deployment also requires durable cross-instance revocation and transactional response/outbox/idempotency behavior.

## Explicitly deferred

- Respondent grant/session aggregate and credential lifecycle.
- Public REST resources and authentication filters.
- Persistence adapter and database schema.
- Atomic usage reservation, outbox, and submission idempotency.
- Published schema fingerprint generation and immutable publication snapshot storage.

These are follow-on milestones; the current `Survey` aggregate does not yet expose a canonical publication snapshot/fingerprint generator. The fingerprint supplied to `DistributionLink.create` must therefore come from a trusted publication snapshot provider, never from a respondent request.

## Validation

Unit tests cover publication binding, expiry, revocation, usage limits, and copy isolation. Maven execution and CI evidence must be recorded separately; repository edits through the GitHub connector do not execute the test suite.
