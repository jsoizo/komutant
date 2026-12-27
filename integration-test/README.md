# Gradle integration fixture

Run `./gradlew checkGradleIntegration` from the repository root. The task publishes the plugin to `build/repo` and runs mutation tests in the fixture. Add `--offline` once dependencies are cached.

Scenarios cover:

- JSON verdicts, forwarding of properties and environment variables, project isolation, and test task settings.
- Baseline failures, compiler errors, process and daemon crashes, timeouts, finalizer failures, and stale reports.
- Kover, mutation of `init` blocks copied by serialization, generated sources, file patterns, test and operator selection, and fail-fast settings.
- Worker log levels, `org.gradle.daemon=false`, and `--configuration-cache`.
- Kotlin/JVM projects, including `-x test` and the single `jvm` target.
- `planMutant` output and failure, keeping the last report and its logs.
- Diff selection in a temporary Git repo, including linked-worktree hook env vars.

Find child Gradle logs in `integration-test/build/` and the latest JSON report and worker logs in the module's `build/mutation/` directory.

## Apple Silicon scenario

On Apple Silicon with the Kotlin/Native toolchain, run `./gradlew checkGradleIntegration -Pintegration.probe=cross-target`. The fixture selects the JVM platform in the `mutation` block and checks that `testMutant` and `planMutant` select only the JVM target when `jvmTest` depends on `compileKotlinMacosArm64`. The default task and CI skip this scenario. See [issue #20](https://github.com/jsoizo/kotlin-mutation/issues/20).
