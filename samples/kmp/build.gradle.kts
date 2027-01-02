import com.jsoizo.komutant.MutationOperator
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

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
val selectTestTask = providers.gradleProperty("sample.selectTestTask").isPresent

kotlin {
    providers.gradleProperty("sample.apiVersion").orNull?.let { version ->
        compilerOptions { apiVersion = KotlinVersion.fromVersion(version) }
    }

    jvm()
    val nativeTargets = listOfNotNull(macosArm64(), linuxX64(), if (windowsProbe) mingwX64() else null)
    if (selectTestTask) {
        for (target in nativeTargets) {
            target.binaries.test("selected", listOf(NativeBuildType.DEBUG))
            target.testRuns.create("selected") {
                setExecutionSourceFrom(target.binaries.getTest("selected", NativeBuildType.DEBUG))
                filter { includeTestsMatching("sample.Boundary.deadlineHasPassedAtClosingTime") }
            }
            komutant { testTasks.put(target.name, "${target.name}SelectedTest") }
        }
    }
    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test) }
        jvmTest.dependencies {
            runtimeOnly(libs.junit.engine)
            runtimeOnly(libs.junit.launcher)
        }
    }
}

komutant {
    excludedTests.add("sample.LongPassengerListTest")
    excludedCalls.add("kotlin.check")
    if (windowsProbe || selectTestTask) {
        include("src/commonMain/kotlin/Logic.kt", "src/nativeMain/kotlin/Connection.kt")
        includedOperators.add(MutationOperator.BOUNDARY)
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

val jvmMain = kotlin.targets.getByName("jvm").compilations.getByName("main")
val runCoatCheck =
    tasks.register<JavaExec>("runCoatCheck") {
        mainClass.set("sample.CoatCheckKt")
        classpath(jvmMain.output.allOutputs, jvmMain.runtimeDependencyFiles)
    }

tasks.named("jvmTest") { dependsOn(runCoatCheck) }
