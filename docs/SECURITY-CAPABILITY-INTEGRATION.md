# Security Capability Integration Decision

## Decision

Survey reuses Numou Identity and Security for authenticated tenant users and authorization. Survey owns the business meaning of distribution links and respondent-session grants. It must not implement a second general-purpose identity provider, OAuth server, or credential platform.

Public respondent routes remain disabled until a reusable opaque capability-credential primitive and durable Survey persistence are available.

## Confirmed repository inspection

### Numou Identity
Identity exposes authenticated user/service principal contracts. Use these for tenant authors and authenticated operators. Anonymous public-link holders are not Identity users and must not be assigned tenant memberships merely to answer a survey.

### Numou Security
The active Security SPI and application contracts inspected expose principal-oriented authentication and authorization. The credential type enum includes bearer token, API key, service token, and password. These contracts do not, by themselves, provide the anonymous resource-bound capability lifecycle Survey needs.

### Numou Security Vault
Vault stores encrypted, recoverable secrets with lifecycle, versioning, and audit. It is appropriate for key material and recoverable secrets, not as a bearer-token lookup database. Respondent bearer credentials require keyed-digest lookup, not recoverable ciphertext.

## Missing shared primitive

No active reusable API was found in the inspected Security reactor for all of:
- CSPRNG-generated opaque credentials with at least 256 bits of entropy;
- one-time raw-secret delivery with no raw-secret persistence;
- versioned keyed digest/HMAC lookup and key rotation;
- purpose/type separation and explicit resource binding;
- expiry, revocation, optional use limits, and audit;
- rate-limit/abuse integration.

Do not infer this capability from `CredentialType.BEARER_TOKEN` or Vault. A credential category is not a capability lifecycle.

## Ownership

| Concern | Owner |
|---|---|
| Human/service authentication | Numou Identity + Security |
| Tenant authoring authorization | Numou Security |
| Distribution-link and respondent-grant policy | Numou Survey |
| Opaque credential issuance, digest, lookup, rotation | Shared Security primitive, consumed through Survey port |
| Survey-specific grant/link persistence and lifecycle | Numou Survey |
| Response/session and answer validation | Numou Survey |
| Atomic session quota + response + idempotency receipt | Survey persistence transaction |

## Survey orchestration contract

M2.7 adds `RespondentSessionService`. It:
1. Resolves the presented credential through `RespondentAccessUseCase`.
2. Requires an unexpired grant with `START_SESSION`.
3. Creates a response using only tenant, survey, published version, and schema fingerprint from the resolved persisted grant.
4. Calls `RespondentSessionRepository.reserve` for atomic reservation and idempotent replay.
5. Verifies the returned response still matches the grant's tenant/survey/publication binding.

The resolved grant now includes trusted `TenantId`. This value must be populated from the persisted grant, never from request headers or caller-supplied fields.

The repository reservation must revalidate grant and parent-link status/expiry, enforce distribution-link session quota, and atomically persist the grant binding, response, and idempotency receipt. This closes the race between initial credential resolution and reservation.

## Explicit limitations

- No Security capability credential adapter exists yet.
- No respondent access service implementation currently guarantees credential lookup and parent-link revalidation.
- No PostgreSQL respondent-session repository, grant/link persistence, response ID generator adapter, or bootstrap wiring is implemented.
- No public respondent REST route is enabled.
- No production transaction, outbox, cross-instance concurrency proof, or Maven/CI validation is claimed.

## Required next sequence

1. Agree and implement the shared opaque capability primitive in Numou Security.
2. Implement Survey credential adapter and respondent access service.
3. Implement PostgreSQL grant/link/session persistence with atomic reservation and keyed idempotency digest.
4. Add response/session read, answer, and submission use cases with idempotent submission receipt and transactional outbox.
5. Add abuse controls, audit, privacy and integration tests.
6. Enable public routes only after all controls pass.
