# REST Adapter Contract Migration

## Status

This is the active M2 migration plan for `survey-adapter-rest`. The Quarkus 4 platform baseline is established, but the inbound adapter is **not yet compatible** with the active application/domain model. Do not describe the REST runtime as production-ready until the adapter compiles against the active ports and the integration tests pass.

## Confirmed current state

- The Maven reactor includes `survey-adapter-rest`.
- Its Java sources are under `io.surveyhub.adapter.rest`.
- The active domain and application code use `tech.kayys.numou.survey`.
- The REST module POM still declares Jackson 2 `com.fasterxml.jackson.core:jackson-databind`.
- Quarkus 4 uses Jackson 3. Databind imports move to `tools.jackson.databind`; annotation imports remain under `com.fasterxml.jackson.annotation`.
- REST resources refer to legacy ports and models, including `AnalyticsUseCase`, `WebhookUseCase`, `TenantAdminUseCase`, and `io.surveyhub.presentation.*`. These are not represented by the active application port set inspected for this milestone.
- The active application ports currently include survey authoring, lifecycle, response, and results operations. Their signatures use `TenantContext` and active domain value objects.
- The legacy REST tree includes admin, analytics, publishing, public response, survey authoring, response, tenant filter, and webhook resources. A package rename alone cannot reconcile those API differences.

## Migration principles

1. Treat REST as an inbound adapter only. It translates HTTP DTOs into application commands and maps application results into transport DTOs.
2. Do not import persistence entities or expose domain aggregates directly as a public API contract.
3. Do not move authorization into a caller-controlled tenant header. Resolve tenant and actor from a trusted authentication context, then construct `TenantContext`.
4. Keep respondent/public-link access distinct from authenticated tenant authoring and result access.
5. Validate request payloads at the transport boundary and return stable, non-sensitive error envelopes.
6. Keep Jackson 3 confined to the REST/bootstrap edge. Domain and application remain serialization-library agnostic.
7. Preserve existing routes only when their behavior can be backed by an active application port. Mark unsupported legacy capabilities explicitly rather than faking behavior.

## Target endpoint groups

| Group | Target responsibility | Active port readiness |
|---|---|---|
| Survey authoring | Create, list, read, edit survey; manage sections/questions when supported by commands | Partial; authoring port exists, but richer methods need confirmation |
| Survey lifecycle | Readiness, publish, close, archive, revise | Port exists |
| Respondent session | Start, save answers, read session, submit | Port exists |
| Results | Summary for a tenant survey | Port exists |
| Analytics | Overview, funnel, crosstabs, exports, weighted estimates | Not in the active port set inspected; defer until an application analytics port exists |
| Tenant administration | Register tenant, change plan, deactivate | Must move to shared Numou tenancy/admin capability or a dedicated application port |
| Webhooks | Subscription and delivery management | No active webhook port verified; defer until durable delivery/outbox contracts exist |
| Authentication | Resolve actor, tenant, and permissions from trusted identity | Must integrate with Numou Identity/Security; never trust raw tenant headers |

## Implementation sequence

### M2.1 — Contract and package boundary
- Replace the legacy REST package with `tech.kayys.numou.survey.adapter.rest`.
- Define transport request/response records for supported use cases.
- Remove direct REST dependencies on legacy presentation, security, and domain packages.
- Keep unsupported route groups out of the active runtime until backed by application ports.

### M2.2 — Jackson 3 and Quarkus REST
- Remove Jackson 2 `jackson-databind` from the REST module.
- Use Quarkus-managed `quarkus-rest-jackson` at the bootstrap boundary.
- Migrate databind imports to `tools.jackson.databind` only where tree-based parsing is genuinely required; prefer typed request records for stable APIs.
- Keep annotation package imports under `com.fasterxml.jackson.annotation`.
- Verify exception mapping and JSON compatibility with Quarkus 4.

### M2.3 — Tenant and authorization boundary
- Replace legacy request-local tenant handling with a request-scoped adapter around trusted identity claims.
- Construct `TenantContext(tenantId, actorId)` from authenticated claims.
- Add explicit tests for missing identity, cross-tenant access, public respondent access, and admin route isolation.

### M2.4 — Integration tests and compatibility
- Add Quarkus REST tests for success, validation, not-found, conflict, and unauthenticated cases.
- Add tenant-isolation tests that attempt to access another tenant's survey and response.
- Add JSON contract tests for request and response DTOs.
- Run module tests and the complete Maven reactor on Java 21 / Quarkus 4.
- Record actual CI/build results; do not infer them from source inspection.

## Acceptance criteria

- No `io.surveyhub` references remain in active REST sources or their active dependencies.
- No Jackson 2 databind dependency remains on the Quarkus 4 runtime path.
- REST resources depend only on active application ports and transport-level DTOs.
- Tenant identity is derived from trusted authentication context.
- Unsupported analytics, webhook, and tenant-admin behavior is not exposed as if implemented.
- REST integration and tenant-isolation tests pass.
- The full Maven reactor builds successfully on Java 21 with the pinned Quarkus 4 BOM.
