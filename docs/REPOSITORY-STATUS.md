# Repository Status — Numou Survey

Reviewed against the Quarkus 4 foundation and respondent-access milestones through M2.6.

## Confirmed repository facts
- The active root reactor lists six modules: domain, application, memory adapter, REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories exist but are not listed in the active reactor; those directories retain legacy `io.surveyhub` packages and coordinates.
- The active application/domain packages use `tech.kayys.numou.survey`.
- Quarkus 4 bootstrap uses `quarkus-rest-jackson`; the REST adapter does not carry its own Jackson databind dependency.
- Tenant administration exists as an application port, but REST exposure still needs a separately defined operator authentication/authorization policy.

## Foundation and REST milestones
- Added repository agent rules, architecture boundaries, capability matrix, and Quarkus 4 migration checklist.
- Declared Quarkus 4.0.1 platform BOM and plugin management in the root POM; Java compiler release is 21.
- Added REST API migration documentation and contract-first REST guardrails.
- Added a typed REST authoring boundary backed by active authoring/lifecycle use cases and a trusted tenant context bridge.

## M2.2 — Respondent access contract
- Defined separate tenant-author, public-link, and respondent-session principals.
- Documented target routes and required scope, expiry, revocation, privacy, and idempotency behavior.
- The existing tenant-context-based `ResponseUseCase` cannot safely serve anonymous respondent requests.

## M2.3 — Identity/Security integration decision
- PR #7 remains a separate draft; it is not included in the M2.4/M2.5 implementation branches.
- The inspected Identity/Security principal APIs are appropriate for authenticated tenant authors/operators, not anonymous resource-scoped respondent grants.
- The inspected shared contracts did not expose the complete opaque capability lifecycle. Survey must not create a competing generic token platform or use Vault as a bearer-token digest database.

## M2.4 — Distribution-link domain
- Added `DistributionLinkId`, `DistributionLinkStatus`, and `DistributionLink`.
- A link is pinned to one tenant, survey, published version, schema fingerprint, and non-secret credential reference.
- Added expiry, revocation, session-limit, and copy-isolation tests.
- Added `docs/DISTRIBUTION-LINK-DOMAIN.md` and distribution-link guardrails.

## M2.5 — Respondent grant contract
- Added `RespondentGrantId`, `RespondentGrantScope`, `RespondentGrantStatus`, and `RespondentGrant`.
- Grants inherit the parent link's tenant/survey/publication binding, have explicit scopes, and cannot outlive the parent link.
- Added inbound `RespondentAccessUseCase` and outbound `DistributionLinkRepository`, `RespondentGrantRepository`, and `CredentialMaterialPort` contracts.
- Credential issuance, digest lookup, and revocation are delegated to a replaceable Numou Security adapter; no local token algorithm was added.
- Added domain tests and `docs/RESPONDENT-GRANT-CONTRACT.md`.
- No application service, persistence implementation, Security adapter, or public REST endpoint is implemented yet.

## M2.6 — Respondent session lifecycle contract
- Added `RespondentSessionUseCase` with a narrow start command accepting only the presented capability and an idempotency key; callers cannot supply tenant, survey, response, respondent, or publication identifiers.
- Added `RespondentSessionRepository` contract requiring atomic one-response-per-grant reservation and idempotent replay; read-then-save implementations are explicitly non-conforming.
- Extended `Response` with immutable publication version and schema fingerprint fields plus `startForPublication`; retained the legacy factory for existing authoring compatibility.
- Added `docs/RESPONDENT-SESSION-LIFECYCLE.md` and updated agent guardrails.
- This is a contract/domain milestone only: no application service, durable repository, transaction, Security adapter, or public REST endpoint is implemented. No Maven build/tests or CI were run.

## Remaining blockers before public collection
- The deployment must configure a trusted authentication mechanism/identity augmentor that supplies `tenant_id` for authoring.
- Confirm and implement the shared Numou Security capability-credential API/adapter.
- Add persistence rehydration, tenant-scoped repositories, unique credential-reference constraints, and cross-instance revocation.
- Credential resolution must re-check the parent distribution link; revoked/expired links invalidate child grants.
- Implement respondent session creation and bind each grant to exactly one response/session.
- Add a canonical immutable publication snapshot and schema fingerprint provider.
- Add atomic session-limit reservation, response publication-version binding, idempotent submission receipts, and transactional outbox.
- Add rate limiting, abuse controls, audit events, and integration tests.
- Results, analytics, webhooks, and operator tenant administration remain unexposed pending complete contracts and authorization policies.
- Maven build/tests and CI have not been executed from the GitHub connector environment.

## M2.3 security capability integration
- Inspected `numou-identity` and `numou-security` application/SPI/domain contracts.
- Reuse Identity `CurrentPrincipalPort` and Security authentication/authorization for authenticated tenant actors.
- Do not represent anonymous respondents as Identity users or tenant-member Security principals.
- Do not use Security Vault as the respondent token store: Vault retains encrypted recoverable secrets, while respondent credentials require keyed digests and scoped lookup.
- Added `docs/SECURITY-CAPABILITY-INTEGRATION.md` with ownership boundaries, the missing shared opaque-capability primitive, Survey ports, version binding, idempotency/outbox, and security test requirements.
- No respondent routes or token implementation enabled.

## Next implementation step
Implement the respondent access application service and persistence/security adapters only after confirming the shared Security capability contract. In the same vertical increment, bind a respondent grant to one response/session and add transaction-safe session creation. Keep public REST routes disabled until durable revocation, rate limiting, and idempotent submission are verified.
Implement the respondent-grant/session application contract and bind each response to the exact immutable publication snapshot. Then add durable persistence and atomic usage reservation before exposing public REST routes. Do not enable public endpoints against the in-memory adapter.
Align a reusable opaque capability-credential primitive with Numou Security, then add Survey-specific distribution-link/respondent-grant ports, durable persistence, response version binding, and transactional submission idempotency/outbox. Do not expose public respondent routes before those controls and integration tests exist.
