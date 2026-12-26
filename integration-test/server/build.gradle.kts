plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.mutation)
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "kotlin-mutation-compiler-.*") }
    }
    mavenCentral()
}

dependencies {
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.engine)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test { useJUnitPlatform() }
