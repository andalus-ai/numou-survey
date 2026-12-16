# Repository Status — REST adapter contract migration

Reviewed against the Quarkus 4 foundation and the REST authoring-boundary implementation branch.

## Confirmed repository facts
- The active root reactor lists six modules: domain, application, memory adapter, REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories exist but are not listed in the root reactor.
- The excluded security, presentation, and webhook adapters retain legacy `io.surveyhub` packages and coordinates.
- The active application/domain packages use `tech.kayys.numou.survey`.
- Active inbound application ports include survey authoring, lifecycle, response sessions/submission, result summaries, and tenant administration.
- The legacy REST adapter also referenced analytics, webhook, and presentation APIs that are not represented by active application ports.
- Quarkus 4 bootstrap uses `quarkus-rest-jackson`; the REST adapter should not carry its own Jackson databind dependency.
- Tenant administration exists as an application port, but its REST exposure still needs a separately defined operator authentication/authorization policy.

## Foundation milestone
- Added repository agent rules, architecture boundaries, capability matrix, and Quarkus 4 migration checklist.
- Declared Quarkus 4.0.1 platform BOM and plugin management in the root POM.
- Set Java compiler release to 21.
- Corrected bootstrap REST adapter indexing coordinates.

## Contract-definition milestone
- Added `docs/REST-API-MIGRATION.md` with active-port inventory, endpoint readiness, migration phases, and acceptance criteria.
- Updated `AGENTS.md` to require contract-first REST migration.

## M2.1 implementation branch
- Removed the incompatible legacy REST resource set from the active REST module.
- Added typed survey authoring/list/read and lifecycle endpoints backed by the active `SurveyAuthoringUseCase` and `SurveyLifecycleUseCase`.
- Added a stable HTTP mapper for survey domain exceptions.
- Added a request-scoped `TenantContext` producer that fails closed unless Quarkus `SecurityIdentity` supplies a trusted `tenant_id` attribute. No caller-controlled tenant header is used.
- Added the Quarkus security API to bootstrap.
- Removed a second CDI producer configuration that duplicated the repository, event, clock, and use-case beans already provided by the canonical `Wiring` composition root.
- Removed the Jackson 2 `jackson-databind` dependency from the REST adapter.

## Remaining blockers
- The deployment must configure a trusted authentication mechanism/identity augmentor that supplies `tenant_id`; this branch does not configure an OIDC issuer or mint identities.
- Respondent session endpoints are not yet exposed. They need a distinct public/scoped-token authentication path, not the tenant authoring identity bridge.
- Results, analytics, webhooks, and operator tenant administration remain unexposed pending complete transport contracts and authorization policies.
- REST and tenant-isolation integration tests still need to be added.
- No Maven build or CI run has been executed from this GitHub connector environment.

## M2.3 security capability integration
- Inspected `numou-identity` and `numou-security` application/SPI/domain contracts.
- Reuse Identity `CurrentPrincipalPort` and Security authentication/authorization for authenticated tenant actors.
- Do not represent anonymous respondents as Identity users or tenant-member Security principals.
- Do not use Security Vault as the respondent token store: Vault retains encrypted recoverable secrets, while respondent credentials require keyed digests and scoped lookup.
- Added `docs/SECURITY-CAPABILITY-INTEGRATION.md` with ownership boundaries, the missing shared opaque-capability primitive, Survey ports, version binding, idempotency/outbox, and security test requirements.
- No respondent routes or token implementation enabled.

## Next implementation step
Align a reusable opaque capability-credential primitive with Numou Security, then add Survey-specific distribution-link/respondent-grant ports, durable persistence, response version binding, and transactional submission idempotency/outbox. Do not expose public respondent routes before those controls and integration tests exist.
