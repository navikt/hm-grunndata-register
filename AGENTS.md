# Agent instructions

## Repository

This is the Kotlin/Micronaut backend for registering assistive-product data.
Use Java 25 and the checked-in Gradle wrapper. This repository is not a
TypeScript/Vite frontend; browser checks on port 5173 do not validate it.

## Commands

Run commands from the repository root.

| Task | Command |
| --- | --- |
| Compile application and test sources without running tests | `./gradlew --no-daemon compileTestKotlin` |
| Run a focused test class | `./gradlew test --tests 'no.nav.hm.grunndata.register.product.ProductRegistrationAdminApiTest'` |
| Run all tests | `./gradlew test` |
| Run the CI build | `./build.sh` |
| Build the application JAR without running tests | `./gradlew shadowJar` |

`build.sh` runs `./gradlew clean build`. Compilation does not require Docker.
Database-backed tests require a running Docker daemon: the default datasource in
`src/main/resources/application.yml` uses Testcontainers PostgreSQL.
Do not replace it with a shared or production database.

Dependencies come from Maven Central, Confluent and the Nav GitHub package
registry mirror configured in `build.gradle.kts`. Report dependency-resolution
failures rather than changing repositories or adding credentials to the build.

## Source map

- `src/main/kotlin/no/nav/hm/grunndata/register/` contains domain packages such as
  `product`, `series`, `supplier`, `agreement` and `servicejob`.
- Controllers, services and repositories live together in their domain package.
- `src/test/kotlin/no/nav/hm/grunndata/register/` mirrors the application packages.
- `src/test/resources/` contains test fixtures and test configuration.
- `src/main/resources/application.yml` configures Micronaut and local defaults.
- `src/main/resources/db/` contains versioned Flyway migrations.
- `.nais/` contains deployment manifests and environment-specific variables.
- `.github/workflows/` contains build, deployment and agent setup workflows.

## Making changes

Follow the surrounding Kotlin/Micronaut patterns. Tests use JUnit 5, Kotest
assertions and MockK. Use existing test fixtures and add focused regression tests
for changed behavior. Run the smallest relevant test selection before the full
build. No standalone formatting or lint task is configured in `build.gradle.kts`.

Add database changes as new versioned SQL files in `src/main/resources/db/`.
Do not edit applied migrations. Preserve existing API payloads and event formats
unless the task explicitly changes their contracts.

Keep changes scoped to the task. Do not edit generated files under `build/`.
Do not change authentication, supplier ownership checks, deployment settings or
dependency versions as incidental cleanup.

Never put credentials or personal data in source code, fixtures or logs.
Use synthetic test data; do not download database dumps for agent tasks.
Do not deploy, invoke production APIs or start the Docker Compose application
stack to validate an unrelated code change.

## Agent environment

`.github/workflows/copilot-setup-steps.yml` installs Java 25, restores Gradle
dependencies and compiles application and test sources. It checks Docker
availability but does not run the test suite or start application services.
Agents must run the tests relevant to their changes and report any blocked checks.
