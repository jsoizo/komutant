# Use the compiler plugin directly

Resolve `com.jsoizo:komutant-compiler-<Kotlin major.minor>:<release>` from Maven Central. For example, Kotlin 2.4.21 uses `komutant-compiler-2.4`. For local builds, run `./gradlew publishLocalPlugins` and resolve from `build/compiler-repo`.

Extract both runtime sources from the JAR into the build directory and compile them with the code under instrumentation in the same target compilation:

| Target | Entries under `com/jsoizo/komutant/runtime/` |
| --- | --- |
| JVM, Android host tests | `common.kt`, `jvm.kt` |
| Kotlin/JS and Kotlin/Wasm on Node.js (Kotlin 2.5, Node.js 22.3 or later) | `common.kt`, `node.kt` |
| Linux x86-64, macOS Arm64, and simulators for iOS, tvOS, and watchOS | `common.kt`, `native.kt` |
| Windows x64 | `common.kt`, `mingw.kt` |

Pass absolute paths in the compiler options:

```text
-Xplugin=/path/to/compiler-plugin.jar
-P plugin:com.jsoizo.komutant:manifest=/path/to/mutations.json
-P plugin:com.jsoizo.komutant:sourceRoot=/path/to/project
-P plugin:com.jsoizo.komutant:buildRoot=/path/to/project/build
```

`manifest` names the output file for mutation IDs and locations. The plugin records source paths relative to `sourceRoot` and skips sources under `buildRoot`, including the extracted runtime. The Kotlin compiler splits `-P` values on commas, so encode commas as `%2C` and percent signs as `%25`.

Set `KOMUTANT_HITS` to an existing writable directory (use a fresh directory for each run). Without it, tests fail when they reach a mutation. Set `KOMUTANT_ID` to `0` to collect coverage or to a positive manifest ID to activate that mutant.

Each entry in the manifest's `mutations` array contains a positive `id` and a `mutation` object with the source location, mutation operator name, and source text. The runtime records a hit as an empty file named after the decimal mutation ID. For mutation operator behavior and reachability rules, see the [mutation specification](mutations.md).
