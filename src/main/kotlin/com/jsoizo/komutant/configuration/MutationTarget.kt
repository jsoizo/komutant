package com.jsoizo.komutant.configuration

import com.jsoizo.komutant.MutationExtension
import com.jsoizo.komutant.MutationPlatform
import com.jsoizo.komutant.process.HostOs
import com.jsoizo.komutant.process.TestProcessCleanup
import kotlinx.serialization.Serializable
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.withGroovyBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.targets.js.KotlinWasmTargetType
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrTarget
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.gradle.targets.jvm.tasks.KotlinJvmTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget

internal const val KOTLIN_MULTIPLATFORM_PLUGIN = "org.jetbrains.kotlin.multiplatform"
private const val ANDROID_KMP_PLUGIN = "com.android.kotlin.multiplatform.library"

/** The Android Gradle plugin always uses this name. */
internal const val ANDROID_TARGET = "android"

internal enum class WebHost(val testTaskSuffix: String) {
    NODE("NodeTest"),
    WASMTIME("WasmtimeTest"),
}

internal enum class WebRunner(val platform: MutationPlatform, val host: WebHost) {
    MOCHA(MutationPlatform.JS, WebHost.NODE),
    WASM_NODE(MutationPlatform.WASM_JS, WebHost.NODE),
    WASMTIME(MutationPlatform.WASM_WASI, WebHost.WASMTIME),
}

internal enum class NativePlatform(val platform: MutationPlatform, val simulator: Boolean) {
    MACOS_ARM64(MutationPlatform.MACOS_ARM64, simulator = false),
    IOS_SIMULATOR_ARM64(MutationPlatform.IOS_SIMULATOR_ARM64, simulator = true),
    LINUX_X64(MutationPlatform.LINUX_X64, simulator = false),
    TVOS_SIMULATOR_ARM64(MutationPlatform.TVOS_SIMULATOR_ARM64, simulator = true),
    WATCHOS_SIMULATOR_ARM64(MutationPlatform.WATCHOS_SIMULATOR_ARM64, simulator = true),
    MINGW_X64(MutationPlatform.MINGW_X64, simulator = false),
}

@Serializable
internal sealed interface MutationTarget {
    val name: String
    val platform: MutationPlatform
    val testTask: String

    /** Gradle arguments that only the worker build of this target needs. */
    val workerArguments: List<String>
        get() = emptyList()

    val recordsTestTimes: Boolean
        get() = true

    val testProcessCleanup: TestProcessCleanup
        get() = TestProcessCleanup.HITS_PATH

    @Serializable
    data class Jvm(override val name: String, override val testTask: String) : MutationTarget {
        override val platform
            get() = MutationPlatform.JVM
    }

    @Serializable
    data class Native(
        override val name: String,
        val nativePlatform: NativePlatform,
        override val testTask: String,
    ) : MutationTarget {
        override val platform
            get() = nativePlatform.platform

        // The Kotlin Gradle plugin records wrong times for Native since Kotlin 2.4.
        override val recordsTestTimes
            get() = false

        override val testProcessCleanup
            get() =
                if (nativePlatform == NativePlatform.MINGW_X64) TestProcessCleanup.WINDOWS_JOB
                else TestProcessCleanup.HITS_PATH
    }

    @Serializable
    data class Web(
        override val name: String,
        val runner: WebRunner,
        override val testTask: String = name + runner.host.testTaskSuffix,
    ) : MutationTarget {
        override val platform
            get() = runner.platform

        override val workerArguments
            get() =
                listOf(
                    "-Pkotlin.incremental.js=false",
                    "-Pkotlin.incremental.js.klib=false",
                )
    }

    @Serializable
    data class Android(override val testTask: String, val createHostTest: Boolean) : MutationTarget {
        override val name
            get() = ANDROID_TARGET

        override val platform
            get() = MutationPlatform.ANDROID
    }
}

internal fun configureAndroidHostTests(project: Project) {
    // In this order, the inner action always runs after the one in which AGP creates its target
    project.pluginManager.withPlugin(ANDROID_KMP_PLUGIN) {
        project.pluginManager.withPlugin(KOTLIN_MULTIPLATFORM_PLUGIN) {
            val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
            // AGP may be on a subproject's classpath only, invisible to this plugin.
            kotlin.targets.getByName(ANDROID_TARGET).withGroovyBuilder { "withHostTest"({ _: Any -> }) }
        }
    }
}

internal fun mutationTargets(
    project: Project,
    kotlinVersion: KotlinMinorVersion? = KotlinMinorVersion.ofStableRelease(project.getKotlinPluginVersion()),
): List<MutationTarget> = kotlinTargets(project, kotlinVersion).keys.sortedWith(compareBy({ it.platform }, { it.name }))

internal fun Project.validateTestTaskTargets(testTasks: Map<String, String>) {
    if (testTasks.isEmpty()) return
    val declared =
        when (val kotlin = extensions.getByType(KotlinProjectExtension::class.java)) {
            is KotlinJvmProjectExtension -> setOf("jvm")
            is KotlinMultiplatformExtension ->
                kotlin.targets.filter { it.platformType != KotlinPlatformType.common }.map { it.name }
            else -> error("Unsupported Kotlin project in $path")
        }
    for ((target, task) in testTasks) {
        if (target !in declared) {
            throw invalidTestTask(
                target,
                "Task '$task' refers to an undeclared target. Declared targets: ${declared.sorted()}.",
            )
        }
    }
}

internal fun MutationTarget.selectTestTask(
    project: Project,
    taskName: String,
    defaultTaskOwner: String?,
): MutationTarget {
    val expectedType =
        when (this) {
            is MutationTarget.Jvm,
            is MutationTarget.Android -> Test::class.java
            is MutationTarget.Web -> KotlinJsTest::class.java
            is MutationTarget.Native ->
                if (nativePlatform.simulator) KotlinNativeSimulatorTest::class.java
                else KotlinNativeHostTest::class.java
        }
    val expected = "Expected a ${expectedType.simpleName} task registered by exact name in project '${project.path}'."
    val task =
        project.tasks.findByName(taskName)
            ?: throw project.invalidTestTask(name, "Task '$taskName' was not found. $expected")
    if (!expectedType.isInstance(task)) {
        throw project.invalidTestTask(name, "Task '$taskName' has the wrong type. $expected")
    }
    val owner =
        when (task) {
            is KotlinJvmTest -> task.targetName
            is KotlinNativeTest -> task.targetName
            is KotlinJsTest -> task.compilation.target.name
            else -> null
        } ?: defaultTaskOwner
    if (owner != null && owner != name) {
        throw project.invalidTestTask(name, "Task '$taskName' belongs to target '$owner'. $expected")
    }
    if (this is MutationTarget.Web && task is KotlinJsTest) task.requireWebTestFramework(this)
    return withTestTask(taskName)
}

internal fun MutationTarget.withTestTask(taskName: String): MutationTarget =
    when (this) {
        is MutationTarget.Jvm -> copy(testTask = taskName)
        is MutationTarget.Native -> copy(testTask = taskName)
        is MutationTarget.Web -> copy(testTask = taskName)
        is MutationTarget.Android -> copy(testTask = taskName)
    }

private fun Project.invalidTestTask(target: String, details: String): GradleException =
    GradleException("Invalid komutant.testTasks entry for target '$target' in project '$path': $details")

internal fun kotlinTargets(
    project: Project,
    kotlinVersion: KotlinMinorVersion? = KotlinMinorVersion.ofStableRelease(project.getKotlinPluginVersion()),
): Map<MutationTarget, KotlinTarget> =
    when (val kotlin = project.extensions.getByType(KotlinProjectExtension::class.java)) {
        is KotlinJvmProjectExtension -> mapOf(MutationTarget.Jvm("jvm", "test") to kotlin.target)
        is KotlinMultiplatformExtension -> kotlin.multiplatformTargets(project, kotlinVersion)
        else -> error("Unsupported Kotlin project in ${project.path}")
    }

/** Explains why [project] has an Android target that mutation testing cannot use. */
internal fun missingAndroidTests(project: Project): String? =
    "The Android target has no host tests. Set komutant.enableAndroidHostTests to true."
        .takeIf {
            project.pluginManager.hasPlugin(ANDROID_KMP_PLUGIN) &&
                mutationTargets(project).none { it.platform == MutationPlatform.ANDROID }
        }

private fun Project.androidMutationTarget(target: KotlinTarget): MutationTarget? {
    val tests = tasks.withType(Test::class.java).names
    for (compilation in target.compilations.names - "main") {
        val task = "testAndroid${compilation.replaceFirstChar(Char::uppercaseChar)}"
        if (task in tests) return MutationTarget.Android(task, createHostTest = false)
    }
    if (!extensions.getByType(MutationExtension::class.java).enableAndroidHostTests.get()) return null
    return MutationTarget.Android("testAndroidHostTest", createHostTest = true)
}

private fun KotlinMultiplatformExtension.multiplatformTargets(
    project: Project,
    kotlinVersion: KotlinMinorVersion?,
): Map<MutationTarget, KotlinTarget> = buildMap {
    val host = HostManager.hostOrNull
    val supportsWeb = HostOs.current != HostOs.WINDOWS && kotlinVersion?.supportsWeb == true
    for (target in targets) {
        val mutationTarget =
            when {
                target is KotlinJvmTarget -> MutationTarget.Jvm(target.name, "${target.name}Test")
                target is KotlinNativeTarget -> {
                    val platform =
                        when (target.konanTarget) {
                            KonanTarget.MACOS_ARM64 if host == KonanTarget.MACOS_ARM64 -> NativePlatform.MACOS_ARM64
                            KonanTarget.IOS_SIMULATOR_ARM64 if host == KonanTarget.MACOS_ARM64 ->
                                NativePlatform.IOS_SIMULATOR_ARM64
                            KonanTarget.TVOS_SIMULATOR_ARM64 if host == KonanTarget.MACOS_ARM64 ->
                                NativePlatform.TVOS_SIMULATOR_ARM64
                            KonanTarget.WATCHOS_SIMULATOR_ARM64 if host == KonanTarget.MACOS_ARM64 ->
                                NativePlatform.WATCHOS_SIMULATOR_ARM64
                            KonanTarget.LINUX_X64 if host == KonanTarget.LINUX_X64 -> NativePlatform.LINUX_X64
                            KonanTarget.MINGW_X64 if host == KonanTarget.MINGW_X64 -> NativePlatform.MINGW_X64
                            else -> continue
                        }
                    MutationTarget.Native(target.name, platform, "${target.name}Test")
                }
                supportsWeb && target is KotlinJsIrTarget -> project.webMutationTarget(target) ?: continue
                // The platform type of this Android target is jvm in AGP 8 and androidJvm in AGP 9
                target.name == ANDROID_TARGET && project.pluginManager.hasPlugin(ANDROID_KMP_PLUGIN) ->
                    project.androidMutationTarget(target) ?: continue
                else -> continue
            }
        put(mutationTarget, target)
    }
}

private fun Project.webMutationTarget(target: KotlinJsIrTarget): MutationTarget.Web? {
    val runner =
        when (target.wasmTargetType) {
            null -> WebRunner.MOCHA
            KotlinWasmTargetType.JS -> WebRunner.WASM_NODE
            KotlinWasmTargetType.WASI -> WebRunner.WASMTIME
        }
    if (runner.host == WebHost.NODE && !target.isNodejsConfigured) return null
    return MutationTarget.Web(target.name, runner).takeIf {
        it.testTask in tasks.withType(KotlinJsTest::class.java).names
    }
}
