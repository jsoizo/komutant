package com.jsoizo.mutation

import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.konan.target.KonanTarget

private const val ANDROID_HOST_TEST = "hostTest"

/** The Android Gradle plugin always uses this name. */
internal const val ANDROID_TARGET = "android"

internal data class MutationTarget(val name: String, val platform: MutationPlatform, val testTask: String)

internal fun mutationTargets(project: Project): List<MutationTarget> =
    kotlinTargets(project).keys.sortedWith(compareBy({ it.platform }, { it.name }))

internal fun kotlinTargets(project: Project): Map<MutationTarget, KotlinTarget> =
    when (val kotlin = project.extensions.getByType(KotlinProjectExtension::class.java)) {
        is KotlinJvmProjectExtension -> mapOf(MutationTarget("jvm", MutationPlatform.JVM, "test") to kotlin.target)
        is KotlinMultiplatformExtension -> kotlin.multiplatformTargets()
        else -> error("Unsupported Kotlin project in ${project.path}")
    }

/** Explains why [project] has an Android target that mutation testing cannot use. */
internal fun missingAndroidTests(project: Project): String? =
    "The Android target has no $ANDROID_HOST_TEST compilation. Add withHostTest {} to its configuration.".takeIf {
        project.pluginManager.hasPlugin("com.android.kotlin.multiplatform.library") &&
            mutationTargets(project).none { it.platform == MutationPlatform.ANDROID }
    }

private fun KotlinMultiplatformExtension.multiplatformTargets(): Map<MutationTarget, KotlinTarget> = buildMap {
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
            target.compilations.findByName(ANDROID_HOST_TEST) != null ->
                MutationTarget(target.name, MutationPlatform.ANDROID, "test${target.name.capitalized()}${ANDROID_HOST_TEST.capitalized()}")
            else -> continue
        }
        put(mutationTarget, target)
    }
}

private fun String.capitalized(): String = replaceFirstChar(Char::uppercaseChar)
