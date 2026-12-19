# Repository Status — Numou Survey

Reviewed against the Quarkus 4 foundation and respondent-access milestones through M2.15 (PostgreSQL lifecycle writers and revocation outbox).

## Repository baseline
- Active Maven reactor: domain, application, memory adapter, PostgreSQL adapter (schema module), REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories remain outside the active reactor and retain legacy packages/coordinates.
- Active domain/application packages use `tech.kayys.numou.survey`.
- Runtime baseline is Quarkus 4.0.1 and Java 21.
- The GitHub connector has not run Maven builds or tests; do not infer build health from source changes.

## Completed architecture milestones
- M2.1: typed REST authoring boundary and trusted tenant context bridge.
- M2.2: respondent access model and target public-route contract.
- M2.3: Identity/Security ownership decision; anonymous respondents are capabilities, not tenant-member principals.
- M2.4: distribution-link domain pinned to tenant, survey, immutable publication version, schema fingerprint, and credential reference.
- M2.5: respondent-grant domain and application ports with explicit least-privilege scopes.
- M2.6: respondent-session start contract, atomic reservation contract, and immutable publication binding on `Response`.

## M2.7 — Respondent session application orchestration
- Added `RespondentSessionService`: resolves the presented grant, checks expiry and `START_SESSION`, creates a response from the grant's immutable publication binding, and delegates reservation to the repository.
- Added trusted `tenantId` to `ResolvedRespondentGrant`; it is derived from the persisted grant and is not caller input.
- Strengthened `RespondentSessionRepository.reserve` to receive tenant, parent link, grant, idempotency key, reservation time, and candidate response. A durable adapter must revalidate grant/link status and expiry, enforce link session quota, reserve the one-response-per-grant binding, and persist the idempotency receipt atomically.
- Added `ResponseIdGenerator` as an application port.
- Added post-reservation binding checks so an adapter cannot return a response for a different tenant, survey, version, or schema fingerprint.
- No Security credential adapter, durable repository, response ID generator adapter, CDI wiring, REST endpoint, or transaction implementation is included.

## M2.8 — PostgreSQL respondent persistence schema
- Added `survey-adapter-postgres` to the reactor as a dedicated outbound persistence boundary. The module depends on the application module; domain and application remain persistence-vendor/framework independent.
- Added PostgreSQL migration `V1__respondent_distribution_and_session.sql` for tenant-scoped distribution links, respondent grants, publication-bound responses, and session idempotency receipts.
- Database constraints enforce tenant-scoped link/grant/response references, unique credential references, one response per grant, unique idempotency digest per grant, publication binding, and quota bounds.
- The schema stores only credential references and fixed-size keyed idempotency digests. Raw respondent credentials and raw idempotency keys are prohibited.
- Documented the required transaction order and conditional quota update. The SQL migration is a schema contract; no JDBC repository, Flyway bootstrap, credential digest provider, or transaction implementation is wired yet.
- The PostgreSQL adapter is not selected by the runtime composition root. The in-memory adapter remains the current demo wiring.

## M2.9 — PostgreSQL session reservation implementation
- Added `IdempotencyKeyDigestPort` as an application boundary for the shared Numou Security implementation. It returns current and retained previous key-version digests; new receipts persist the current digest version only.
- Added `PostgresRespondentSessionRepository` using JDBC and `DataSource`. It locks the parent link before the grant, revalidates link/grant state and expiry plus `START_SESSION`, checks all accepted digest versions for replay, conditionally increments quota, and inserts the publication-bound response and receipt in one transaction.
- Any runtime/SQL failure rolls back the transaction. A unique-constraint collision is surfaced as a conflict; it is not yet transparently retried/resolved after rollback.
- Added a domain rehydration factory for persisted respondent-session metadata.
- Updated the V1 receipt schema to persist digest key version alongside the 32-byte digest.
- The adapter is not wired into Quarkus bootstrap. The shared Security digest implementation is not present in Survey and must be supplied by Numou Security.
- Important limitation: the repository's response lookup currently rehydrates session metadata, not answer payloads/score state. It is not a replacement for the complete `ResponseRepository` and must not be used to serve answer/result reads until full aggregate mapping is implemented.
- No PostgreSQL/Testcontainers integration tests, migration execution, Maven build, or cross-instance validation has been run.

## Confirmed Numou Security integration gap
- Inspected the active `numou-security` repository tree and Maven reactor.
- The active Security SPI exposes authentication credential types such as bearer token, API key, service token, and password, plus principal-oriented authentication/authorization.
- The active Vault owns encrypted recoverable secrets. It is not a keyed-digest bearer-token lookup store.
- No active reusable API was found for high-entropy capability issuance, one-time secret return, purpose/resource-bound keyed-digest lookup, rotation, and revocation. Survey must not implement a parallel generic token platform.
- The resolved-grant use case still needs a conforming implementation that resolves the credential and validates the parent distribution link. The session reservation adapter must revalidate grant/link state in its transaction to close the resolve/reserve race.

## Remaining blockers before public collection
1. Align a reusable opaque capability-credential primitive with Numou Security.
2. Implement the respondent access application service and its Security adapter; ensure every resolve checks parent link state.
3. Implement PostgreSQL persistence for links, grants, responses, and idempotency receipts with tenant-scoped unique constraints.
4. Implement atomic session reservation that revalidates link/grant status, expiry and usage quota, then binds exactly one response per grant.
5. Implement response ID generation and bootstrap composition wiring.
6. Add canonical immutable publication snapshot/fingerprint production and validation.
7. Add answer/read/submit respondent-scoped use cases, submission receipts, and transactional outbox.
8. Add cross-instance concurrency, revocation, abuse/rate-limit, audit, privacy, and tenant-isolation integration tests.
9. Keep public respondent REST endpoints disabled until the above controls are verified.

## M2.10 — PostgreSQL schema integration-test harness
- Added PostgreSQL JDBC, JUnit Jupiter, and Testcontainers test-scoped dependencies to the PostgreSQL adapter.
- Added `RespondentPersistenceSchemaTest`, which starts PostgreSQL 16, executes the checked-in V1 migration, and verifies the respondent persistence tables, foreign-key relationships, complete composite unique indexes, quota checks, and receipt constraints.
- This is schema-level integration coverage only. It does not exercise `PostgresRespondentSessionRepository`, transaction rollback, idempotent replay, key rotation, or concurrent reservations.
- The GitHub connector cannot execute Maven or Docker-backed tests; no test pass is claimed. Runtime wiring and public routes remain disabled.

## M2.11 — PostgreSQL reservation behavior tests
- Added `PostgresRespondentSessionRepositoryTest`, a Testcontainers suite that executes the V1 migration and invokes the actual JDBC reservation adapter against PostgreSQL 16.
- Covers same-key replay without double quota use; different-key conflict with transaction rollback; quota exhaustion across grants; parent-link revocation/expiry; grant revocation/expiry; tenant-scoped lookup; retained previous digest version replay after rotation; and concurrent same-key starts.
- The digest fixture is test-only deterministic SHA-256 and is not a production credential/digest implementation.
- No Maven compilation, Docker-backed test execution, CI run, or cross-instance deployment test has been performed from the GitHub connector. These are authored tests, not verified passing tests.
- Runtime wiring and public respondent routes remain disabled. Full answer/score aggregate mapping, shared Security digest implementation, and unique-key race recovery remain open.

## M2.12 — CI execution gate
- Added `.github/workflows/ci.yml` for pull requests (including stacked PRs), pushes to `main`, and manual dispatch.
- The workflow provisions Temurin Java 21 on `ubuntu-latest`, checks the Maven/Docker toolchain, runs the full reactor with `mvn --batch-mode --no-transfer-progress --show-version verify`, and uploads Surefire/Failsafe reports even on failure.
- The PostgreSQL integration tests use Testcontainers and therefore require the Docker-capable GitHub-hosted runner; no separate PostgreSQL service is needed.
- The workflow has been authored but has not yet executed. No build/test pass is claimed. First CI result must be reviewed before merging the test stack.
- The root POM currently declares a relative parent at `../core/framework/pom.xml`; verify that the CI checkout layout provides this sibling path. If not, resolve the parent through the repository's canonical Numou build layout before treating CI failures as code failures.

## M2.13 — PostgreSQL uniqueness-race recovery
- Updated `PostgresRespondentSessionRepository` to recover after PostgreSQL SQLSTATE `23505` by first rolling back the failed transaction, then querying on a fresh connection for a receipt matching one of the accepted digest-key versions.
- If the exact receipt exists, the repository returns the committed response as an idempotent replay; it never returns the losing candidate response.
- If no matching receipt exists but the grant is already bound to a response, the repository returns a conflict. If neither condition holds, the original persistence failure is preserved rather than being mislabeled as a successful replay.
- The existing different-idempotency-key integration test exercises the grant-already-bound conflict path and verifies quota/response/receipt counts remain unchanged after rollback. The same-key concurrency test covers serialized replay under the parent-link lock.
- This change is source-reviewed only; no Maven build or PostgreSQL Testcontainers execution has been performed here. CI execution remains the required validation gate.

## M2.14 — Respondent lifecycle transaction consistency
- Audited the active PostgreSQL adapter and migration: the repository currently implements session reservation only; no PostgreSQL distribution-link or respondent-grant lifecycle writer is present in the active adapter directory.
- Added `docs/RESPONDENT-LIFECYCLE-TRANSACTIONS.md` defining one canonical lock order (parent link, then child grant(s) in deterministic ID order), linearization behavior for reservation/revocation races, atomic parent-link and child-grant revocation, and strict expiry semantics.
- Defined external credential revocation as an outbox-driven side effect after the database transaction; remote calls must not occur while holding row locks.
- Updated `AGENTS.md` so future lifecycle writers and tests must follow this contract.
- This milestone is a contract/documentation gate, not an implementation of lifecycle writers. No new routes or runtime wiring are enabled. Required PostgreSQL race tests and durable outbox integration remain outstanding.
- No Maven build, Testcontainers execution, or CI run was performed from the GitHub connector.

## M2.16 — PostgreSQL credential-revocation outbox dispatcher
- Added `CredentialRevocationOutboxPort` and `CredentialRevocationOutboxDispatcher` application contracts. The dispatcher maps only the two known survey credential purposes to `CredentialMaterialPort`, performs bounded batches, and computes capped exponential retry.
- Added `PostgresCredentialRevocationOutboxAdapter` using one atomic `FOR UPDATE SKIP LOCKED` claim query, lease expiry/reclaim, per-claim UUID fencing tokens, owner-checked delivery/failure updates, and terminal failure handling.
- Added V3 migration with `failed_at` and `lease_token`, plus a pending index excluding delivered and terminal rows. Provider exception messages are not persisted; only sanitized exception type labels are stored.
- Added PostgreSQL 16/Testcontainers coverage for exclusive multi-worker claims, expired-lease recovery, retry scheduling, terminal failure exclusion, and lease-token acknowledgement fencing.
- Added `docs/CREDENTIAL-REVOCATION-OUTBOX.md` describing at-least-once semantics, provider idempotency, retry/poison handling, security boundary, and operational requirements.
- Important: the dispatcher is not wired into Quarkus bootstrap or scheduled runtime. The active `numou-security` repository was inspected and still has no verified reusable capability-credential provider matching Survey's issuance/resolve/revoke contract. This PR therefore does not claim external credentials are actually revoked. A real Security adapter, worker configuration, metrics, and secured operator replay are still required.
- Source and test code were authored, but no Maven build, Testcontainers execution, or CI run has been performed here. Treat tests as unverified until CI runs. The root Maven relative-parent checkout-layout issue remains unresolved.

## Next step
Integrate and verify the reusable opaque capability-credential primitive in Numou Security, then implement the concrete Survey `CredentialMaterialPort` adapter against that contract. Separately audit grant issuance so it locks the parent link before creating a child grant, closing the grant-issuance/parent-revocation race. Add dispatcher bootstrap/scheduling, operational metrics and secured dead-letter replay only after the Security contract is real. Resolve the Maven parent checkout-layout issue and review CI before runtime enablement; keep public respondent routes disabled.
