# Security Capability Integration Decision

## Decision

Survey will reuse Numou Identity and Security for authenticated tenant users and authorization. Survey will own the business meaning of distribution links and respondent-session grants. It will not implement a second general-purpose identity provider, OAuth server, or credential platform.

The current shared contracts do not yet provide the full anonymous, resource-scoped credential lifecycle required by public survey links. Until that gap is filled, public respondent routes remain disabled.

## Repository contracts inspected

### Numou Identity

The current Identity application exposes `CurrentPrincipalPort.current()`, returning an authenticated Identity `Principal`. The OIDC adapter checks that the token subject matches the Quarkus `SecurityIdentity` principal and validates required user/service identity claims.

**Use it for:** tenant-authoring users and authenticated operators, through the host's trusted request identity integration.

**Do not use it for:** anonymous public-link holders. An anonymous respondent is not necessarily a registered user, has no reason to hold a tenant membership, and should not receive an Identity user/service principal merely to answer a survey.

### Numou Security

The current Security SPI exposes `AuthenticationPort.authenticate(AuthenticationRequest)`, with credential types including bearer token, API key, service token and password. Successful authentication returns a Security `Principal` with tenant memberships. The Security application also has a verified `SecurityContext` and authorization services for principal/tenant/resource/action checks.

**Use it for:** authentication and authorization of tenant-scoped human and service principals, plus role/resource authorization for authoring, administration, and results access.

**Do not treat it as a complete respondent-link service yet:** the inspected contracts do not expose issuance, one-time secret delivery, hash-at-rest lookup, link-to-response binding, expiry/revocation lifecycle, or anonymous capability principals. The existing principal model is membership-oriented, not a minimal public capability grant.

### Numou Security Vault

The Vault application manages tenant-scoped encrypted secrets with versioning, expiry, rotation, revocation and audit. It stores encrypted recoverable secret material.

**Do not use it as the respondent-token database:** respondent bearer secrets should be irreversibly hashed for lookup, not encrypted for later reveal. Vault remains appropriate for encryption keys or other recoverable secrets, not public token verification records.

## Ownership matrix

| Concern | Owner | Contract |
|---|---|---|
| Human/service authentication | Numou Security + Identity | Existing AuthenticationPort / CurrentPrincipalPort and verified principal |
| Tenant membership and authoring authorization | Numou Security | SecurityContext, tenant membership and resource authorization |
| Survey distribution-link policy | Numou Survey | Survey-specific use case and domain rules |
| Respondent access grant scope | Numou Survey | Survey ID + immutable published version + response ID + allowed operations |
| Raw secret generation and one-time delivery | Shared security primitive, invoked by Survey | CSPRNG-backed generator port; raw value returned once only |
| Credential hash and lookup | Shared security primitive or dedicated adapter | Versioned keyed digest/HMAC port and tenant-scoped repository |
| Respondent credential expiry/revocation | Survey application policy + durable repository | Revocation and expiry checked on every request |
| Response ownership and answer validation | Numou Survey | Response domain/application boundary |
| Durable response + idempotency + outbox transaction | Survey persistence adapter | Same database transaction |

## Respondent credential contract

The future credential is a bearer capability, not an Identity user and not a tenant member. Its authorization is limited to one survey distribution link or one response session.

A validated respondent principal should be a small Survey application value, not the general Identity `Principal` or Security `Principal`. It should carry only:
- opaque credential ID;
- tenant ID resolved from the persisted distribution link/session record;
- survey ID and immutable published version;
- optional response ID (required for a session credential);
- exact allowed operations/scopes;
- expiry and revocation state;
- credential kind (distribution link or respondent session).

Never construct this value directly from unverified request claims. Resolve it from the stored digest record after credential verification. Do not accept tenant ID, survey ID, response ID, scopes, or expiry from caller-controlled request fields as authority.

## Required shared security primitive

Before production respondent routes are enabled, agree a reusable Numou Security contract for opaque capability credentials, or implement the equivalent behind Survey-owned outbound ports while keeping the implementation replaceable. The preferred shared contract should support:

1. CSPRNG generation with at least 256 bits of entropy.
2. One-time return of the raw secret; no raw secret persistence.
3. Versioned keyed digest/HMAC for database lookup, with key rotation support and constant-time verification where applicable.
4. Purpose/type separation so a distribution-link token cannot be used as a respondent-session token.
5. Explicit resource binding and operation scopes.
6. Expiry, revocation, optional usage limits, and replay/idempotency hooks.
7. Tenant-scoped storage and audit metadata without secret values.
8. Rate-limit and abuse-control integration.

Do not use plain unsalted SHA-256 as the only defense for a database of bearer credentials. These secrets are high entropy, but a keyed digest makes database-only compromise less useful and supports controlled key rotation. The key must be held outside the token table (for example by the platform key-management boundary), and the digest version/key identifier must be persisted.

## Survey application boundaries

Survey should introduce its own ports only after the shared contract is agreed:

- `DistributionLinkUseCase`: create, inspect, disable/revoke, and resolve link policy.
- `RespondentSessionUseCase`: start, read, save answers, submit and revoke one response session.
- `DistributionLinkRepository`: tenant-scoped link metadata and credential digest lookup.
- `RespondentGrantRepository`: session credential digest, exact response scope, expiry/revocation and audit state.
- `CredentialMaterialPort`: delegate secure random generation and keyed digest to the shared security primitive.
- `SubmissionReceiptRepository`: durable idempotency receipt for repeated submissions.

The ports must not depend on Quarkus, REST, JWT classes, or a concrete Numou Security implementation. A Quarkus adapter may bridge verified authoring identity to the current Survey `TenantContext`; respondent requests must use the separate validated respondent grant.

## Version binding and response lifecycle

The current `Response` aggregate stores tenant and survey IDs but does not retain the survey's published version or schema fingerprint. Before issuing respondent sessions, add immutable `publishedVersion` and `schemaFingerprint` to each response. The distribution link must bind to the same values. A respondent must never silently move to a revised survey schema after starting.

The current `ResponseService.submit` transitions the response and publishes events, but a second submit is rejected as invalid state. Production submission needs a durable idempotency receipt and transactional outbox so a retry after a network timeout returns the original outcome without publishing a duplicate event.

## Security test contract

- Authenticated tenant authors use verified Identity/Security principals and cannot be impersonated by public link tokens.
- Anonymous respondents can access only public endpoints and only after a valid link/session capability is resolved.
- Link tokens cannot read or mutate response sessions.
- Session tokens cannot create other sessions, access results, edit survey definitions, or access another response.
- Credential kind, tenant, survey, version, response, scope, expiry and revocation are checked on every request.
- Cross-tenant and cross-response attempts return non-enumerating failures.
- Revocation is effective across application instances.
- Credential secrets never appear in logs, traces, URLs, exception messages, audit facts, or database plaintext.
- Same idempotency key returns the original submission result and emits exactly one domain/outbox event.
- Database, digest-key, policy, or revocation-store failures fail closed.

## Implementation sequence

1. Align the reusable opaque capability-credential contract with Numou Security; keep Vault for recoverable secrets only.
2. Add Survey's distribution-link and respondent-grant domain/application contracts.
3. Add a durable PostgreSQL adapter for links, digest records, revocation, idempotency receipts, and transactional outbox.
4. Bind every response to the immutable published version/schema fingerprint.
5. Add separate public REST authentication and DTOs.
6. Add integration tests and abuse controls before enabling public routes.

## Explicitly deferred

No respondent endpoint, token issuance endpoint, or in-memory token implementation is added by this decision. The design is not production-ready until durable persistence, key management, rate limiting, and integration tests are implemented.
