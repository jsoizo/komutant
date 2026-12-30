import com.jsoizo.komutant.MutationOperator

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

komutant { excludedOperators.add(MutationOperator.BOOLEAN_RETURN) }

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
    }
    mavenCentral()
}

dependencies {
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.engine)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test { useJUnitPlatform() }
