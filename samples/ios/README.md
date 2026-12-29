# Apple simulator sample

Run mutation tests against the same Kotlin and Foundation code on iOS, tvOS, or watchOS.

## Prerequisites

- Apple Silicon, Xcode, and a simulator runtime and device for the selected target. See [Apple simulator setup](../../README.md#apple-simulators).

## Run

From the repository root (`testMutantIos` defaults to `iosSimulatorArm64`):

```sh
./gradlew testMutantIos
./gradlew testMutantIos -Pkomutant.targets=tvosSimulatorArm64
./gradlew testMutantIos -Pkomutant.targets=watchosSimulatorArm64
```

Open `samples/ios/build/komutant/report.html`.
