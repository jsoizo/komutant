plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.mutation)
}

kotlin {
    android {
        namespace = "sample"
        compileSdk = 36
        minSdk = 24
    }

    sourceSets.configureEach {
        if (name == "androidHostTest") dependencies { implementation(kotlin("test-junit")) }
    }
}

if (providers.gradleProperty("sample.existingHostTests").isPresent) {
    androidComponents.finalizeDsl { it.withHostTest {} }
}

komutant {
    failOnSurvivors = false
    enableAndroidHostTests.set(true)
}
