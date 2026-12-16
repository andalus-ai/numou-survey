# Respondent Session Lifecycle

## M2.6 — Contract and domain binding
The respondent-session start command accepts only the presented capability and an idempotency key. It does not accept tenant ID, survey ID, response ID, respondent identity, or publication metadata from the caller.

Respondent-created responses use `Response.startForPublication`, which stores the exact positive published version and non-blank schema fingerprint. The legacy `Response.start` factory remains for existing authoring compatibility; legacy unbound responses are not valid for public respondent routes.

## M2.7 — Application orchestration
`RespondentSessionService` resolves the credential through `RespondentAccessUseCase`, requires an unexpired grant with `START_SESSION`, creates the response from the trusted resolved-grant context, and delegates the operation to `RespondentSessionRepository.reserve`.

The resolved grant contains tenant ID, distribution link ID, grant ID, survey ID, publication version, schema fingerprint, scopes, and expiry. These values must be loaded from the stored grant; they are never caller-controlled.

After reservation, the service verifies that the returned response matches the resolved grant's tenant, survey, publication version, and schema fingerprint.

## Atomic reservation contract
The repository must perform one transaction (or equivalent atomic compare-and-set) that:
- revalidates grant and parent-link active/revocation/expiry state;
- checks and increments the distribution link's session quota;
- enforces exactly one response binding per tenant + grant;
- stores the response and idempotency receipt;
- returns the original response for the same grant + idempotency key;
- rejects a different key after a grant is already bound;
- stores only a keyed digest of the idempotency key.

A read-then-save implementation is non-conforming. The transaction must close the race between credential resolution and reservation. Database uniqueness constraints and multi-instance concurrency tests are mandatory.

## Remaining work
- Shared Numou Security does not yet expose the complete opaque capability lifecycle. Do not substitute Identity principals or Vault.
- Credential resolution and parent-link revalidation still need a concrete application service and Security adapter.
- Durable PostgreSQL persistence, response ID generation adapter, and bootstrap wiring are not implemented.
- No respondent read/answer/submit use cases, submission receipt, transactional outbox, or public REST endpoints are implemented.
- No Maven build, tests, or CI were run for M2.7.

## Required tests before public routes
- Valid grant starts one response with exact immutable publication binding.
- Same grant + same idempotency key returns same response ID.
- Same grant + different key conflicts.
- Concurrent requests across instances cannot exceed one response per grant or link session quota.
- Expired/revoked grant or parent link cannot reserve a session.
- Cross-tenant or altered grant/link binding fails closed.
- Persistence rollback leaves no incremented quota, response, or idempotency receipt.
