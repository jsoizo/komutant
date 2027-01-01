# Gradle integration fixture

Run `./gradlew checkGradleIntegration` from the repository root. The task publishes the plugins to `build/repo` and `build/compiler-repo`, then runs mutation tests in the fixture. Add `--offline` once dependencies are cached.

See [`gradle/check-integration.gradle.kts`](../gradle/check-integration.gradle.kts) for the covered scenarios.

Find child Gradle logs in `integration-test/build/` and the latest reports, plan, and worker logs in the module's `build/komutant/` directory.

## Apple Silicon scenario

On Apple Silicon with the Kotlin/Native toolchain, run `./gradlew checkGradleIntegration -Pintegration.probe=cross-target`. The fixture selects the JVM platform in the `komutant` block and checks that `testMutant` and `planMutant` select only the JVM target when `jvmTest` depends on `compileKotlinMacosArm64`. The default task and CI skip this scenario. See [issue #20](https://github.com/jsoizo/komutant/issues/20).
