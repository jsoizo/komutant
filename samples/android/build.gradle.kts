import com.jsoizo.komutant.MutationPlatform

plugins {
    // Before the Android and Kotlin plugins, to check that the order does not matter
    alias(libs.plugins.mutation)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm()
    android {
        namespace = "sample"
        compileSdk = 36
        minSdk = 24
    }

    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
        configureEach {
            if (name == "androidHostTest") dependencies { implementation(kotlin("test-junit")) }
        }
    }
}

komutant {
    failOnSurvivors = false
    enableAndroidHostTests.set(true)
    platforms.add(MutationPlatform.ANDROID)
}
