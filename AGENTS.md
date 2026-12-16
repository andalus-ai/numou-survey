# AGENTS.md — Numou Survey

## Mission
Build Numou Survey as a reusable, tenant-aware survey and assessment capability. It must work as a standalone service and as an independently composable Numou capability.

## Required workflow
1. Inspect the current module, callers, tests, and relevant Numou contracts before changing code.
2. Reuse Numou Foundation, Identity, Security, Document, History, Messaging, Workflow, and Analytics contracts where appropriate. Do not recreate shared capabilities.
3. Preserve domain/application boundaries. Domain and application modules must not depend on Quarkus, REST, Jackson, persistence vendors, or transport APIs.
4. Keep changes cohesive: one milestone per PR; avoid unrelated refactors.
5. Add tests for behavior, tenant isolation, lifecycle transitions, idempotency, and failure paths.
6. Run narrow module tests, then the full reactor and integration tests. Record exact commands and results; never claim a build passed unless executed.
7. Update capability and architecture docs when ownership or public contracts change.
8. For REST changes, follow [REST API migration](docs/REST-API-MIGRATION.md). Verify that every endpoint is backed by an active application port before exposing it.

## Architecture rules
- Domain owns survey definitions, question semantics, response invariants, and assessment rules.
- Application owns use cases, orchestration, ports, authorization decisions that are domain-specific, and transaction boundaries.
- Adapters implement ports. Quarkus belongs in bootstrap/composition and Quarkus-specific adapters only.
- External integrations use versioned contracts and application ports. Do not create direct dependencies on CRM, Workforce, or other verticals.
- Tenant identity must come from trusted authenticated context. A caller-controlled tenant header is not an authorization boundary.
- Every persisted lookup, uniqueness constraint, cache key, event, and background job must preserve tenant scope.
- Published survey versions are immutable. Respondent responses must retain the exact positive publication version and schema fingerprint; legacy unbound responses are not valid for public respondent routes.
- Respondent session creation must be idempotent and enforce one response per grant using an atomic durable reservation, never read-then-save.
- Submission and event publication must be idempotent. Use a transactional outbox with durable persistence.
- Avoid unnecessary personal data in analytics projections.

## Module discipline
- Reconcile existing modules before creating new ones.
- The survey-adapter-security, survey-adapter-presentation, and survey-adapter-webhook directories use legacy io.surveyhub coordinates/packages and are not in the active Maven reactor. Do not add them until dependencies, packages, tests, and artifact coordinates are migrated to tech.kayys.numou.
- The active REST adapter migration is tracked in the M2 REST plan. Keep unsupported analytics, webhook, and tenant-admin routes out of the runtime until their application contracts and authorization policies exist.
- Public respondent routes must follow [Respondent Access](docs/RESPONDENT-ACCESS.md), [Distribution Link Domain](docs/DISTRIBUTION-LINK-DOMAIN.md), [Respondent Grant Contract](docs/RESPONDENT-GRANT-CONTRACT.md), and [Respondent Session Lifecycle](docs/RESPONDENT-SESSION-LIFECYCLE.md). Never reuse tenant-authoring identity or trust tenant/actor fields supplied by a respondent.
- A distribution link and every derived grant are pinned to one tenant, survey, published version, and schema fingerprint. Store only non-secret credential references in the domain model.
- Respondent grants are explicit, least-privilege capabilities, not tenant principals. The resolver must re-check the parent link; revoking/expiring a parent link invalidates all child grants.
- Raw credentials and keyed digests belong behind the Numou Security capability adapter. Never implement a parallel generic token platform or use Vault recoverable secrets as bearer-token lookup storage.
- Usage limits must be reserved atomically by durable persistence under concurrency; an in-memory read/increment is not production-safe.
- Keep in-memory adapters for demos/tests only.

## Quarkus baseline
- Runtime baseline: Quarkus 4.0.x, Java 21 minimum.
- Define Quarkus platform versions once in the root POM and import the matching Quarkus BOM.
- Keep Quarkus dependencies out of domain and application modules.
- Quarkus 4 uses Jackson 3. Migrate databind imports to tools.jackson deliberately; Jackson annotation imports remain under com.fasterxml.jackson.annotation. Do not keep Jackson 2 databind on the Quarkus 4 runtime path.
- Prefer typed transport records over unbounded JsonNode parsing for stable public APIs.
- Follow the official Quarkus 4 migration guide for Vert.x, REST, CDI, configuration, Hibernate, and observability changes.
- Verify third-party extension compatibility before adding extensions.

## Security and privacy
- Enforce authorization at use-case boundaries, not only in REST filters.
- Separate authoring, respondent access, result access, export, and tenant-administration permissions.
- Public links use scoped, expiring, revocable tokens where identity is not required.
- Apply rate limits and abuse controls to public endpoints.
- File uploads are size/type constrained and stored through Numou Asset/Document contracts.
- Support consent, retention, export, deletion, and anonymization policies.

## Definition of done
- Relevant unit, integration, architecture, and tenant-isolation tests pass.
- API/event/schema compatibility is checked.
- No dependency inversion or duplicate capability is introduced.
- Documentation and migration notes are updated.
- CI evidence and known limitations are stated accurately.
