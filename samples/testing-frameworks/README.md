# Testing frameworks

The code under test lives in [`shared/src/main/kotlin`](shared/src/main/kotlin). Each Kotlin/JVM subproject keeps its own tests in `src/test/kotlin` and configures its Gradle test runner.

Gradle syncs the shared Kotlin files into each subproject's `.gradle/shared-main` directory before compilation. Komutant instruments sources inside the subproject directory and skips sources under its build directory, so each framework compiles its own local copy. Komutant runs the existing `test` task and reads its Gradle XML test results.

| Subproject | Test API | Gradle test runner |
| --- | --- | --- |
| `junit4` | JUnit 4 | `useJUnit()` |
| `junit5` | JUnit Jupiter, including a parameterized test | `useJUnitPlatform()` |
| `kotest` | Kotest `FunSpec` with a nested test | `useJUnitPlatform()` |
| `kotlin-test` | `kotlin.test` with the `test-junit5` adapter | `useJUnitPlatform()` |
| `testng` | TestNG, including a data provider | `useTestNG()` |

From the repository root, publish the plugins to the local build repositories and verify the sample reports.

```sh
./gradlew publishLocalPlugins
./gradlew -p samples/testing-frameworks checkMutationResults --continue
```

`checkMutationResults` runs `testMutant` in every subproject and checks the JSON reports. It expects both runs without an active mutant to pass and verifies the three mutants below, including the name of the failed carry-on test.

| Mutation | Expected result | What the tests do |
| --- | --- | --- |
| `weight < 10` → `weight <= 10` | `KILLED` | Test the boundary value `10`. |
| `minutes < 30` → `minutes <= 30` | `SURVIVED` | Test `15`, where both comparisons give the same result. |
| `days < 7` → `days <= 7` | `NO_COVERAGE` | Run no test that calls the booking function. |

To run one framework, use its subproject path.

```sh
./gradlew -p samples/testing-frameworks :kotest:testMutant
```

Open `samples/testing-frameworks/<subproject>/build/komutant/report.html` for the results, or `report.json` in the same directory for the machine-readable report.
