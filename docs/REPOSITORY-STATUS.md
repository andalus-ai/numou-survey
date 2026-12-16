# Repository Status — Foundation and Quarkus 4 baseline

Reviewed against the main branch before this change.

## Confirmed repository facts
- The active root reactor lists six modules: domain, application, memory adapter, REST adapter, bootstrap, and demo.
- Security, presentation, and webhook adapter directories exist but are not listed in the root reactor.
- Those three excluded modules declare legacy io.surveyhub parent/artifact coordinates.
- Their source packages use io.surveyhub while the active domain/application code uses tech.kayys.numou.survey.
- The active REST adapter source also imports io.surveyhub domain/application types, so it is not aligned with the active module APIs.
- Bootstrap's REST indexing configuration previously used io.surveyhub:survey-adapter-rest while the active REST artifact is tech.kayys.numou:numou-survey-adapter-rest.
- The repository README describes capabilities and verification status that need to be reconciled with the actual source and reactor.

## Changes in this branch
- Added repository agent rules, architecture boundaries, capability matrix, and Quarkus 4 migration checklist.
- Declared Quarkus 4.0.1 platform BOM and plugin management in the root POM.
- Set Java compiler release to 21.
- Corrected the bootstrap REST adapter indexing coordinates.

## Not claimed as complete
- The REST adapter source/domain package mismatch remains unresolved.
- Jackson 2 to Jackson 3 source/API migration remains pending.
- The legacy security, presentation, and webhook modules remain excluded pending package and dependency migration.
- No Maven build or CI run was executed from the GitHub connector environment.

## Next implementation step
Migrate the REST adapter as one coherent change: align its package imports and DTO mapping with the active domain/application API, adopt Jackson 3 consistently, add REST integration tests, then run the Quarkus 4 Maven reactor on Java 21. Only after that should the legacy security/webhook/presentation adapters be integrated.
