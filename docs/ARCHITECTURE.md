# Numou Survey Architecture

## Product boundary
Numou Survey owns survey authoring, immutable publication versions, respondent answer collection, survey-specific evaluation, and survey result projections. It does not own identity, tenancy infrastructure, file storage, notifications, workflow orchestration, or enterprise-wide analytics.

## Logical capabilities
| Capability | Ownership |
|---|---|
| Survey authoring | Definitions, sections, questions, validation and draft editing |
| Publishing | Readiness checks, immutable versions, open/close/archive lifecycle |
| Question engine | Question types, option semantics, deterministic rule evaluation |
| Respondent sessions | Access/session lifecycle, save/resume, progress and submission |
| Assessment | Exam configuration, grading, rubrics and attempt policy |
| Distribution | Invitations, links, access tokens and channel adapters |
| Analytics | Survey-specific aggregation and export read models |
| Templates | Reusable survey blueprints and question libraries |

These are logical boundaries, not a mandate to create one Maven module per capability.

## Dependency direction
Inbound adapters (REST, messaging, presentation) -> Application use cases -> Domain.
Outbound adapters implement application ports. Bootstrap is the composition root and selects implementations.
Domain and application remain framework-independent. Quarkus is a runtime/composition concern.

## Current repository reconciliation findings
- The root Maven reactor currently includes domain, application, in-memory, REST, bootstrap and demo modules.
- The root reactor does not include the security, presentation and webhook directories.
- Those excluded directories use legacy io.surveyhub group/artifact coordinates and package namespace. They must be migrated and tested before inclusion.
- The active REST adapter source tree also uses io.surveyhub imports while active domain/application modules use tech.kayys.numou.survey. This is a blocking integration mismatch, not merely a naming cleanup.
- The README module/feature inventory is ahead of what the active reactor and source tree currently prove. Treat it as intended behavior until verified by tests.

## Persistence and consistency
Production persistence must be tenant-scoped at repository and database levels. Published definitions are immutable snapshots. Responses retain survey ID, published version, schema fingerprint and timestamps. Submission is idempotent. Durable event publication uses a transactional outbox written in the same transaction as the state change.

The PostgreSQL adapter owns relational mapping and migrations; it depends inward on application ports and must not leak SQL/JDBC types into domain or application. M2.8 introduces the initial respondent schema for distribution links, grants, publication-bound responses, and idempotency receipts. The migration is a storage contract only at this milestone: runtime repositories, Flyway execution, and transactional reservation wiring remain pending. The schema uses tenant-scoped composite keys/foreign keys, a unique response binding per grant, and unique keyed-digest receipts. Raw credentials and raw idempotency keys are never stored.

Session reservation is a single transaction: lock and revalidate the grant and parent link, check both expiries/revocation and quota, conditionally increment link usage, then persist response and receipt. Same-digest retries return the original response; a different digest for an already-bound grant conflicts. Any failed insert or uniqueness race must roll back quota usage before resolving the winning receipt.

## Cross-capability integration
Use Numou contracts and ports for Identity, Security, Asset/Document, Messaging, Workflow, History and Analytics. Keep Survey usable without any one vertical. Do not create direct dependencies on CRM or Workforce domain models; integrate through stable identifiers, events and application contracts.

## Runtime baseline
Quarkus 4.0.x with Java 21 minimum. The Quarkus BOM is imported by the root aggregator. Domain and application modules must not inherit runtime extension dependencies.
