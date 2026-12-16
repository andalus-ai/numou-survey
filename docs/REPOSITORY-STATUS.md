# Repository Status — REST adapter contract migration

Reviewed against the merged Quarkus 4 foundation on `main`.

## Confirmed repository facts
- The active root reactor lists six modules: domain, application, memory adapter, REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories exist but are not listed in the root reactor.
- Those three excluded modules declare legacy `io.surveyhub` parent/artifact coordinates and package names.
- The active REST adapter source is also under `io.surveyhub.adapter.rest` and imports legacy domain/application types.
- The active domain/application packages use `tech.kayys.numou.survey`.
- The active application ports inspected for this milestone cover survey authoring, lifecycle, respondent sessions/submission, and result summaries.
- Existing REST resources also reference legacy analytics, webhook, tenant-admin, presentation, and security APIs that are not represented by the active application port set.
- The REST module POM still declares Jackson 2 `jackson-databind`; Quarkus 4's runtime path must use Jackson 3.
- Bootstrap uses the Quarkus 4 `quarkus-rest-jackson` extension.

## Changes in the foundation milestone
- Added repository agent rules, architecture boundaries, capability matrix, and Quarkus 4 migration checklist.
- Declared Quarkus 4.0.1 platform BOM and plugin management in the root POM.
- Set Java compiler release to 21.
- Corrected the bootstrap REST adapter indexing coordinates.

## Changes in this milestone
- Added `docs/REST-API-MIGRATION.md` with the verified active-port inventory, endpoint readiness matrix, migration sequence, and acceptance criteria.
- Updated `AGENTS.md` to require contract-first REST migration and prohibit exposing routes without active application-port support.
- Confirmed that a package rename or Jackson-only edit is insufficient because the current REST resources depend on APIs absent from the active application model.

## Not claimed as complete
- REST resources have not yet been replaced with implementations against the active application ports.
- Jackson 2 to Jackson 3 migration in the REST module remains pending.
- Trusted identity-to-`TenantContext` integration and REST tenant-isolation tests remain pending.
- Legacy analytics, webhook, tenant-admin, security, and presentation adapters remain deferred.
- No Maven build or CI run was executed from the GitHub connector environment.

## Next implementation step
Implement the supported REST surface against the active ports, beginning with survey authoring/lifecycle and respondent sessions. Introduce typed transport DTOs, a trusted tenant-context bridge, and Quarkus REST integration tests. Defer unsupported analytics/webhook/admin routes until their application contracts and persistence/outbox behavior are available.
