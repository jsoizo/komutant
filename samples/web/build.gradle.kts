import com.jsoizo.komutant.MutationOperator
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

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

@OptIn(ExperimentalWasmDsl::class)
kotlin {
    wasmJs { nodejs() }
    js { nodejs() }
    wasmWasi { wasmtime() }

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

komutant {
    failOnSurvivors = false
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedTests.add("sample.BoundariesTest.stopsAfterThirdAttempt")
}
