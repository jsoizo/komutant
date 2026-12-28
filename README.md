# Komutant

A Gradle plugin for mutation testing Kotlin Multiplatform and Kotlin/JVM projects. The `testMutant` task changes one expression at a time and reports whether JVM tests, Android host tests, and tests on macOS Arm64 and the iOS simulator detect each mutation.

<a name="mutations"></a>

See the [list of mutation operators](docs/mutations.md#operators-at-a-glance).

## Try the samples

The [KMP sample](samples/kmp) runs on the JVM and macOS Arm64. Use JDK 25. For JVM-only runs, JDK 17 also works. The `macosArm64` target requires Apple Silicon and Xcode Command Line Tools.

```sh
./gradlew testMutant
```

For JVM only, run `./gradlew testMutant -Pkomutant.targets=jvm`.

Open `samples/kmp/build/komutant/report.html`. On Apple Silicon, change `fitsCarryOn(11)` to `fitsCarryOn(10)` in [`CarryOnTest.kt`](samples/kmp/src/macosArm64Test/kotlin/CarryOnTest.kt) and rerun the task. The `macosArm64` status for `weight < 10 → weight <= 10` changes from `SURVIVED` to `KILLED`.

For Android host tests, run `./gradlew testMutantAndroid`. The [Android sample](samples/android) needs the Android SDK, but no emulator or device. Open `samples/android/build/komutant/report.html`.

For the [iOS sample](samples/ios), run `./gradlew testMutantIos` on Apple Silicon with Xcode and an [iOS simulator](#test-ios-code). Open `samples/ios/build/komutant/report.html`.

## Use the plugin in your project

Install this snapshot from source to `mavenLocal()`. For other build tools, see [how to use the compiler plugin directly](docs/compiler-plugin.md).

| Tested Kotlin versions | Gradle version |
| --- | --- |
| 2.3.10, 2.4.10, 2.4.21, 2.5.0 | 9.9.4 |
| 2.3.21 | 9.3.0 |

The plugin supports stable Kotlin 2.3, 2.4, and 2.5 releases. CI tests each pair on the JVM, tests Android host tests with Android Gradle plugin 9.5.3 on every version but Kotlin 2.3.21, and tests Kotlin 2.3.21, 2.4.21, and 2.5.0 on macOS Arm64 and the iOS simulator.

1. In this repository, run `./gradlew :publishToMavenLocal :compiler:publishToMavenLocal`.
2. Add `mavenLocal()` to `pluginManagement.repositories` in `settings.gradle.kts`:

   ```kotlin
   pluginManagement {
       repositories {
           mavenLocal()
           gradlePluginPortal()
           mavenCentral()
       }
   }
   ```

3. Apply the plugin in the module's `build.gradle.kts`:

   ```kotlin
   plugins {
       kotlin("multiplatform") version "2.5.0" // or kotlin("jvm")
       id("com.jsoizo.komutant") version "0.1.0-SNAPSHOT"
   }
   ```

   Kotlin/JVM modules expose a single `jvm` target backed by the `test` task.

4. Add `mavenLocal()` to dependency repositories so `testMutant` can resolve the compiler plugin.
5. Run `./gradlew testMutant`. For a `shared` subproject, run `./gradlew :shared:testMutant`. Find `report.html` and `report.json` in the module's `build/komutant/` directory.

### Choose platforms

By default, `testMutant` and `planMutant` use every supported target that can run on the current host. Set `platforms` in the module's `build.gradle.kts` to restrict both tasks to specific platforms.

```kotlin
import com.jsoizo.komutant.MutationPlatform

komutant {
    platforms.add(MutationPlatform.JVM)
}
```

`MutationPlatform.JVM` selects all JVM targets, including custom names such as `jvm("desktop")`. Use `MutationPlatform.ANDROID` for [Android host tests](#test-android-code) and `MutationPlatform.MACOS_ARM64` for macOS Arm64 targets. Use `MutationPlatform.IOS_SIMULATOR_ARM64` for [`iosSimulatorArm64` targets](#test-ios-code). Both Native platforms run only on Apple Silicon. If some selected platforms have no runnable target in the module, the task logs which platforms it skips. If none has a runnable target, the task fails.

For Kotlin/Native test availability by target and host, see the **Running tests** column in [Kotlin/Native supported targets and hosts](https://kotlinlang.org/docs/native-target-support.html#target-tiers).

To select exact target names for a run, pass `-Pkomutant.targets=desktop,macosArm64`. The task uses these names without reading `platforms`. Each name must identify a supported target that can run on the current host.

### Test Android code

If your module applies `com.android.kotlin.multiplatform.library`, add this to its `build.gradle.kts` to run `commonTest` and `androidHostTest` on the host JVM during mutation testing:

```kotlin
komutant {
    enableAndroidHostTests.set(true)
}
```

This option is off by default. When enabled, `testMutant` and `planMutant` create the host test compilation in a separate Gradle build. Even if you run `check` or `allTests` in the same invocation, they run their usual tests. The Android Gradle plugin may warn that host tests are disabled in the main build. This is expected.

Use `configureEach` for host-only dependencies. Gradle will add them when the worker creates the `androidHostTest` source set:

```kotlin
kotlin.sourceSets.configureEach {
    if (name == "androidHostTest") {
        dependencies { implementation(kotlin("test-junit")) }
    }
}
```

To select only Android for a run, pass `-Pkomutant.targets=android`:

```sh
./gradlew :shared:planMutant -Pkomutant.targets=android
./gradlew :shared:testMutant -Pkomutant.targets=android
```

Android Gradle plugin 9.5 needs Gradle 9.6 or later. Version 8.13 also works, but not with Gradle 9.6 or later.

Modules that combine `com.android.library` with `androidTarget()` are not supported. Neither are tests that run on an emulator or device.

### Test iOS code

The plugin runs mutations against the tests of an `iosSimulatorArm64` target:

```sh
./gradlew :shared:testMutant -Pkomutant.targets=iosSimulatorArm64
```

The tests need Apple Silicon, Xcode, an iOS simulator runtime, and a simulator device. You do not need to boot the device. If the runtime is missing, install it with `xcodebuild -downloadPlatform iOS`. If `xcrun simctl list devices available` shows no device, add one in Xcode under **Window > Devices and Simulators**.

Because `testMutant` uses every target by default, it fails if the module has this target but the Mac has no simulator. To leave the target out, [choose platforms](#choose-platforms).

### Preview a run

See how many mutants would run in each file before you start a long run:

```sh
./gradlew planMutant
```

```text
jvm: 142 mutants to run, 18 without coverage
  61 (43%)  src/commonMain/kotlin/domain/Price.kt
  48 (34%)  src/commonMain/kotlin/log/Formatter.kt
  33 (23%)  src/commonMain/kotlin/domain/Order.kt
jvm: slowest tests in the baseline
  1.204s  com.example.LargeFileTest.parsesLargeFile
  0.310s  com.example.CsvTest.readsManyRows
```

- The task builds the mutants and runs the baseline, but tests no mutants. It accepts the same options as `testMutant` and leaves the last report unchanged.
- Each mutant runs the same tests, so the counts show the relative cost of each file. Mutants that time out take much longer.
- The list shows up to 10 tests with their times in one baseline run, which can vary. A parameterized or repeated test shows the sum of its runs. Setup in `@BeforeAll` or in property initializers of the test class is not included.
- Kotlin/Native shows no times because the Kotlin Gradle plugin does not record them reliably.
- Use the names in `excludedTests` to [exclude slow tests](#exclude-slow-tests). Then run `planMutant` again and compare the count without coverage. Even if it is unchanged, more mutants may survive.

### Choose source files

By default, the plugin looks for mutations in the target's `main` compilation. Filter source files in `build.gradle.kts`:

```kotlin
komutant {
    include("**/domain/**")
    exclude("**/generated/**")
}
```

- `include` restricts mutations to matching files. `exclude` takes precedence. Use either or both.
- Patterns use Gradle's [`include` and `exclude` syntax](https://docs.gradle.org/current/userguide/working_with_files.html#sec:filtering_files). They are case-sensitive and apply to all targets. Use paths relative to the module directory, such as `src/commonMain/kotlin/domain/Price.kt`.
- For file patterns, `testMutant` warns only about an `include` that matches no files in any target.

### Mutate only changed files

Pass the branch you plan to merge into:

```sh
./gradlew testMutant -Pkomutant.diffBase=origin/main
```

- The task selects added and modified Kotlin files since the merge base of `HEAD` and `origin/main`. It counts renames as additions and includes uncommitted and untracked files. It skips ignored files and submodules.
- Selection applies to entire files. The `include` and `exclude` patterns still apply.
- If no Kotlin files changed in the module, the task skips compilation and tests. If changed files contain no mutations, it runs only the baseline. The log and report show when no mutations were selected.
- Changes limited to tests or build scripts do not select mutations.

Fails if Git history to the merge base is missing. In GitHub Actions, fetch full history:

```yaml
- uses: actions/checkout@v7
  with:
    fetch-depth: 0
```

### Exclude slow tests

```kotlin
komutant {
    excludedTests.add("com.example.LargeFileTest")
    excludedTests.add("*.CsvTest.readsManyRows*")
}
```

Patterns follow Gradle's [test filter syntax](https://docs.gradle.org/current/userguide/java_testing.html#test_filtering) and apply to all targets. Start each with a package name or `*.` so Kotlin/Native can match it. Ordinary test tasks still run excluded tests. Mutations detected only by excluded tests become `SURVIVED` or `NO_COVERAGE`.

- For a nested class, use `*` between the class names, as in `com.example.CsvTest*Large.readsManyRows`. The pattern then matches on all targets.
- Exclude the whole class for Kotest specs, and with Gradle 9.3.0 for JUnit `@Nested` classes. Patterns for a single test do not match there.

### Select operators and exclude calls

Use the `komutant` block to select operators or keep calls from being skipped:

```kotlin
import com.jsoizo.komutant.MutationOperator

komutant {
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedOperators.add(MutationOperator.BOOLEAN_LITERAL)
    excludedCalls.add("com.example.Logger.debug")
    excludedCalls.add("com.example.metrics.*")
}
```

- The settings apply to all targets. Leave `includedOperators` empty to select every operator. `excludedOperators` removes operators from that selection.
- `excludedCalls` takes qualified function names. `*` matches any text, including dots. Listing a class or interface method also matches its overrides. Include the package for extension functions, such as `kotlin.collections.sort`, and the object name for companion methods, such as `com.example.Service.Companion.audit`. Use the underlying type name for aliases, such as `java.lang.StringBuilder` on the JVM.
- `excludedCalls` prevents only skipping the call; arguments are still mutated. Unmatched patterns do not warn.

### Stop at the first failed test

Enable `failFast` in `build.gradle.kts`. For one run, pass `-Pkomutant.failFast=true` or `-Pkomutant.failFast=false`:

```kotlin
komutant {
    failFast = true
}
```

`failFast` is off by default so the report can list every failing test. The baseline ignores this setting. With `failFast` on, a failed test can kill a mutation before a later test hangs.

## Read the results

Each row in `report.html` shows one mutation's location, operator, replacement, and status per target. Mutations at the same position get separate rows.

The report updates as each target finishes. If the run stops early, the HTML report marks the saved results as incomplete and lists the targets without results.

| Status | Meaning |
| --- | --- |
| `KILLED` | At least one test failed, or the test process crashed after reaching the mutation. The report lists the recorded failures or gives a reason if it recorded none. |
| `SURVIVED` | All tests passed. Notes if the test set differs from the baseline. |
| `NO_COVERAGE` | Baseline never reached a state where the mutation could change behavior. See [Reached mutants](docs/mutations.md#reached-mutants). |
| `ABSENT` | Not in this target's manifest. |
| `ERROR` | The baseline failed, Gradle failed outside the tests, mutation sites changed, or run data was missing, invalid, or inconsistent. See `build/komutant/<target>/` for logs. |
| `TIMEOUT` | The run reached the mutation and exceeded the time limit, which counts as detection. A baseline timeout fails the task. |

The task fails if either baseline fails or any mutation ends in `ERROR`. See [status precedence](docs/mutations.md#status).

After detecting any mutation, the plugin reruns tests without mutations. If this final baseline fails, `KILLED` and `TIMEOUT` results may be unreliable.

### Time limits

Kover is disabled for baseline and mutation test runs. See [How mutants are tested](docs/mutations.md#how-mutants-are-tested) for the execution flow.

| Gradle run | Default time limit |
| --- | --- |
| Compile, link, and download the Kotlin/Native toolchain | None |
| Initial and final baselines | 900 seconds |
| Mutation, after reaching the mutation | 3 × baseline duration + 10 seconds |
| Mutation, until reaching the mutation | 180 seconds, or the limit above if longer |

Raise the baseline limit in `build.gradle.kts` or with `-Pkomutant.baselineTimeoutSeconds=<seconds>`:

```kotlin
komutant {
    baselineTimeoutSeconds = 1800
}
```

Set `-Pkomutant.timeoutSeconds=<seconds>` to give each mutation phase the same fixed limit. The timer starts again when execution reaches the mutation. Raise it if slow tests cause `TIMEOUT` or an `ERROR` with the message `Gradle exceeded …`.

### JSON report

[`report-v1.schema.json`](schemas/report-v1.schema.json) is a JSON Schema for `report.json`. Tools can load it from this URL:

```text
https://raw.githubusercontent.com/jsoizo/komutant/main/schemas/report-v1.schema.json
```

`schemaVersion` increases if a field is removed or renamed, if its type or whether it is required changes, or if a required field or a `status` is added. New optional fields and new `mutatorName` values do not increase it, so tools should ignore fields and accept mutator names that they do not know.

- The top level contains `schemaVersion` set to `1` and a `targets` object keyed by target name. It also records any configured `includedFiles`, `excludedFiles`, `excludedTests`, `includedOperators`, `excludedOperators`, and `excludedCalls`.
- `requestedTargets` lists the selected runnable target names in execution order. `complete` is `true` if every selected target has a result, including targets that failed.
- In [diff mode](#mutate-only-changed-files), `diff.base` holds the supplied ref and `diff.mergeBase` holds the merge base commit hash. If no Kotlin source file changed in the module, `targets` is empty and `complete` is `true`.
- Each target contains a `mutants` array and either a `baseline` result or `manifestError`. When present, `finalBaseline` records the last run without mutations, and `skippedSources` lists sources outside the module directory.

| Mutant field | Meaning |
| --- | --- |
| `id` | Numeric ID unique within the target. IDs may differ between targets for the same mutation. |
| `file` | Source path relative to the module directory. |
| `line`, `column`, `endLine`, `endColumn` | Start and end positions numbered from 1. `endColumn` is exclusive. |
| `mutatorName` | Category such as `EqualityOperator`. Follows [Stryker mutator names](https://stryker-mutator.io/docs/mutation-testing-elements/supported-mutators/) where applicable. See [the operator list](docs/mutations.md#operators-at-a-glance) for the corresponding behavior. |
| `original`, `replacement` | Expression source text before and after mutation. |
| `status` | `KILLED`, `SURVIVED`, `NO_COVERAGE`, `ERROR`, or `TIMEOUT`. `ABSENT` appears only in `report.html`. |
| `reason`, `log`, `failedTests` | Optional run details. `log` is relative to `report.json`. |

## Limitations

- JVM, Android host test, macOS Arm64, and `iosSimulatorArm64` targets only.
- Unix hosts only.
- Run only one `testMutant` or `planMutant` at a time per checkout. Avoid editing the module during a run. The plugin may miss changes that leave mutation sites unchanged, such as edits to tests.

## License

[MIT](LICENSE)
