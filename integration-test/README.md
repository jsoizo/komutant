# Gradle integration fixture

Run `./gradlew checkGradleIntegration` from the repo root (publishes to `build/repo` and runs fixture mutation tests). Add `--offline` once dependencies are cached.

Scenarios cover:

- JSON verdicts, property/env forwarding, project isolation, and test task settings.
- Baseline failures, compiler errors, crashed processes/daemons, timeouts, finalizer failures, and stale reports.
- Kover, serialization (including mutations in generated `init` block copies), generated sources, selected tests/operators, file patterns, and fail-fast settings.
- Worker log levels, `org.gradle.daemon=false`, and `--configuration-cache`.
- Kotlin/JVM projects, including `-x test` and the single `jvm` target.
- Diff selection in a temporary Git repo, including linked-worktree hook env vars.

Child Gradle logs: `integration-test/build/`. Latest JSON report and worker logs: `<module>/build/mutation/` (e.g. `integration-test/shared/build/mutation/`).

## Apple Silicon scenario

On Apple Silicon with the Kotlin/Native toolchain, run `./gradlew checkGradleIntegration -Pintegration.probe=cross-target` to verify `jvm` mutation testing when `jvmTest` depends on `compileKotlinMacosArm64` ([#20](https://github.com/jsoizo/kotlin-mutation/issues/20)). Skipped by default and in CI.
