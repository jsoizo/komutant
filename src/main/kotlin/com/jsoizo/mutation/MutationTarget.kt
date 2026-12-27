package com.jsoizo.mutation

import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.withGroovyBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.konan.target.KonanTarget

internal const val KOTLIN_MULTIPLATFORM_PLUGIN = "org.jetbrains.kotlin.multiplatform"
private const val ANDROID_KMP_PLUGIN = "com.android.kotlin.multiplatform.library"

/** The Android Gradle plugin always uses this name. */
internal const val ANDROID_TARGET = "android"

internal data class MutationTarget(
    val name: String,
    val platform: MutationPlatform,
    val testTask: String,
    val createAndroidHostTest: Boolean = false,
)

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

internal fun mutationTargets(project: Project): List<MutationTarget> =
    kotlinTargets(project).keys.sortedWith(compareBy({ it.platform }, { it.name }))

internal fun kotlinTargets(project: Project): Map<MutationTarget, KotlinTarget> =
    when (val kotlin = project.extensions.getByType(KotlinProjectExtension::class.java)) {
        is KotlinJvmProjectExtension -> mapOf(MutationTarget("jvm", MutationPlatform.JVM, "test") to kotlin.target)
        is KotlinMultiplatformExtension -> kotlin.multiplatformTargets(project)
        else -> error("Unsupported Kotlin project in ${project.path}")
    }

/** Explains why [project] has an Android target that mutation testing cannot use. */
internal fun missingAndroidTests(project: Project): String? =
    "The Android target has no host tests. Set mutation.enableAndroidHostTests to true.".takeIf {
        project.pluginManager.hasPlugin(ANDROID_KMP_PLUGIN) &&
            mutationTargets(project).none { it.platform == MutationPlatform.ANDROID }
    }

private fun Project.androidMutationTarget(target: KotlinTarget): MutationTarget? {
    val tests = tasks.withType(Test::class.java).names
    for (compilation in target.compilations.names - "main") {
        val task = "testAndroid${compilation.replaceFirstChar(Char::uppercaseChar)}"
        if (task in tests) return MutationTarget(ANDROID_TARGET, MutationPlatform.ANDROID, task)
    }
    if (!extensions.getByType(MutationExtension::class.java).enableAndroidHostTests.get()) return null
    return MutationTarget(ANDROID_TARGET, MutationPlatform.ANDROID, "testAndroidHostTest", createAndroidHostTest = true)
}

private fun KotlinMultiplatformExtension.multiplatformTargets(project: Project): Map<MutationTarget, KotlinTarget> = buildMap {
    val macArm = System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") == "aarch64"
    for (target in targets) {
        val mutationTarget = when {
            target is KotlinJvmTarget -> MutationTarget(target.name, MutationPlatform.JVM, "${target.name}Test")
            target is KotlinNativeTarget -> {
                val platform = when (target.konanTarget) {
                    KonanTarget.MACOS_ARM64 if macArm -> MutationPlatform.MACOS_ARM64
                    KonanTarget.IOS_SIMULATOR_ARM64 if macArm -> MutationPlatform.IOS_SIMULATOR_ARM64
                    else -> continue
                }
                MutationTarget(target.name, platform, "${target.name}Test")
            }
            // The platform type of this Android target is jvm in AGP 8 and androidJvm in AGP 9
            target.name == ANDROID_TARGET && project.pluginManager.hasPlugin(ANDROID_KMP_PLUGIN) ->
                project.androidMutationTarget(target) ?: continue
            else -> continue
        }
        put(mutationTarget, target)
    }
}
