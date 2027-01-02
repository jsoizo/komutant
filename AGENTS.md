# Working on Komutant

Before you finish a change, run these commands from the repository root:

1. `./gradlew spotlessApply` formats the Kotlin files and build scripts with ktfmt. Do not format them by hand.
2. `./gradlew check --parallel` checks the format and runs the unit tests with Kotlin 2.3, 2.4, and 2.5. It takes about five minutes, so set a longer command timeout.
3. `./gradlew checkSample -Pkomutant.targets=jvm` runs mutation testing on a sample and compares the results with `samples/kmp/expected-results.txt`. Run it when you change how mutants are created, run, or reported.

If a command fails or you cannot run it, say so in your report. CI runs the same checks, and tests the other platforms.

Spotless skips `compiler/src/test/examples`. Follow [its README](compiler/src/test/examples/README.md) when you change an example.
