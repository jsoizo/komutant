# Gradle integration fixture

From the repository root, run `./gradlew checkGradleIntegration`. The task publishes the plugin to `build/repo` and runs the fixture's mutation tests. Use `--offline` after Gradle caches the dependencies.

The scenarios check:

- JSON verdicts, property and environment forwarding, project isolation, and test task settings.
- Baseline failures, compiler errors, crashed processes and daemons, timeouts, finalizer failures, and stale reports.
- Kover, serialization, generated sources, selected tests and operators, file patterns, and fail-fast settings.
- Worker log levels, `org.gradle.daemon=false`, and `--configuration-cache`.
- Kotlin/JVM projects, including `-x test` and the single `jvm` target.
- Diff selection using a temporary Git repository, including linked-worktree hook environment variables.

The serialization scenario also checks mutations in generated copies of `init` blocks. The cross-target scenario below runs separately.

Child Gradle logs are in `integration-test/build/`. The most recent JSON report and its worker logs are in `build/mutation/` of the module, such as `integration-test/shared/build/mutation/`.

## Apple Silicon scenario

On Apple Silicon with the Kotlin/Native toolchain, run `./gradlew checkGradleIntegration -Pintegration.probe=cross-target`. It checks that `jvm` mutation testing works when `jvmTest` depends on `compileKotlinMacosArm64` ([#20](https://github.com/jsoizo/kotlin-mutation/issues/20)). The default task and CI skip this scenario.
