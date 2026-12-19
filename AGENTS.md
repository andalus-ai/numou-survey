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
- Tenant identity must come from trusted persisted grant or authenticated context. A caller-controlled tenant header is never an authorization boundary.
- Every persisted lookup, uniqueness constraint, cache key, event, and background job must preserve tenant scope.
- Published survey versions are immutable. Respondent responses must retain the exact positive publication version and schema fingerprint; legacy unbound responses are not valid for public respondent routes.
- Respondent session creation must enforce one response per grant using an atomic durable reservation; never use read-then-save.
- Reservation must revalidate grant and parent-link revocation/expiry and enforce session quota in the same transaction that binds the response and idempotency receipt.
- Submission and event publication must be idempotent. Use a transactional outbox with durable persistence.
- Avoid unnecessary personal data in analytics projections.

## Module discipline
- Reconcile existing modules before creating new ones.
- The survey-adapter-security, survey-adapter-presentation, and survey-adapter-webhook directories use legacy io.surveyhub coordinates/packages and are not in the active Maven reactor. Do not add them until dependencies, packages, tests, and artifact coordinates are migrated to tech.kayys.numou.
- Keep unsupported analytics, webhook, and tenant-admin routes out of runtime until their application contracts and authorization policies exist.
- Public respondent routes must follow [Respondent Access](docs/RESPONDENT-ACCESS.md), [Distribution Link Domain](docs/DISTRIBUTION-LINK-DOMAIN.md), [Respondent Grant Contract](docs/RESPONDENT-GRANT-CONTRACT.md), and [Respondent Session Lifecycle](docs/RESPONDENT-SESSION-LIFECYCLE.md). Never reuse tenant-authoring identity or trust tenant/actor fields supplied by a respondent.
- A distribution link and every derived grant are pinned to one tenant, survey, published version, and schema fingerprint. Store only non-secret credential references in the domain model.
- Respondent grants are explicit, least-privilege capabilities, not tenant principals. Every resolve must re-check the parent link.
- Raw credentials and keyed digests belong behind the Numou Security capability adapter. Do not implement a parallel generic token platform or use Vault recoverable secrets as bearer-token lookup storage.
- Usage limits and grant-to-response binding must be reserved atomically by durable persistence under concurrency.
- Keep in-memory adapters for demos/tests only.
- PostgreSQL persistence belongs in `survey-adapter-postgres`; never add JDBC, SQL, Flyway, or persistence-vendor dependencies to domain/application.
- Treat the PostgreSQL V1 migration as the canonical storage contract. Preserve tenant-scoped composite keys and foreign keys, one response per grant, and unique idempotency receipt per grant/digest.
- Store credential references and keyed idempotency digests only. Never persist raw respondent credentials or raw idempotency keys; digest creation/rotation must come from the shared Numou Security capability, not a Survey-local token implementation.
- `IdempotencyKeyDigestPort` is an application boundary for the shared Security implementation. It must return the current versioned digest first and retained previous versions after it; new receipts persist only the current digest, while replay checks all accepted versions. Never place key material in Survey.
- Session reservation must run in one database transaction: revalidate grant and parent link under row locks, check status/expiry/quota, increment usage conditionally, persist response and idempotency receipt, and roll back quota usage on any conflict/failure.
- Resolve same-digest retries to the original response; reject a different digest once a grant is bound. Handle unique-constraint races by rolling back and resolving the committed receipt, not by returning an unverified candidate.
- PostgreSQL session reservation must lock the parent distribution link before its grant, revalidate both states/expiry and the `START_SESSION` scope before replay, and serialize quota use on the link row.
- Every lifecycle writer touching a link and its grants must use the same parent-link-then-child-grant lock order; grant-only revocation must also lock its parent first. Lock multiple grants in deterministic ID order. See [Respondent Lifecycle Transactions](docs/RESPONDENT-LIFECYCLE-TRANSACTIONS.md).
- `PostgresRespondentLifecycleRepository` is the PostgreSQL implementation of `RespondentLifecycleRepository`; link revocation and active child-grant revocation must commit atomically. It writes opaque credential references to V2 outbox rows in that same transaction. Do not call the credential provider while holding database locks.
- `CredentialMaterialPort.CredentialPurpose` distinguishes `SURVEY_DISTRIBUTION_LINK` and `SURVEY_RESPONDENT_GRANT`. Outbox dispatch must map only these known purposes, be idempotent, and use leases/retries; do not infer delivery from row creation.
- Link revocation must atomically revoke active child grants in PostgreSQL. External credential revocation must be coordinated through a durable outbox; never make remote credential calls while holding database row locks or claim cross-system atomicity.
- Outbox dispatch is at-least-once: the external Security revoke operation must be idempotent. Claim rows with PostgreSQL `FOR UPDATE SKIP LOCKED`, bounded batches, lease expiry, and a fresh per-claim fencing token; acknowledgements/failures must match that token so stale workers cannot complete reclaimed work.
- Apply capped exponential retry and a bounded attempt limit; terminal failures must be excluded from claims and observable for operator review. Never persist raw provider exception messages; they may contain secrets or payloads.
- Map only the known survey credential purposes to `CredentialMaterialPort`. Do not wire a placeholder credential provider or use Vault recoverable secret storage as bearer-token lookup. Keep dispatch runtime wiring disabled until a real shared Numou Security adapter exists.
- Expiry is an authorization predicate evaluated against one trusted transaction timestamp, not dependent on a cleanup job. Lifecycle cleanup writers must preserve the canonical lock order.
- Do not add lifecycle writer adapters or enable their routes until PostgreSQL race tests cover both reservation-first and revocation-first lock acquisition, grant/link revocation, deterministic multi-grant locking, expiry boundaries, tenant isolation, and outbox retry behavior.
- Do not enable PostgreSQL runtime wiring or public respondent routes until repositories, transaction tests, migration execution, and cross-instance concurrency tests pass.

## PostgreSQL integration-test discipline
- PostgreSQL schema tests must execute the checked-in migration against a real PostgreSQL engine through Testcontainers; do not substitute H2 for PostgreSQL-specific constraints, arrays, JSONB, or locking semantics.
- Repository behavior tests must cover same-key replay, different-key conflict, quota exhaustion, grant/link expiry and revocation, rollback, tenant isolation, key rotation, and concurrent reservations before runtime activation.
- Keep tests deterministic and isolate database state per test or test class. A schema-only Testcontainers test is an initial gate, not evidence of repository concurrency correctness.
- Exercise `PostgresRespondentSessionRepository` against PostgreSQL for same-key replay, different-key conflict with quota rollback, quota exhaustion, expiry/revocation, tenant scoping, retained digest versions during rotation, and concurrent same-key starts. Use test-only deterministic digest fixtures; never add production key material to tests or Survey.
- A passing repository test suite is not sufficient to enable runtime wiring: CI execution, cross-instance tests, durable shared Security digest integration, lifecycle writer lock-order review, and complete response persistence remain required.
- Keep `.github/workflows/ci.yml` running the full Maven reactor on every pull request and push to `main`; it must use Java 21 and a Docker-capable GitHub-hosted runner so Testcontainers exercises PostgreSQL 16. Preserve Surefire/Failsafe reports even when verification fails. Never mark authored tests as passing until the workflow has completed successfully.

## Quarkus baseline
- Runtime baseline: Quarkus 4.0.x, Java 21 minimum.
- Define Quarkus platform versions once in the root POM and import the matching Quarkus BOM.
- Keep Quarkus dependencies out of domain and application modules.
- Quarkus 4 uses Jackson 3. Migrate databind imports to tools.jackson deliberately; Jackson annotation imports remain under com.fasterxml.jackson.annotation. Do not keep Jackson 2 databind on the Quarkus 4 runtime path.
- Prefer typed transport records over unbounded JsonNode parsing for stable public APIs.
- Follow the official Quarkus 4 migration guide and verify third-party extension compatibility before adding extensions.

## Security and privacy
- Enforce authorization at use-case boundaries, not only in REST filters.
- Separate authoring, respondent access, result access, export, and tenant-administration permissions.
- Public links use scoped, expiring, revocable credentials where identity is not required.
- Apply rate limits and abuse controls to public endpoints.
- File uploads are size/type constrained and stored through Numou Asset/Document contracts.
- Support consent, retention, export, deletion, and anonymization policies.

## Definition of done
- Relevant unit, integration, architecture, and tenant-isolation tests pass.
- API/event/schema compatibility is checked.
- No dependency inversion or duplicate capability is introduced.
- Documentation and migration notes are updated.
- CI evidence and known limitations are stated accurately.
