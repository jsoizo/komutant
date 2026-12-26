# Use the compiler plugin directly

Resolve `com.jsoizo:kotlin-mutation-compiler-<Kotlin major.minor>:<release>` from Maven Central (e.g. Kotlin 2.4.21 uses `kotlin-mutation-compiler-2.4`). For local builds, run `./gradlew publishLocalPlugins` and resolve from `build/compiler-repo`.

Extract both runtime sources from the JAR into the build directory and compile them with the code under instrumentation in the same target compilation:

| Target | Entries under `com/jsoizo/mutation/runtime/` |
| --- | --- |
| JVM | `common.kt`, `jvm.kt` |
| macOS Arm64 | `common.kt`, `macosArm64.kt` |

Pass these compiler options (absolute paths):

```text
-Xplugin=/path/to/compiler-plugin.jar
-P plugin:com.jsoizo.kotlin-mutation:manifest=/path/to/mutations.json
-P plugin:com.jsoizo.kotlin-mutation:sourceRoot=/path/to/project
-P plugin:com.jsoizo.kotlin-mutation:buildRoot=/path/to/project/build
```

`manifest` names the output file for mutation IDs and locations. `sourceRoot` sets relative source paths; sources under `buildRoot` (e.g. generated code and extracted runtime sources) are skipped. Because the Kotlin compiler splits `-P` values on commas, escape commas as `%2C` and percent signs as `%25`.

Set `KOTLIN_MUTATION_HITS` to an existing writable directory for every run (otherwise reaching a mutation fails the test). Run with `KOTLIN_MUTATION_ID=0` for coverage, or a positive manifest ID to activate that mutant. See [Mutation specification](mutations.md) for operators and result semantics.
