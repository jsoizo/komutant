# Android host tests sample

Demonstrates Komutant with `com.android.kotlin.multiplatform.library` and `enableAndroidHostTests`.

## Prerequisites

- JDK 25 and the Android SDK (no emulator or device required).
- AGP 9.5 requires Gradle 9.6 or later; AGP 8.13 works with Gradle versions earlier than 9.6.

## Run

From the repository root:

```sh
./gradlew testMutantAndroid
```

Pass `-Psample.androidFirst` to test with [`android-first.gradle.kts`](android-first.gradle.kts).

Open `samples/android/build/komutant/report.html`.
