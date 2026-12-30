import com.jsoizo.komutant.MutationOperator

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

kotlin {
    js { nodejs() }

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

komutant {
    includedOperators.add(MutationOperator.BOUNDARY)
    excludedTests.add("sample.BoundariesTest.stopsAfterThirdAttempt")
}
