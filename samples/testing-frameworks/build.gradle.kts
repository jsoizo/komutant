import com.jsoizo.komutant.MutationExtension
import com.jsoizo.komutant.MutationOperator
import com.jsoizo.komutant.checks.BaselineStatus
import com.jsoizo.komutant.checks.MutantStatus
import com.jsoizo.komutant.checks.readReport
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("com.jsoizo.build:build-logic") }
}

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.mutation) apply false
}

val sharedMain = layout.projectDirectory.dir("shared/src/main/kotlin")

subprojects {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(rootDir.resolve("../../build/compiler-repo")) } }
            filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
        }
        mavenCentral()
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        val syncSharedMain =
            tasks.register<Sync>("syncSharedMain") {
                from(sharedMain)
                into(layout.projectDirectory.dir(".gradle/shared-main"))
            }
        extensions.configure<KotlinJvmProjectExtension> {
            sourceSets.named("main") {
                kotlin.srcDir(syncSharedMain)
            }
        }
    }

    plugins.withId("com.jsoizo.komutant") {
        extensions.configure<MutationExtension>("komutant") {
            failOnSurvivors.set(false)
            includedOperators.add(MutationOperator.BOUNDARY)
        }
    }
}

val expectedFailedTests =
    mapOf(
        ":junit4" to "rejectsOverweightCarryOn",
        ":junit5" to "[1] 10",
        ":kotest" to "rejectsOverweightCarryOn",
        ":kotlin-test" to "rejectsOverweightCarryOn()",
        ":testng" to "rejectsOverweightCarryOn[0](10)",
    )
val frameworkReports = expectedFailedTests.mapValues { (path, _) ->
    project(path).layout.buildDirectory.file("komutant/report.json")
}
val selectionEnabled = providers.gradleProperty("komutant.selectRelevantTests").map(String::toBoolean).orElse(false)

tasks.register("checkMutationResults") {
    group = "verification"
    description = "Run mutation testing and verify the results for every JVM test framework sample."
    dependsOn(frameworkReports.keys.map { "$it:testMutant" })

    doLast {
        val expected =
            mapOf(
                ("weight < 10" to "weight <= 10") to MutantStatus.KILLED,
                ("minutes < 30" to "minutes <= 30") to MutantStatus.SURVIVED,
                ("days < 7" to "days <= 7") to MutantStatus.NO_COVERAGE,
            )
        for ((framework, reportProvider) in frameworkReports) {
            val reportFile = reportProvider.get().asFile
            val report = readReport(reportFile)
            check(report.schemaVersion == 1 && report.complete && report.targets.keys == setOf("jvm")) {
                "$framework did not produce a complete JVM report. See $reportFile."
            }

            val jvm = report.targets.getValue("jvm")
            check(jvm.baseline?.status == BaselineStatus.PASSED && jvm.finalBaseline?.status == BaselineStatus.PASSED) {
                "$framework expected both baselines to pass. See $reportFile."
            }

            val mutants = jvm.mutants
            val actual = mutants.associate { (it.original to it.replacement) to it.status }
            check(mutants.size == expected.size && actual == expected && mutants.all { it.reason == null }) {
                "$framework expected $expected without warnings, got $mutants. See $reportFile."
            }
            val killed = mutants.single { it.status == MutantStatus.KILLED }
            val expectedFailure = "sample.limits.LimitsTest.${expectedFailedTests.getValue(framework)}"
            val failedTests = killed.failedTests
            check(failedTests == listOf(expectedFailure)) {
                "$framework expected the failed test $expectedFailure, got $failedTests. See $reportFile."
            }
            val selected = mutants.filter { it.log.orEmpty().endsWith("-selected.log") }.map { it.original }.toSet()
            val expectedSelection =
                if (selectionEnabled.get()) {
                    when (framework) {
                        // The other frameworks have a single test class, so selection would cover the entire suite.
                        ":junit5",
                        ":kotest" -> setOf("weight < 10")
                        else -> emptySet()
                    }
                } else emptySet()
            check(selected == expectedSelection) {
                "$framework expected selection for $expectedSelection, got $selected."
            }
            logger.lifecycle(
                "$framework: both baselines passed, verified ${actual.values.joinToString()} ($failedTests)",
            )
        }
    }
}
