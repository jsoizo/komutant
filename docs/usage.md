# Usage

Configuration details and platform constraints for the Komutant Gradle plugin. For setup and quick reference, see the [README](../README.md). For operator behavior and test execution flow, see [mutations.md](mutations.md).

## Platforms

`testMutant` and `planMutant` run every supported target that can execute on the current host. Restrict targets with `platforms` in `build.gradle.kts`:

```kotlin
import com.jsoizo.komutant.MutationPlatform

komutant {
    platforms.add(MutationPlatform.JVM)
}
```

`MutationPlatform.JVM` matches all JVM targets, including custom names such as `jvm("desktop")`. To run specific target names for one invocation without modifying `platforms`, pass `-Pkomutant.targets=desktop,macosArm64`.

For Kotlin/Native test availability by target and host, see the **Running tests** column in [Kotlin/Native supported targets and hosts](https://kotlinlang.org/docs/native-target-support.html#target-tiers).

## Android host tests

For modules applying `com.android.kotlin.multiplatform.library`:

```kotlin
komutant {
    enableAndroidHostTests.set(true)
}
```

Host tests run on the host JVM (`commonTest` and `androidHostTest`) without affecting `check` or `allTests`.

Add host-only dependencies inside `configureEach` so they are applied when `androidHostTest` exists:

```kotlin
kotlin.sourceSets.configureEach {
    if (name == "androidHostTest") {
        dependencies { implementation(kotlin("test-junit")) }
    }
}
```

```sh
./gradlew :shared:planMutant -Pkomutant.targets=android
./gradlew :shared:testMutant -Pkomutant.targets=android
```

- Android Gradle plugin 9.5 requires Gradle 9.6 or later. Version 8.13 works with Gradle versions earlier than 9.6.
- `com.android.library` with `androidTarget()` is not supported, nor are emulator or device tests.

## iOS simulator

```sh
./gradlew :shared:testMutant -Pkomutant.targets=iosSimulatorArm64
```

Requires Apple Silicon, Xcode, an iOS simulator runtime, and a simulator device (it does not need to be booted):

- Install a missing runtime: `xcodebuild -downloadPlatform iOS`
- If `xcrun simctl list devices available` lists no device, add one in Xcode under **Window > Devices and Simulators**.

Because `testMutant` runs every runnable target by default, it fails on a Mac with an `iosSimulatorArm64` target and no simulator. Exclude it with `platforms` when running without one.

## Source files

```kotlin
komutant {
    include("**/domain/**")
    exclude("**/generated/**")
}
```

Patterns are case-sensitive, use Gradle's [`include` and `exclude` syntax](https://docs.gradle.org/current/userguide/working_with_files.html#sec:filtering_files), apply to all targets, and match paths relative to the module directory (for example, `src/commonMain/kotlin/domain/Price.kt`).

## Diff mode

Limit mutations to Kotlin files added or modified since a branch's merge base (including uncommitted and untracked files):

```sh
./gradlew testMutant -Pkomutant.diffBase=origin/main
```

- File selection applies to entire files; `include` and `exclude` still apply.
- Fails if Git history back to the merge base is missing. In GitHub Actions, set `fetch-depth: 0` on `actions/checkout`.

## Excluding tests

```kotlin
komutant {
    excludedTests.add("com.example.LargeFileTest")
    excludedTests.add("*.CsvTest.readsManyRows*")
}
```

Patterns follow Gradle's [test filter syntax](https://docs.gradle.org/current/userguide/java_testing.html#test_filtering) and apply to all targets.

- Start each pattern with a package name or `*.` so Kotlin/Native can match it.
- For nested classes, use `*` between class names (for example, `com.example.CsvTest*Large.readsManyRows`).
- Exclude the whole class for Kotest specs, and for JUnit `@Nested` classes on Gradle 9.3.0.

## Operators and excluded calls

```kotlin
import com.jsoizo.komutant.MutationOperator

komutant {
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedOperators.add(MutationOperator.BOOLEAN_LITERAL)
    excludedCalls.add("com.example.Logger.debug")
    excludedCalls.add("com.example.metrics.*")
}
```

See [operators at a glance](mutations.md#operators-at-a-glance) for the mapping between `MutationOperator` constants and mutation behavior.

For `excludedCalls`:

- Use qualified names; `*` matches any text, including dots.
- Include the package for extension functions (`kotlin.collections.sort`) and the object name for companion methods (`com.example.Service.Companion.audit`).
- Use the underlying type name for typealiases (for example, `java.lang.StringBuilder` on the JVM).
- Arguments are still mutated; only skipping the call is prevented.

## Fail-fast

```kotlin
komutant {
    failFast = true
}
```

Stops each mutant run after the first failed test. Override per run with `-Pkomutant.failFast=true` or `-Pkomutant.failFast=false`. The baseline always runs all selected tests.

## Previewing a run

```sh
./gradlew planMutant
```

Builds mutants and runs the baseline without testing any mutants, then prints per-file mutant counts and the slowest baseline tests. Accepts the same options as `testMutant` and leaves the previous report unchanged.

## Timeouts

| Run | Default limit |
| --- | --- |
| Compile, link, Kotlin/Native toolchain download | None |
| Initial and final baselines | 900 seconds |
| Mutant run (after reaching the mutation) | `3 × baseline + 10s` |
| Mutant run (before reaching the mutation) | `180s`, or the limit above if longer |

Override the baseline limit in `komutant { baselineTimeoutSeconds = 1800 }` or with `-Pkomutant.baselineTimeoutSeconds=<seconds>`.

Override both mutant timeout phases with a fixed value using `-Pkomutant.timeoutSeconds=<seconds>`.
