# Respondent Access Contract

## Status

This document defines the security and application contract required before public respondent routes are implemented. It is a design/guardrail milestone, not an implementation claim. The current `ResponseUseCase` is tenant-context based and must not be called directly from an unauthenticated REST request.

## Security principals are deliberately separate

| Principal | Authority | Authentication |
|---|---|---|
| Tenant author | Create, edit, publish and manage surveys within one tenant | Numou Identity/Security authenticated identity; trusted `tenant_id` |
| Public survey link | Start a respondent session for one published survey/version under a link policy | Opaque, high-entropy link credential |
| Respondent session | Read and update one response, then submit it | Opaque, high-entropy session credential scoped to one response |

A public link is not a tenant identity. A respondent session token must never grant authoring, tenant administration, result browsing, export, or access to another response.

## Required token properties

- Generate secrets with a cryptographically secure random generator; use at least 256 bits of entropy.
- Return each raw secret only at issuance. Persist only a one-way cryptographic hash (SHA-256 or stronger) and a non-secret token identifier.
- Store explicit purpose, tenant ID, survey ID, published version/schema fingerprint, optional response ID, allowed scopes, issued-at, expiry, revoked-at, and optional usage limits.
- Compare token hashes in constant time where comparison is performed in application code.
- Revoke credentials independently: revoking a distribution link prevents new sessions; revoking a respondent session blocks that session without affecting other respondents.
- Never put bearer credentials in URLs, query strings, analytics events, logs, traces, or error messages. Send respondent session credentials in the Authorization header.
- Apply rate limits, abuse detection, request-size limits, and a configurable expiry policy at the public edge.
- Do not accept caller-supplied tenant IDs or actor IDs as authority.

A signed self-contained token alone is insufficient for the required immediate revocation and usage-limit behavior unless it is paired with a server-side revocation/usage store. The preferred baseline is opaque tokens with hashed-at-rest persistence.

## Proposed HTTP contract

These routes are targets only; do not expose them until the application ports and persistence are implemented.

| Method and route | Purpose | Credential |
|---|---|---|
| `POST /api/v1/survey-links` | Create a distribution link for a published survey and policy | Tenant author |
| `GET /api/v1/survey-links/{linkId}` | Read link metadata (never return the secret again) | Tenant author |
| `POST /api/v1/survey-links/{linkId}/revoke` | Revoke link and prevent new sessions | Tenant author |
| `POST /public/v1/links/{linkId}/sessions` | Validate link and start a response session | Link credential, preferably supplied in Authorization |
| `GET /public/v1/sessions/{sessionId}` | Read only the scoped respondent session | Respondent session |
| `PUT /public/v1/sessions/{sessionId}/answers/{questionId}` | Save or clear one answer | Respondent session |
| `POST /public/v1/sessions/{sessionId}/submission` | Submit once using an idempotency key | Respondent session |

The public link identifier and its secret must be separate values. The link identifier locates the link record; possession of the secret authorizes session creation. Do not use a guessable survey ID as a public credential.

## Application boundary required

Introduce explicit application ports (names are illustrative; settle them with the actual Numou Security/Identity contracts before implementation):

1. `DistributionLinkUseCase`: create, inspect, revoke, and resolve a distribution link.
2. `RespondentCredentialUseCase`: issue, validate, scope-check, expire, and revoke respondent credentials.
3. `PublicResponseUseCase`: start, read, save, and submit a response using a validated respondent principal, not a caller-built `TenantContext`.
4. Outbound persistence ports for link records, credential hashes, and idempotent submission receipts.

The adapter may translate a validated respondent principal into the minimum internal tenant context needed by existing domain services, but that translation must occur inside the application boundary after credential validation. The REST resource must not construct `TenantContext` from request fields or token claims it has not verified.

The current `ResponseUseCase` accepts `TenantContext` for every operation. It has no public-link resolution or respondent credential contract. The existing in-memory repository is demo/test infrastructure and is not suitable for production token persistence or cross-instance revocation.

## Correctness and persistence blockers

Before implementing the routes:

- Add a tenant-scoped distribution-link application model and durable repository contract.
- Bind every link to one survey ID and one immutable published version/schema fingerprint. The active `Response` aggregate currently does not expose a published-version binding; add it before production respondent collection.
- Ensure public link resolution can establish the owning tenant without accepting tenant identity from the caller. The current active response use case requires a `TenantContext`, and no verified anonymous lookup-by-link port exists.
- Ensure the respondent credential is bound to exactly one response after session creation; every read/write must verify response, survey, tenant, version, scope, expiry, and revocation.
- Add a durable unique idempotency record keyed by tenant + response + operation/idempotency key. A repeated submission must return the original result without publishing a second event.
- Persist response state, idempotency receipt, and outbox event atomically. The current in-memory event publisher is not a production outbox.
- Use optimistic concurrency or transactional locking for answer saves and concurrent submissions.
- Keep respondent-visible question/answer DTOs separate from authoring and results DTOs. Never return grading keys, hidden correct answers, or other respondents' data.
- Define anonymous vs identified respondent policy, consent/retention, deletion, and optional respondent re-entry behavior.

## Required tests

- Invalid, expired, revoked, malformed, and wrong-purpose link/session credentials are rejected.
- A link for survey A cannot start a session for survey B.
- A session token for response A cannot read, update, or submit response B, even within the same tenant.
- Cross-tenant access is rejected without revealing whether another tenant's response exists.
- Closed, archived, not-yet-open, and expired surveys cannot accept new sessions.
- A revoked link blocks new sessions but does not silently invalidate existing sessions unless its policy explicitly says so.
- Expired or revoked respondent sessions cannot read or mutate responses.
- Hidden/conditional questions and answer validation are enforced by the domain/application service.
- Concurrent answer updates are detected; no lost update is silently accepted.
- Replaying a submission with the same idempotency key returns the same outcome and emits one submission event.
- A different idempotency key cannot submit an already-submitted response again.
- Secrets never appear in logs, traces, URLs, exception bodies, or persisted plaintext.
- Integration tests prove that public routes do not require or inherit the tenant-authoring `SecurityIdentity`, and authoring routes reject public respondent credentials.

## Implementation order

1. Follow [Security Capability Integration](SECURITY-CAPABILITY-INTEGRATION.md): reuse Identity/Security for authenticated users and operators, and align the missing opaque capability-credential primitive with Numou Security. Do not build a second general-purpose token platform inside Survey.
2. Add Survey-specific distribution-link and respondent-principal application contracts behind provider-neutral ports.
3. Add durable storage and transactional outbox/idempotency support.
4. Bind responses to immutable published survey versions.
5. Implement public REST DTOs and routes with separate authentication handling.
6. Add abuse controls and security/integration tests.
7. Enable the routes only after durable adapters and the complete test suite are in place.

## Explicit non-goals

- No tenant authoring access from a public link.
- No general identity provider, OAuth server, or reusable token platform owned by Survey.
- No analytics, export, invitation messaging, or webhook behavior implied by these routes.
- No production readiness claim while persistence and outbox are in-memory.
