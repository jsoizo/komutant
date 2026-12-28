# KMP sample

Demonstrates Komutant on a Kotlin Multiplatform module with `jvm` and `macosArm64` targets, including `excludedTests` and `excludedCalls`.

## Prerequisites

- JDK 25 (JDK 17 works for `-Pkomutant.targets=jvm`).
- `macosArm64` requires Apple Silicon and Xcode Command Line Tools.

## Run

From the repository root:

```sh
./gradlew testMutant
./gradlew testMutant -Pkomutant.targets=jvm   # JVM only
```

Open `samples/kmp/build/komutant/report.html`.

To watch a mutant turn from `SURVIVED` to `KILLED`, change `fitsCarryOn(11)` to `fitsCarryOn(10)` in [`src/macosArm64Test/kotlin/CarryOnTest.kt`](src/macosArm64Test/kotlin/CarryOnTest.kt) and rerun `testMutant`.
