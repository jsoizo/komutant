plugins {
    alias(libs.plugins.kotlin.multiplatform)
    // Before the Android plugin, to check that the order does not matter
    alias(libs.plugins.mutation)
    alias(libs.plugins.android.kmp.library)
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "kotlin-mutation-compiler-.*") }
    }
    google()
    mavenCentral()
}

kotlin {
    android {
        namespace = "sample"
        compileSdk = 36
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        getByName("androidHostTest").dependencies { implementation(kotlin("test-junit")) }
    }
}
