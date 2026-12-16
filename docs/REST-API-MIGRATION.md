# REST Adapter Contract Migration

## Status

The REST adapter is being migrated against the active application ports. The Quarkus 4 baseline is established, but the service is not production-ready until trusted identity configuration, durable persistence, and integration tests are complete.

## Confirmed current state

- The Maven reactor includes `survey-adapter-rest`.
- The former REST sources were under `io.surveyhub.adapter.rest` and depended on stale domain/application APIs.
- Active domain/application packages use `tech.kayys.numou.survey`.
- Active application ports include survey authoring, lifecycle, response sessions/submission, results summaries, and tenant administration.
- No active analytics or webhook application port was found in the inspected application API.
- Tenant administration does exist as an application port; REST exposure is deferred until a dedicated operator authentication and authorization policy is defined.
- Quarkus 4 uses Jackson 3. JSON provider ownership belongs in the bootstrap runtime via `quarkus-rest-jackson`; the REST adapter itself does not need Jackson databind as a compile dependency.

## M2.1 — Implemented REST surface

The implementation branch now provides:

- `POST /api/v1/surveys` — create a survey.
- `GET /api/v1/surveys` — list surveys, optionally filtered by status.
- `GET /api/v1/surveys/{surveyId}` — retrieve a survey summary.
- `GET /api/v1/surveys/{surveyId}/readiness` — check publish readiness.
- `POST /api/v1/surveys/{surveyId}/publish` — publish a draft.
- `POST /api/v1/surveys/{surveyId}/close` — close a published survey.
- `POST /api/v1/surveys/{surveyId}/archive` — archive a closed survey.
- `POST /api/v1/surveys/{surveyId}/revise` — create a new draft revision.

These endpoints use typed transport records and active authoring/lifecycle use cases. Domain aggregates are mapped into a small REST response record rather than returned directly.

## Tenant context and authentication boundary

- Bootstrap provides a request-scoped `TenantContext` from Quarkus `SecurityIdentity`.
- It requires a trusted `tenant_id` identity attribute and derives actor ID from the authenticated principal.
- Missing, anonymous, or malformed tenant identity fails closed.
- A request header or body field supplied by the caller is never treated as tenant authority.
- A real Numou Identity/Security integration must populate this attribute before authoring endpoints can be used in a deployment. This branch does not invent OIDC issuer settings or bypass authentication.

## Deferred endpoint groups

| Group | Active application port | REST status |
|---|---|---|
| Respondent sessions/submission | `ResponseUseCase` | Deferred until scoped public/respondent credentials are implemented |
| Results summary | `ResultsUseCase` | Deferred to a separate authorized results endpoint milestone |
| Tenant administration | `TenantAdminUseCase` | Deferred pending operator authN/authZ policy |
| Analytics | No active analytics port verified | Deferred |
| Webhooks | No active webhook port verified | Deferred |

Public respondent access must not reuse the tenant-authoring identity bridge. Use scoped, expiring, revocable respondent credentials with survey/response binding.

## M2.2 — Respondent access contract

The security and application contract is documented in [Respondent Access](RESPONDENT-ACCESS.md). This is a design milestone only. No respondent endpoint is enabled yet.

Repository inspection found blockers that make a safe route implementation premature:

- The active `ResponseUseCase` requires a tenant `TenantContext` for start/read/save/submit; no verified public-link-to-tenant resolution port exists.
- There is no active distribution-link or respondent-credential application contract.
- The current `Response` aggregate does not retain an immutable published survey version/schema fingerprint.
- Submission currently rejects a second submit instead of returning an idempotent prior outcome; the in-memory event publisher is not a transactional outbox.
- The current in-memory adapters cannot provide durable token revocation or cross-instance session state.

M2.3 now records the exact integration decision in [Security Capability Integration](SECURITY-CAPABILITY-INTEGRATION.md): Identity/Security principals and authorization are reused for authenticated tenant actors; anonymous respondents remain scoped Survey capability grants. The inspected shared APIs do not yet provide opaque capability-token issuance, digest lookup, expiry/revocation, and anonymous grant scope. Vault is encrypted-secret storage, not the token digest store. Next implementation must align a reusable security primitive, then add Survey-specific ports and durable persistence/outbox support.

## Acceptance criteria

- No `io.surveyhub` reference remains in active REST sources or active REST dependencies.
- No Jackson 2 databind dependency remains on the Quarkus 4 runtime path.
- REST resources depend only on active application ports and transport DTOs.
- Tenant authoring context comes from trusted identity claims/attributes.
- Respondent routes use a distinct scoped-token boundary.
- Unsupported analytics, webhook, and operator routes are not exposed without application contracts and authorization.
- REST integration and tenant-isolation tests pass.
- The full Maven reactor builds successfully on Java 21 with the pinned Quarkus 4 BOM.
