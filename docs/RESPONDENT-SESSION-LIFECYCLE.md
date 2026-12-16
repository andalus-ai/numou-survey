# M2.6 — Respondent session lifecycle

## Scope
This milestone defines the safe application boundary and domain invariant for creating a respondent response from a validated grant. It deliberately does not expose public HTTP routes or claim a production implementation.

## Immutable publication binding
Respondent-created responses must be created with `Response.startForPublication`. The response stores the exact positive published version and non-blank schema fingerprint copied from the validated grant. These values are immutable for the response lifetime. The old `Response.start` factory remains temporarily for compatibility with existing tenant-authoring flows; those legacy responses are explicitly unbound and must not be used by public respondent routes.

A future publication snapshot provider must guarantee that the version and fingerprint identify the canonical immutable schema, not a mutable current survey draft.

## Session creation contract
`RespondentSessionUseCase.start` accepts only the presented capability and an idempotency key. It does not accept tenant ID, survey ID, response ID, respondent identity, or publication metadata from the caller. The implementation must:
1. Resolve the credential through `RespondentAccessUseCase`, re-check the parent distribution link, and require `START_SESSION`.
2. Reject expired/revoked grants and expired/revoked parent links.
3. Derive tenant, survey, publication version, and schema fingerprint solely from the resolved persisted grant.
4. Create a response with the immutable publication binding.
5. Atomically reserve exactly one response for the grant via `RespondentSessionRepository`.
6. Return the original response for an identical idempotent retry. Reject a different idempotency key after the grant has been bound.
7. Scope every subsequent lookup by the tenant derived from the grant and the response ID bound to that grant.

## Persistence contract
The repository operation is intentionally stronger than ordinary `ResponseRepository.save`: it must enforce unique grant binding and idempotency in one transaction or equivalent compare-and-set operation. Suggested relational constraints are unique `respondent_session.grant_id` and unique `(grant_id, idempotency_key_digest)`. Store a keyed digest rather than a raw idempotency key if persisted; key management belongs to the shared security/secret-management boundary.

The in-memory adapter is not evidence of cross-process atomicity. Production adapters must test concurrent starts from multiple application instances and transaction rollback.

## Explicit non-goals / remaining work
- No application service is wired yet: the shared Security capability contract and canonical publication snapshot provider remain prerequisites.
- No respondent REST endpoint is enabled.
- No session read/write/submit operations are exposed through a respondent-scoped application service yet.
- No durable persistence, grant-to-session unique constraint, transaction, or outbox is implemented by this contract-only milestone.
- Existing `ResponseUseCase` remains tenant-context-based and must not be reused for anonymous respondent traffic.
- Submission receipts, transactional outbox, rate limiting, audit, and cross-instance revocation remain required before public collection.

## Required tests for the durable implementation
- First start creates one response pinned to the grant's tenant/survey/version/fingerprint.
- Same grant + same idempotency key returns the same response ID.
- Same grant + different key conflicts.
- Concurrent requests across instances cannot create two responses for one grant.
- Expired/revoked grant or parent link cannot create a session.
- A caller cannot select another tenant, survey, publication, or response by request fields.
- Response copies and persistence rehydration preserve publication binding.
