import com.jsoizo.komutant.MutationPlatform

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
    iosSimulatorArm64()
    tvosSimulatorArm64()
    watchosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
    }
}

komutant {
    failOnSurvivors = false
    platforms.add(MutationPlatform.IOS_SIMULATOR_ARM64)
}
