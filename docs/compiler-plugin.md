# Use the compiler plugin directly

Resolve `com.jsoizo:komutant-compiler-<Kotlin major.minor>:<release>` from Maven Central. For example, Kotlin 2.4.21 uses `komutant-compiler-2.4`. For local builds, run `./gradlew publishLocalPlugins` and resolve from `build/compiler-repo`.

Extract both runtime sources from the JAR into the build directory and compile them with the code under instrumentation in the same target compilation:

| Target | Entries under `com/jsoizo/komutant/runtime/` |
| --- | --- |
| JVM, Android host tests | `common.kt`, `jvm.kt` |
| Kotlin/JS and Kotlin/Wasm on Node.js (Kotlin 2.5, Node.js 22.3 or later) | `common.kt`, `node.kt` |
| Linux x86-64, macOS Arm64, and simulators for iOS, tvOS, and watchOS | `common.kt`, `native.kt` |
| Windows x64 | `common.kt`, `mingw.kt` |
| Kotlin/Wasm WASI on Wasmtime (Kotlin 2.5) | `common.kt`, `wasmWasi.kt` |

Pass absolute paths in the compiler options:

```text
-Xplugin=/path/to/compiler-plugin.jar
-P plugin:com.jsoizo.komutant:manifest=/path/to/mutations.json
-P plugin:com.jsoizo.komutant:sourceRoot=/path/to/project
-P plugin:com.jsoizo.komutant:buildRoot=/path/to/project/build
```

`manifest` names the output file for mutation IDs and locations. The plugin records source paths relative to `sourceRoot` and skips sources under `buildRoot`, including the extracted runtime. The Kotlin compiler splits `-P` values on commas, so encode commas as `%2C` and percent signs as `%25`.

Set `KOMUTANT_ID` to `0` to collect coverage or to a positive manifest ID to activate that mutant. Create a fresh writable directory for each run. Except on WASI, set `KOMUTANT_HITS` to its path. Without this setting, tests fail when they try to record a hit.

On WASI, set `KOMUTANT_HITS` to the guest file descriptor of the preopened directory. For a Kotlin 2.5 test module, this command collects coverage with the hits directory as the first preopen (descriptor 3):

```sh
hits=$(mktemp -d)
wasmtime --dir "$hits::/komutant-hits" --env KOMUTANT_HITS=3 --env KOMUTANT_ID=0 \
  --invoke startUnitTests /path/to/tests.wasm startUnitTests
```

Use a host path without `::` for `$hits`. Wasmtime uses that separator between the host and guest paths. The final `startUnitTests` fills the argument slot that the Kotlin test runner skips before reading test filters.

Each entry in the manifest's `mutations` array contains a positive `id` and a `mutation` object with the source location, mutation operator name, and source text. The runtime records a hit as an empty file named after the decimal mutation ID. For mutation operator behavior and reachability rules, see the [mutation specification](mutations.md).

## Compiler plugin ordering

The Gradle mutation worker passes these options automatically. Pass them yourself when invoking the compiler directly with Compose or Kotlin Serialization. Quote each argument when running the compiler from a shell.

```text
-Xcompiler-plugin-order=com.jsoizo.komutant>androidx.compose.compiler.plugins.kotlin
-Xcompiler-plugin-order=com.jsoizo.komutant>org.jetbrains.kotlinx.serialization
```

If another compiler plugin removes source positions or copies code before Komutant can insert mutants, add `-Xcompiler-plugin-order=com.jsoizo.komutant>other.plugin.id` with that plugin's compiler ID. In Gradle, add it to `compilerOptions.freeCompilerArgs` on the affected Kotlin compile task. These options control the order of IR transformations. Kotlin ignores rules for plugins absent from the compilation. See the [Kotlin compiler reference](https://kotlinlang.org/docs/compiler-reference.html#xcompiler-plugin-order-plugin-before-plugin-after) for details.
