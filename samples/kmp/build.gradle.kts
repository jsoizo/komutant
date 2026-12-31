import com.jsoizo.komutant.MutationOperator
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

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

val windowsProbe = providers.gradleProperty("sample.windowsProbe").orNull.toBoolean()

kotlin {
    providers.gradleProperty("sample.apiVersion").orNull?.let { version ->
        compilerOptions { apiVersion = KotlinVersion.fromVersion(version) }
    }

    jvm()
    macosArm64()
    linuxX64()
    if (windowsProbe) mingwX64()

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
        jvmTest.dependencies {
            runtimeOnly(libs.junit.engine)
            runtimeOnly(libs.junit.launcher)
        }
    }
}

komutant {
    failOnSurvivors = false
    excludedTests.add("sample.LongPassengerListTest")
    excludedCalls.add("kotlin.check")
    if (windowsProbe) {
        include("src/commonMain/kotlin/Logic.kt")
        includedOperators.add(MutationOperator.BOUNDARY)
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

val jvmMain = kotlin.targets.getByName("jvm").compilations.getByName("main")
val runCoatCheck = tasks.register<JavaExec>("runCoatCheck") {
    mainClass.set("sample.CoatCheckKt")
    classpath(jvmMain.output.allOutputs, jvmMain.runtimeDependencyFiles)
}
tasks.named("jvmTest") { dependsOn(runCoatCheck) }
