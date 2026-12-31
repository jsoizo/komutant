import com.jsoizo.komutant.MutationPlatform

plugins {
    // Before the Android and Kotlin plugins, to check that the order does not matter
    alias(libs.plugins.mutation)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.multiplatform)
}

val selectTestTask = providers.gradleProperty("sample.selectTestTask").isPresent

kotlin {
    jvm()
    android {
        namespace = "sample"
        compileSdk = 36
        minSdk = 24
        if (selectTestTask) withHostTest {}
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
    if (selectTestTask) testTasks.put("android", "androidSelectedTest")
}

if (selectTestTask) {
    tasks.register<Test>("androidSelectedTest") {
        val hostTest = tasks.named<Test>("testAndroidHostTest").get()
        testClassesDirs = hostTest.testClassesDirs
        classpath = hostTest.classpath
        filter.includeTestsMatching("sample.NotificationsTest.channelsAreRequiredSinceAndroid8")
    }
}
