# Apple simulator sample

Run mutation tests against the same Kotlin and Foundation code on iOS, tvOS, or watchOS.

## Prerequisites

- Apple Silicon, Xcode, and a simulator runtime and device for the selected target. See [Apple simulator setup](../../README.md#apple-simulators).

## Run

From the repository root, run the iOS sample:

```sh
./gradlew testMutantIos
```

Open `samples/ios/build/komutant/report.html`.

To verify the baseline and mutation results for tvOS or watchOS, install the matching runtime and run one of these commands:

```sh
./gradlew checkIosSample -Pkomutant.targets=tvosSimulatorArm64
./gradlew checkIosSample -Pkomutant.targets=watchosSimulatorArm64
```

To preview the baseline for one target, publish the plugins locally and run `planMutant` in the sample:

```sh
./gradlew publishLocalPlugins
./gradlew -p samples/ios planMutant -Pkomutant.targets=tvosSimulatorArm64
```
