# Usage

Reference details and constraints for Komutant. For quick setup and running `planMutant` / `testMutant`, see the [README](../README.md). For operator behavior and test execution flow, see [mutations.md](mutations.md).

## Platforms

`MutationPlatform.JVM` selects all JVM targets, including custom names such as `jvm("desktop")`. `-Pkomutant.targets=<names>` overrides `platforms` for a single invocation using exact target names.

For Kotlin/Native test availability by target and host, see the **Running tests** column in [Kotlin/Native supported targets and hosts](https://kotlinlang.org/docs/native-target-support.html#target-tiers).

## Android host tests

For modules applying `com.android.kotlin.multiplatform.library`, enabling `komutant { enableAndroidHostTests.set(true) }` runs `commonTest` and `androidHostTest` on the host JVM without affecting `check` or `allTests`.

Add host-only dependencies inside `configureEach` so they apply when `androidHostTest` exists (see the [README example](../README.md#android-host-tests)).

- AGP 9.5 requires Gradle 9.6 or later; AGP 8.13 works with Gradle versions earlier than 9.6.
- `com.android.library` with `androidTarget()` and emulator/device tests are not supported.

## iOS simulator

```sh
./gradlew :shared:testMutant -Pkomutant.targets=iosSimulatorArm64
```

Requires Apple Silicon, Xcode, an iOS simulator runtime, and a simulator device (it does not need to be booted):

- Install a missing runtime: `xcodebuild -downloadPlatform iOS`
- If `xcrun simctl list devices available` lists no device, add one in Xcode under **Window > Devices and Simulators**.

Because `testMutant` runs every runnable target by default, it fails on a Mac with an `iosSimulatorArm64` target and no simulator unless excluded with `platforms`.

## Source files

`include` and `exclude` patterns are case-sensitive, use Gradle's [`include` and `exclude` syntax](https://docs.gradle.org/current/userguide/working_with_files.html#sec:filtering_files), apply to all targets, and match paths relative to the module directory (for example, `src/commonMain/kotlin/domain/Price.kt`).

## Diff mode

`-Pkomutant.diffBase=<ref>` limits mutations to entire Kotlin files added or modified since the merge base with `<ref>`, including uncommitted and untracked files. `include` and `exclude` still apply.

Fails if Git history back to the merge base is missing; in GitHub Actions, set `fetch-depth: 0` on `actions/checkout`.

## Excluding tests

`excludedTests` follows Gradle's [test filter syntax](https://docs.gradle.org/current/userguide/java_testing.html#test_filtering) and applies to all targets.

- Start each pattern with a package name or `*.` so Kotlin/Native can match it.
- For nested classes, use `*` between class names (for example, `com.example.CsvTest*Large.readsManyRows`).
- Exclude the whole class for Kotest specs, and for JUnit `@Nested` classes on Gradle 9.3.0.

## Operators and excluded calls

See [operators at a glance](mutations.md#operators-at-a-glance) for the mapping between `MutationOperator` constants and mutation behavior.

For `excludedCalls`:

- Use qualified names; `*` matches any text, including dots. A name also matches overrides.
- Include the package for extension functions (`kotlin.collections.sort`) and the object name for companion methods (`com.example.Service.Companion.audit`).
- Use the underlying type name for typealiases (for example, `java.lang.StringBuilder` on the JVM).
- Arguments are still mutated; only skipping the call is prevented.

## Fail-fast

`failFast = true` (or `-Pkomutant.failFast=true` / `false`) stops each mutant run after the first failed test while keeping the baseline full. See [How mutants are tested](mutations.md#how-mutants-are-tested) for Kotlin/Native failure reporting details.

## Previewing a run

`./gradlew planMutant` accepts the same options as `testMutant`, prints per-file mutant counts and the slowest baseline tests without running mutants, and leaves the previous report unchanged.

## Timeouts

| Run | Default limit |
| --- | --- |
| Compile, link, Kotlin/Native toolchain download | None |
| Initial and final baselines | 900 seconds |
| Mutant run (after reaching the mutation) | `3 × baseline + 10s` |
| Mutant run (before reaching the mutation) | `180s`, or the limit above if longer |

Override the baseline limit with `baselineTimeoutSeconds` or `-Pkomutant.baselineTimeoutSeconds=<seconds>`. Override both mutant phases with a fixed value using `-Pkomutant.timeoutSeconds=<seconds>`.
