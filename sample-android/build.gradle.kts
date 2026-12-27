import com.jsoizo.mutation.MutationPlatform

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    // Before the Android plugin, to check that the order does not matter
    alias(libs.plugins.mutation)
    alias(libs.plugins.android.kmp.library)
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

mutation {
    enableAndroidHostTests.set(true)
    platforms.add(MutationPlatform.ANDROID)
}
