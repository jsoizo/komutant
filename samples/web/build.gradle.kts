import com.jsoizo.komutant.MutationOperator
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.mutation)
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
    }
    mavenCentral()
}

val selectTestTask = providers.gradleProperty("sample.selectTestTask").isPresent
val selectBrowserTask = providers.gradleProperty("sample.selectBrowserTask").isPresent

@OptIn(ExperimentalWasmDsl::class)
kotlin {
    wasmJs {
        nodejs()
        if (selectTestTask) testRuns.create("selected")
    }
    js {
        nodejs()
        if (selectTestTask) testRuns.create("selected")
        if (selectBrowserTask) browser()
    }
    wasmWasi {
        wasmtime {
            if (selectTestTask) testRuns.create("selected")
        }
    }

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

komutant {
    failOnSurvivors = false
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedTests.add("sample.BoundariesTest.stopsAfterThirdAttempt")
    if (selectTestTask) {
        testTasks.put("js", "jsNodeSelectedTest")
        testTasks.put("wasmJs", "wasmJsNodeSelectedTest")
        testTasks.put("wasmWasi", "wasmWasiWasmtimeSelectedTest")
    }
    if (selectBrowserTask) testTasks.put("js", "jsBrowserTest")
}

tasks.withType<KotlinJsTest>().configureEach {
    if (selectTestTask && name.endsWith("SelectedTest")) {
        filter.includeTestsMatching("sample.BoundariesTest.freezingStartsBelowZero")
    }
}
