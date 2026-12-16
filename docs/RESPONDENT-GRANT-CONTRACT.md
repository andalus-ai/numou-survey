# Respondent Grant Contract

## Purpose

A respondent grant is a short-lived, resource-bound capability derived from a distribution link. It is not a Numou Identity principal, tenant membership, authoring role, or general API token.

The domain and application contracts in this milestone are provider-neutral. The credential implementation must be supplied by the Numou Security capability integration or a compatible adapter.

## Binding and authorization

Each grant is pinned to:
- one parent distribution link;
- the tenant and survey recorded on that link;
- the exact published survey version and schema fingerprint;
- an explicit, non-empty set of respondent scopes;
- one opaque credential reference;
- an expiry no later than the parent link expiry.

The respondent must never provide tenant ID, survey ID, publication version, response ID, or scopes as trusted authority. Resolve the presented credential to its opaque reference, load the grant, and derive all resource context from persisted records.

The resolver must also load the parent distribution link using the tenant and link identifiers stored on the grant. A revoked, expired, or otherwise unusable parent link invalidates the derived grant even if the grant record itself remains active. Link revocation must revoke or invalidate all child grants; the durable adapter must make that effective across application instances.

## Scope semantics

- `START_SESSION`: start one respondent session through the respondent-session use case.
- `READ_SESSION`: read only the session associated with this grant.
- `WRITE_ANSWERS`: write answers only to that same session.
- `SUBMIT_RESPONSE`: submit only that same response.

Scopes are not implied by one another. In particular, start-session permission does not imply result access, and no scope grants tenant administration or survey authoring.

The current grant model is not yet bound to a `ResponseId`. The session milestone must bind the grant to exactly one response/session before enabling read, answer, or submit operations. It must not allow a grant to enumerate or switch between respondent sessions.

## Credential adapter requirements

`CredentialMaterialPort` is the boundary to the Numou Security capability primitive:
- generate a cryptographically secure, high-entropy opaque secret;
- return the secret exactly once for delivery and never persist or log it;
- persist a versioned keyed digest (for example HMAC) with purpose and resource binding;
- resolve a presented secret to a non-secret credential reference using constant-time comparison where applicable;
- support expiry, revocation, key rotation, rate limits, and audit metadata;
- use purpose `SURVEY_RESPONDENT_GRANT` to prevent cross-protocol token substitution.

Survey application code must not implement its own digest algorithm or use the Vault recoverable-secret API as a token lookup database.

## Application port and transaction requirements

`RespondentAccessUseCase` defines tenant-authorized grant issuance/revocation and public credential resolution. The public resolver has no tenant argument: tenant ownership comes from the stored grant and parent link.

Issuance must be failure-safe. If credential issuance succeeds but grant persistence fails, the credential must be revoked/invalidated as compensation. Prefer an outbox or durable workflow when the security store and Survey database cannot participate in one transaction.

Repository implementations must enforce unique credential references and tenant-scoped authoring reads. Public resolution must not reveal whether an unknown credential belongs to a particular tenant.

A future session-start transaction must atomically reserve the distribution link's usage allowance and create exactly one response/session. A read-then-increment sequence is not safe under concurrent requests.

## Deferred before public endpoints

- Concrete Security adapter and shared capability API confirmation.
- Durable repositories, rehydration, unique constraints, and cross-instance revocation.
- Session creation and binding a grant to exactly one response.
- Immutable publication snapshot/fingerprint production.
- Response version binding, idempotent submission receipt, and transactional outbox.
- Rate limiting, abuse controls, audit events, and integration tests.

No public REST endpoints should be enabled against the in-memory adapter or before these controls are implemented.
