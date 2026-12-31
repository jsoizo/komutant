import com.jsoizo.komutant.MutationPlatform

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.mutation)
}

val selectTestTask = providers.gradleProperty("sample.selectTestTask").isPresent

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(rootDir.resolve("../../build/compiler-repo")) } }
        filter { includeModuleByRegex("""com\.jsoizo""", "komutant-compiler-.*") }
    }
    mavenCentral()
}

kotlin {
    iosSimulatorArm64 {
        if (selectTestTask) {
            testRuns.create("selected") {
                filter { includeTestsMatching("sample.PhotosTest.recognizesPhotosByExtension") }
            }
        }
    }
    tvosSimulatorArm64()
    watchosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

komutant {
    failOnSurvivors = false
    platforms.add(MutationPlatform.IOS_SIMULATOR_ARM64)
    if (selectTestTask) testTasks.put("iosSimulatorArm64", "iosSimulatorArm64SelectedTest")
}
