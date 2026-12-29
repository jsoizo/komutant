# Komutant

A Gradle plugin for mutation testing Kotlin Multiplatform and Kotlin/JVM projects. Runs `testMutant` against JVM tests, Android host tests, Linux x86-64 tests, Windows x64 tests, macOS Arm64 tests, and iOS, tvOS, and watchOS simulator tests.

See [mutation operators](docs/mutations.md#operators-at-a-glance) for what gets mutated, and [compiler plugin docs](docs/compiler-plugin.md) if you are not using Gradle.

## Requirements

| Kotlin | Gradle |
| --- | --- |
| 2.3.10, 2.4.10, 2.4.21, 2.5.0 | 9.9.4 |
| 2.3.21 | 9.3.0 |

- Stable Kotlin 2.3, 2.4, and 2.5 releases on Unix hosts. On Windows x64, only `jvm` and `mingwX64` targets with Kotlin 2.5.0, Gradle 9.9.4, and JDK 25.
- JDK 25 (JDK 17 works for JVM-only runs).
- Android host tests: Android SDK (`com.android.kotlin.multiplatform.library`; AGP 9.5 requires Gradle 9.6+, AGP 8.13 requires Gradle < 9.6). No emulator or device required.
- `linuxX64` requires a Linux x86-64 host.
- `mingwX64` requires a Windows x64 host.
- `macosArm64`: Apple Silicon and Xcode Command Line Tools.
- `iosSimulatorArm64`, `tvosSimulatorArm64`, and `watchosSimulatorArm64`: Apple Silicon, Xcode, and a simulator runtime and device for each target you run.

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
./gradlew planMutant
./gradlew testMutant
```

`planMutant` compiles the mutants and runs the baseline without testing any mutants, prints per-file mutant counts and the slowest baseline tests, and leaves the previous report unchanged. Use it to pick targets or exclude slow tests before a long `testMutant` run.

Reports are written to `<module>/build/komutant/report.html` and `report.json`.

### SNAPSHOT builds

On each push to `main`, when the `mutation` version in `gradle/libs.versions.toml` ends with `-SNAPSHOT`, the plugins are published to [Sonatype Central Portal Snapshots](https://central.sonatype.com/repository/maven-snapshots/). Snapshots are unstable and may change at any time.

Add the snapshot repository to `pluginManagement.repositories` for the Gradle plugin and to the module repositories for the compiler plugin, then apply the `-SNAPSHOT` version:

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        maven("https://central.sonatype.com/repository/maven-snapshots/") {
            mavenContent { snapshotsOnly() }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("multiplatform") version "2.5.0" // or kotlin("jvm")
    id("com.jsoizo.komutant") version "0.1.0-SNAPSHOT"
}

repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent { snapshotsOnly() }
    }
}
```

## Platforms

By default, `planMutant` and `testMutant` run every supported target that can execute on the current host. Restrict them with `platforms` in `build.gradle.kts`, or override for a single run with `-Pkomutant.targets=<names>`:

```kotlin
import com.jsoizo.komutant.MutationPlatform

komutant {
    platforms.add(MutationPlatform.JVM)
}
```

`MutationPlatform.JVM` selects all JVM targets, including custom names such as `jvm("desktop")`. For Kotlin/Native test availability by target and host, see the **Running tests** column in [Kotlin/Native supported targets and hosts](https://kotlinlang.org/docs/native-target-support.html#target-tiers).

### Android host tests

For modules applying `com.android.kotlin.multiplatform.library`, opt in to run `commonTest` and `androidHostTest` on the host JVM and add host-only dependencies inside `configureEach`:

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
./gradlew planMutant -Pkomutant.targets=android
./gradlew testMutant -Pkomutant.targets=android
```

`check` and `allTests` are unaffected. `com.android.library` with `androidTarget()` and emulator/device tests are not supported.

### Linux x86-64

On Linux x86-64, pass `-Pkomutant.targets=linuxX64` to select this target by name.

```sh
./gradlew planMutant -Pkomutant.targets=linuxX64
./gradlew testMutant -Pkomutant.targets=linuxX64
```

Use `platforms.add(MutationPlatform.LINUX_X64)` in the `komutant` block to select Linux x86-64 targets by platform, including targets with custom names.

### Windows x64

Declare `mingwX64()` in the `kotlin` block and run these commands in PowerShell.

```powershell
.\gradlew.bat planMutant '-Pkomutant.targets=mingwX64'
.\gradlew.bat testMutant '-Pkomutant.targets=mingwX64'
```

The mutation test worker uses a Gradle daemon, even with `org.gradle.daemon=false`. You can run both tasks with a standard Windows user account.

For `mingwX64`, the paths of `TEMP` and the Gradle user home can contain only characters in the Windows system code page. The project path has no such limit. After you change `TEMP`, run `.\gradlew.bat --stop`, because running daemons keep the old path.

### Apple simulators

Install the runtime for the target you want to test.

| Target | Install the runtime |
| --- | --- |
| `iosSimulatorArm64` | `xcodebuild -downloadPlatform iOS` |
| `tvosSimulatorArm64` | `xcodebuild -downloadPlatform tvOS` |
| `watchosSimulatorArm64` | `xcodebuild -downloadPlatform watchOS` |

Run `xcrun simctl list devices available`. If it lists no device for the target's runtime, add one in Xcode under **Window > Devices and Simulators**. The device can be shut down when Gradle starts.

Pass the target name to run one simulator at a time:

```sh
./gradlew planMutant -Pkomutant.targets=tvosSimulatorArm64
./gradlew testMutant -Pkomutant.targets=tvosSimulatorArm64
```

If the project declares a simulator target whose runtime is unavailable, select just the targets you can run with `-Pkomutant.targets` or `platforms`.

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

- **`include` / `exclude`:** Case-sensitive, Gradle [`include` and `exclude` syntax](https://docs.gradle.org/current/userguide/working_with_files.html#sec:filtering_files), relative to the module directory, applied to all targets.
- **`excludedTests`:** Gradle [test filter syntax](https://docs.gradle.org/current/userguide/java_testing.html#test_filtering), applied to all targets. Start each pattern with a package name or `*.` so Kotlin/Native can match it. For nested classes, use `*` between class names (for example, `com.example.CsvTest*Large.readsManyRows`). Exclude the whole class for Kotest specs, and for JUnit `@Nested` classes on Gradle 9.3.0.
- **`excludedCalls`:** Qualified names (`*` matches any text including dots), also matching overrides. Include the package for extension functions (`kotlin.collections.sort`), the object name for companion methods (`com.example.Service.Companion.audit`), and the underlying type name for typealiases (`java.lang.StringBuilder` on the JVM). Arguments are still mutated.
- **`failFast`:** Stops mutant runs at the first failure; the baseline still runs all selected tests.

| Flag | Purpose |
| --- | --- |
| `-Pkomutant.targets=<names>` | Override `platforms` with comma-separated target names (e.g. `jvm,macosArm64`). |
| `-Pkomutant.diffBase=<ref>` | Mutate only entire Kotlin files added or modified since the merge base with `<ref>`, including uncommitted and untracked files. Fails if history to the merge base is missing; in GitHub Actions, set `fetch-depth: 0` on `actions/checkout`. |
| `-Pkomutant.failFast=<bool>` | Override `failFast` for a single run. |
| `-Pkomutant.baselineTimeoutSeconds=<sec>` | Override the baseline timeout (default: `900`). |
| `-Pkomutant.timeoutSeconds=<sec>` | Fixed timeout for both mutant phases (default: `3 × baseline + 10s` after reaching the mutation; `180s` or longer before). Compile, link, and Kotlin/Native toolchain downloads have no limit. |

## Reports

`report.html` lists each mutation with its status per target. `report.json` follows [`schemas/report-v1.schema.json`](schemas/report-v1.schema.json).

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

- [KMP (`jvm`, `macosArm64`, `linuxX64`)](samples/kmp/README.md): `./gradlew testMutant`
- [Android host tests](samples/android/README.md): `./gradlew testMutantAndroid`
- [Apple simulators](samples/ios/README.md): `./gradlew testMutantIos`

## Limitations

- Run one `testMutant` or `planMutant` at a time per checkout, and avoid editing the module while it runs.

## License

[MIT](LICENSE)
