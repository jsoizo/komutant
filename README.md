# Komutant

A Gradle plugin for mutation testing Kotlin Multiplatform and Kotlin/JVM projects. Runs `testMutant` against JVM tests, Android host tests, macOS Arm64 tests, and iOS simulator tests.

See [mutation operators](docs/mutations.md#operators-at-a-glance) for what gets mutated, and [compiler plugin docs](docs/compiler-plugin.md) if you are not using Gradle.

## Requirements

| Kotlin | Gradle |
| --- | --- |
| 2.3.10, 2.4.10, 2.4.21, 2.5.0 | 9.9.4 |
| 2.3.21 | 9.3.0 |

- Stable Kotlin 2.3, 2.4, and 2.5 releases on Unix hosts.
- JDK 25 (JDK 17 works for JVM-only runs).
- Android host tests: Android SDK (`com.android.kotlin.multiplatform.library`; AGP 9.5 requires Gradle 9.6+, AGP 8.13 requires Gradle < 9.6). No emulator or device required.
- `macosArm64`: Apple Silicon and Xcode Command Line Tools.
- `iosSimulatorArm64`: Apple Silicon, Xcode, an iOS simulator runtime, and a simulator device (does not need to be booted).

## Quick start

Publish this snapshot to `mavenLocal()` from this repository:

```sh
./gradlew :publishToMavenLocal :compiler:publishToMavenLocal
```

Add `mavenLocal()` to `pluginManagement.repositories` in `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        mavenLocal()
        gradlePluginPortal()
        mavenCentral()
    }
}
```

Add `mavenLocal()` to dependency repositories in the module, and apply the plugin in `build.gradle.kts`:

```kotlin
plugins {
    kotlin("multiplatform") version "2.5.0" // or kotlin("jvm")
    id("com.jsoizo.komutant") version "0.1.0-SNAPSHOT"
}
```

Preview the run with `planMutant`, then run `testMutant`:

```sh
./gradlew planMutant          # or :shared:planMutant
./gradlew testMutant          # or :shared:testMutant
```

`planMutant` compiles the mutants and runs the baseline without testing any mutants, then prints per-file mutant counts and the slowest baseline tests. Use it to pick targets or exclude slow tests before a long `testMutant` run.

Reports are written to `<module>/build/komutant/report.html` and `report.json`.

## Platforms

By default, `planMutant` and `testMutant` run every supported target that can execute on the current host. Restrict them with `platforms` in `build.gradle.kts`, or override for a single run with `-Pkomutant.targets=<names>`:

```kotlin
import com.jsoizo.komutant.MutationPlatform

komutant {
    platforms.add(MutationPlatform.JVM)
}
```

### Android host tests

For modules applying `com.android.kotlin.multiplatform.library`, opt in to host tests and add host-only dependencies inside `configureEach`:

```kotlin
komutant {
    enableAndroidHostTests.set(true)
}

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

`check` and `allTests` are unaffected. `com.android.library` with `androidTarget()` and emulator/device tests are not supported.

### iOS simulator

```sh
./gradlew :shared:planMutant -Pkomutant.targets=iosSimulatorArm64
./gradlew :shared:testMutant -Pkomutant.targets=iosSimulatorArm64
```

If the runtime is missing, run `xcodebuild -downloadPlatform iOS`. If `xcrun simctl list devices available` lists no device, add one in Xcode under **Window > Devices and Simulators**. Because `testMutant` uses every runnable target by default, it fails on a Mac with an `iosSimulatorArm64` target and no simulator unless you exclude it via `platforms`.

## Configuration

Configure the plugin with the `komutant` block (see [`MutationExtension`](src/main/kotlin/com/jsoizo/komutant/MutationExtension.kt)):

```kotlin
import com.jsoizo.komutant.MutationOperator
import com.jsoizo.komutant.MutationPlatform

komutant {
    platforms.add(MutationPlatform.JVM)
    include("**/domain/**")
    exclude("**/generated/**")
    excludedTests.add("*.SlowTest")
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedOperators.add(MutationOperator.BOOLEAN_LITERAL)
    excludedCalls.add("com.example.Logger.debug")
    failFast = true
    baselineTimeoutSeconds = 1800
}
```

Key gotchas:

- `include` / `exclude` patterns are case-sensitive, Gradle file-filter syntax, relative to the module directory.
- `excludedTests` patterns follow Gradle test filter syntax. Start each with a package name or `*.` so Kotlin/Native can match it.
- `excludedCalls` uses qualified names (`*` matches any text including dots). Arguments are still mutated.
- `failFast` stops mutant runs at the first failure; the baseline still runs all selected tests.

| Flag | Purpose |
| --- | --- |
| `-Pkomutant.targets=<names>` | Override `platforms` with comma-separated target names (e.g. `jvm,macosArm64`). |
| `-Pkomutant.diffBase=<ref>` | Mutate only Kotlin files changed since the merge base with `<ref>`. In GitHub Actions, set `fetch-depth: 0` on `actions/checkout`. |
| `-Pkomutant.failFast=<bool>` | Override `failFast` for a single run. |
| `-Pkomutant.baselineTimeoutSeconds=<sec>` | Override the baseline timeout (default: `900`). |
| `-Pkomutant.timeoutSeconds=<sec>` | Fixed timeout for mutant runs (default: `3 × baseline + 10s` after reaching the mutation; `180s` or longer before). |

See [docs/usage.md](docs/usage.md) for nested classes, Kotest/JUnit `@Nested`, companion/extension/typealias names, and other details.

## Reports

`report.html` lists each mutation with its status per target. `report.json` follows [`schemas/report-v1.schema.json`](schemas/report-v1.schema.json) (`https://raw.githubusercontent.com/jsoizo/komutant/main/schemas/report-v1.schema.json`).

| Status | Meaning |
| --- | --- |
| `KILLED` | At least one test failed, or the test process crashed after reaching the mutation. |
| `SURVIVED` | All tests passed. |
| `NO_COVERAGE` | The baseline never reached a state where the mutation could change behavior. |
| `TIMEOUT` | Exceeded the time limit after reaching the mutation (counts as detection). |
| `ERROR` | Baseline failed, Gradle failed outside tests, mutation sites changed, or run data was invalid. See `build/komutant/<target>/`. |
| `ABSENT` | Not present in this target's manifest (`report.html` only). |

The task fails if either baseline fails or any mutation ends in `ERROR`. See [docs/mutations.md](docs/mutations.md#how-mutants-are-tested) for execution flow and [status precedence](docs/mutations.md#status).

## Samples

- [KMP (`jvm`, `macosArm64`)](samples/kmp/README.md): `./gradlew testMutant`
- [Android host tests](samples/android/README.md): `./gradlew testMutantAndroid`
- [iOS simulator](samples/ios/README.md): `./gradlew testMutantIos`

## Limitations

- Supports JVM, Android host tests, `macosArm64`, and `iosSimulatorArm64` only.
- Unix hosts only.
- Run one `testMutant` or `planMutant` at a time per checkout, and avoid editing the module while it runs.

## License

[MIT](LICENSE)
