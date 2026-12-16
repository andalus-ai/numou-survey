# Quarkus 4 Migration — Numou Survey

## Target
- Quarkus platform: 4.0.1 (4.0 stream)
- Java: 21 minimum; use the Numou platform's supported JDK baseline.
- REST: Quarkus REST extensions.
- JSON: Jackson 3 via the Quarkus 4 platform; package namespace is tools.jackson.
- Dependency versions: managed by the Quarkus BOM imported in the root POM.

## Changes in this foundation milestone
- Declare quarkus.platform.version=4.0.1 once in the root aggregator.
- Import the matching Quarkus platform BOM.
- Manage the Quarkus Maven plugin version centrally.
- Set the compiler release to Java 21.
- Keep Quarkus runtime dependencies in the bootstrap/runtime layer.

## Required migration work before calling the runtime upgraded
1. Reconcile the REST adapter's legacy io.surveyhub package imports with the active tech.kayys.numou.survey domain/application APIs.
2. Migrate Jackson 2 APIs/imports (com.fasterxml.jackson) to Jackson 3 (tools.jackson) and remove unmanaged Jackson 2 dependencies.
3. Verify REST/Jakarta APIs against Jakarta REST 4 and the Quarkus 4 REST extension.
4. Check configuration changes, especially SmallRye Config 4 expression escaping and renamed/deprecated properties.
5. Review direct Vert.x/Netty usage for Vert.x 5 / Netty 4.2 compatibility.
6. Verify CDI wiring and bean discovery under CDI 5.
7. Run unit tests, REST integration tests, native-image tests if supported, and tenant/security tests.
8. Build the full Maven reactor using Java 21 and the exact Quarkus 4.0.x platform version.

## Current blockers
- The active REST adapter source package is inconsistent with active domain/application packages.
- Legacy security, presentation and webhook adapters are outside the reactor and use a different Maven group/artifact namespace.
- No verified Quarkus 4 build result is available in this change.

Do not mark the Quarkus 4 migration complete until the full reactor and integration tests pass in CI.
