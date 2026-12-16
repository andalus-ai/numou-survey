# Repository Status — Numou Survey

Reviewed against the Quarkus 4 foundation, REST authoring boundary, and M2.4 distribution-link domain branch.

## Confirmed repository facts
- The active root reactor lists six modules: domain, application, memory adapter, REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories exist but are not listed in the active reactor.
- The excluded security, presentation, and webhook adapters retain legacy `io.surveyhub` packages and coordinates.
- The active application/domain packages use `tech.kayys.numou.survey`.
- Active inbound application ports include survey authoring, lifecycle, response sessions/submission, result summaries, and tenant administration.
- Quarkus 4 bootstrap uses `quarkus-rest-jackson`; the REST adapter does not carry its own Jackson databind dependency.
- Tenant administration exists as an application port, but its REST exposure still needs a separately defined operator authentication/authorization policy.

## Foundation and contract milestones
- Added repository agent rules, architecture boundaries, capability matrix, and Quarkus 4 migration checklist.
- Declared Quarkus 4.0.1 platform BOM and plugin management in the root POM; Java compiler release is 21.
- Added REST API migration documentation and contract-first REST guardrails.
- Added a typed REST authoring boundary backed by active authoring/lifecycle use cases and a trusted tenant context bridge.

## M2.2 — Respondent access contract
- Defined separate tenant-author, public-link, and respondent-session principals.
- Documented target routes and required scope, expiry, revocation, privacy, and idempotency behavior.
- Recorded that the existing tenant-context-based `ResponseUseCase` cannot safely serve anonymous respondent requests.

## M2.3 — Identity/Security integration decision
- PR #7 remains a separate open draft and is not included in this branch.
- The inspected Identity/Security principal APIs are appropriate for authenticated tenant authors/operators, not anonymous resource-scoped respondent grants.
- The shared contracts inspected did not provide the complete opaque capability lifecycle. Survey must not create a competing generic token platform or use the Vault secret store as a bearer-token digest database.

## M2.4 — Distribution-link domain
- Added `DistributionLinkId`, `DistributionLinkStatus`, and the `DistributionLink` domain aggregate.
- A link is pinned to one tenant, survey, published version, schema fingerprint, and non-secret credential reference.
- Added expiry, revocation, session-limit, and copy-isolation unit tests.
- Added `docs/DISTRIBUTION-LINK-DOMAIN.md` and updated `AGENTS.md` with domain/security guardrails.
- No public REST routes, credential issuance adapter, durable repository, atomic usage reservation, publication fingerprint generator, or respondent-session grant are implemented yet.

## Remaining blockers
- The deployment must configure a trusted authentication mechanism/identity augmentor that supplies `tenant_id`; the REST authoring boundary does not configure an OIDC issuer or mint identities.
- Respondent collection needs a distinct capability-authentication path and public application use cases.
- The current `Survey` aggregate does not expose a canonical immutable publication snapshot/fingerprint generator.
- Production storage must support tenant-scoped lookup, atomic session-limit reservation, cross-instance revocation, and optimistic concurrency.
- Response version binding, durable submission idempotency receipts, and transactional outbox are still required.
- Results, analytics, webhooks, and operator tenant administration remain unexposed pending complete transport contracts and authorization policies.
- Maven build/tests and CI have not been executed from the GitHub connector environment.

## M2.3 security capability integration
- Inspected `numou-identity` and `numou-security` application/SPI/domain contracts.
- Reuse Identity `CurrentPrincipalPort` and Security authentication/authorization for authenticated tenant actors.
- Do not represent anonymous respondents as Identity users or tenant-member Security principals.
- Do not use Security Vault as the respondent token store: Vault retains encrypted recoverable secrets, while respondent credentials require keyed digests and scoped lookup.
- Added `docs/SECURITY-CAPABILITY-INTEGRATION.md` with ownership boundaries, the missing shared opaque-capability primitive, Survey ports, version binding, idempotency/outbox, and security test requirements.
- No respondent routes or token implementation enabled.

## Next implementation step
Implement the respondent-grant/session application contract and bind each response to the exact immutable publication snapshot. Then add durable persistence and atomic usage reservation before exposing public REST routes. Do not enable public endpoints against the in-memory adapter.
Align a reusable opaque capability-credential primitive with Numou Security, then add Survey-specific distribution-link/respondent-grant ports, durable persistence, response version binding, and transactional submission idempotency/outbox. Do not expose public respondent routes before those controls and integration tests exist.
