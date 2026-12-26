# Kotlin Mutation

A Gradle plugin for mutation testing Kotlin Multiplatform (KMP) and Kotlin/JVM projects. The `testMutant` task changes one expression at a time and reports whether `jvm` and `macosArm64` tests detect each mutation. See [operators at a glance](docs/mutations.md#operators-at-a-glance) in the [mutation specification](docs/mutations.md) for all rules.

## Try the sample

Requires JDK 25 (JVM-only runs work with JDK 17). `macosArm64` requires Apple Silicon with Xcode Command Line Tools.

```sh
./gradlew testMutant # add -Pmutation.targets=jvm for JVM only
```

Open `sample/build/mutation/report.html` when done. On macOS Arm64, changing `fitsCarryOn(11)` to `fitsCarryOn(10)` in [`CarryOnTest.kt`](sample/src/macosArm64Test/kotlin/CarryOnTest.kt) and rerunning flips `fitsCarryOn` from `SURVIVED` to `KILLED`.

## Use the plugin in your project

Not published to a remote repository; build and install to `mavenLocal()` from source. Supports stable releases of the Kotlin lines below and rejects others. Other build tools can [use the compiler plugin directly](docs/compiler-plugin.md).

| Kotlin line | Tested Kotlin / Gradle versions |
| --- | --- |
| 2.3 | 2.3.10 (Gradle 9.9.4), 2.3.21 (Gradle 9.3.0) |
| 2.4 | 2.4.10 (Gradle 9.9.4), 2.4.21 (Gradle 9.9.4) |
| 2.5 | 2.5.0 (Gradle 9.9.4) |

All pairs are tested on JVM; 2.3.21, 2.4.21, and 2.5.0 are also tested on macOS Arm64. Other patch releases in these lines are supported but untested.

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
       id("com.jsoizo.kotlin-mutation") version "0.1.0-SNAPSHOT"
   }
   ```

   Kotlin/JVM modules expose a single `jvm` target backed by the `test` task.

4. Add `mavenLocal()` to dependency repositories so `testMutant` can resolve the compiler plugin.
5. Run `./gradlew testMutant` (or `./gradlew :shared:testMutant`). Output is written to `build/mutation/report.html` and `build/mutation/report.json` in that module.

### Choose source files

All module Kotlin sources are mutated by default. Filter with patterns in `build.gradle.kts`:

```kotlin
mutation {
    include("**/domain/**")
    exclude("**/generated/**")
}
```

- `include` restricts mutations to matching files; `exclude` takes precedence. Use either or both.
- Patterns follow Gradle's [`include` and `exclude`](https://docs.gradle.org/current/userguide/working_with_files.html#sec:filtering_files) syntax, are case-sensitive, apply to all targets, and match paths relative to the module directory (e.g. `src/commonMain/kotlin/domain/Price.kt`), not package names.
- `testMutant` warns if an `include` pattern matches no file in any target; unmatched `exclude` patterns do not warn.

### Mutate only changed files

Pass the target branch:

```sh
./gradlew testMutant -Pmutation.diffBase=origin/main
```

- Runs mutations in Kotlin files added or modified since the merge base of `HEAD` and `origin/main` (including uncommitted and untracked files; excluding gitignored files and submodules). Renames count as added.
- Runs every mutation in each changed file, not just changed lines. `include`/`exclude` still apply.
- No changed Kotlin files in the module: succeeds without compiling or running tests. Changed files with no mutations: runs only the baseline (failing if it fails). Both are noted in the log and `report.html`.
- Test-only or build-script-only changes run no mutations (e.g. removing an assertion is not detected).

Fails if Git history to the merge base is missing. In GitHub Actions, fetch full history:

```yaml
- uses: actions/checkout@v7
  with:
    fetch-depth: 0
```

### Exclude slow tests

```kotlin
mutation {
    excludedTests.add("com.example.LargeFileTest")
    excludedTests.add("*.CsvTest.readsManyRows*")
}
```

Patterns follow Gradle's [test filter](https://docs.gradle.org/current/userguide/java_testing.html#test_filtering) syntax and apply to all targets. Start each with a package name or `*.` (Kotlin/Native does not match bare class names). `jvmTest`/`test` still run these tests; mutations detected only by excluded tests become `SURVIVED` or `NO_COVERAGE`.

### Select operators and exclude calls

All [mutation operators](docs/mutations.md#operators-at-a-glance) are enabled by default:

```kotlin
import com.jsoizo.mutation.MutationOperator

mutation {
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedOperators.add(MutationOperator.BOOLEAN_LITERAL)
    excludedCalls.add("com.example.Logger.debug")
    excludedCalls.add("com.example.metrics.*")
}
```

- Applies to all targets. Empty `includedOperators` enables every operator; `excludedOperators` takes precedence.
- `excludedCalls` takes qualified function names (`*` matches any text, including dots) and matches overrides on class/interface functions. Use package names for extensions (e.g. `kotlin.collections.sort`) and include the object name for companions (e.g. `com.example.Service.Companion.audit`). Type aliases do not match (on JVM, use `java.lang.StringBuilder`, not `kotlin.text.StringBuilder`).
- `excludedCalls` prevents only skipping the call; arguments are still mutated. Unmatched patterns do not warn.

### Stop at the first failed test

Enable in `build.gradle.kts`, or override per run with `-Pmutation.failFast=true` / `false`:

```kotlin
mutation {
    failFast = true
}
```

Off by default because it stops before listing every killing test. The baseline still runs all tests. A `TIMEOUT` can become `KILLED` if a test fails before another hangs.

## Read the results

Each row in `report.html` represents one mutation (location, source line, operator, `original → replacement`, and status per target). Distinct mutations at the same position get separate rows.

| Status | Meaning |
| --- | --- |
| `KILLED` | At least one test failed, or the test process crashed after reaching the mutation. Lists failing tests (incomplete with [`failFast`](#stop-at-the-first-failed-test)), or a reason if none was recorded. |
| `SURVIVED` | All tests passed. Notes if the test set differs from the baseline. |
| `NO_COVERAGE` | Baseline never reached a state where the mutation could change behavior. See [Reached mutants](docs/mutations.md#reached-mutants). |
| `ABSENT` | Not in this target's manifest. |
| `ERROR` | Baseline failed, Gradle failed after tests passed (e.g. in `doLast`), mutation sites changed mid-run, or manifest, hit markers, or test XML were missing, invalid, or inconsistent. See logs in `build/mutation/<target>/`. |
| `TIMEOUT` | Reached the mutation and exceeded the time limit (counts as detected). A timed-out baseline also has status `TIMEOUT` and fails the task. |

The task fails if the baseline fails, the final baseline fails, or any mutation ends in `ERROR`. `SURVIVED` and `TIMEOUT` do not fail the build. For precedence rules, see [Status](docs/mutations.md#status).

When any mutation is detected, the plugin reruns the unmutated tests as a final baseline to check for leftover state (e.g. created files). A failure fails the task and warns that `KILLED` and `TIMEOUT` results may be wrong.

### Time limits

Kover is disabled for baseline and mutation test runs. See [How mutants are tested](docs/mutations.md#how-mutants-are-tested) for the execution flow.

| Gradle run | Default time limit |
| --- | --- |
| Compile and link (including Kotlin/Native toolchain download) | None |
| Baseline (initial and final) | 900 seconds |
| Mutation, after reaching the mutation | 3 × baseline duration + 10 seconds |
| Mutation, until reaching the mutation | 180 seconds, or the limit above if longer |

Raise the baseline limit (does not affect mutation limits) in `build.gradle.kts` or with `-Pmutation.baselineTimeoutSeconds=<seconds>`:

```kotlin
mutation {
    baselineTimeoutSeconds = 1800
}
```

Pass `-Pmutation.timeoutSeconds=<seconds>` to set a fixed per-phase limit for mutations (both before and after reaching the mutation) without changing baseline limits. Raise it if slow tests cause `TIMEOUT` or `ERROR` (`Gradle exceeded …`).

### JSON report

- **Top level:** `schemaVersion` (`1`), `targets`, and any configured `includedFiles`, `excludedFiles`, `excludedTests`, `includedOperators`, `excludedOperators`, and `excludedCalls`. With [`-Pmutation.diffBase`](#mutate-only-changed-files), `diff` records `base` and `mergeBase` (`targets` is empty if no Kotlin file changed).
- **Each target:** `baseline` (or `manifestError` if loading failed), `mutants`, optional `finalBaseline`, and `skippedSources` (sources outside the module directory).
- **Each mutant:**

| Field | Meaning |
| --- | --- |
| `id` | Target-local numeric ID (the same mutation may differ across targets). |
| `file` | Source path relative to the module directory. |
| `line`, `column`, `endLine`, `endColumn` | 1-based start/end position (`endColumn` is exclusive). |
| `mutatorName` | Category (e.g. `EqualityOperator`), following [Stryker mutator names](https://stryker-mutator.io/docs/mutation-testing-elements/supported-mutators/) where applicable. Unlike Stryker, `LogicalOperator` keeps one operand instead of swapping `&&` and `\|\|`. |
| `original`, `replacement` | Expression source text before and after mutation (e.g. `a < b`, `a <= b`). |
| `status` | `KILLED`, `SURVIVED`, `NO_COVERAGE`, `ERROR`, or `TIMEOUT`. (`ABSENT` appears only in `report.html`.) |
| `reason`, `log`, `failedTests` | Optional run details (omitted when inapplicable). `log` is relative to `report.json`. |

## Limitations

- JVM and macOS Arm64 targets only.
- Unix hosts only.
- One `testMutant` run per checkout at a time. Do not edit the module mid-run; changes that leave mutation sites unchanged (e.g. test edits) may go undetected.
- Some code produces no mutations (e.g. `const val` initializers, smart-cast checks); see the [mutation specification](docs/mutations.md).

## License

[MIT](LICENSE)
