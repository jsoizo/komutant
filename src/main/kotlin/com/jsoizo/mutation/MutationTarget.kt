package com.jsoizo.mutation

import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

internal data class MutationTarget(val name: String, val platform: MutationPlatform, val testTask: String)

internal fun mutationTargets(project: Project): List<MutationTarget> =
    kotlinTargets(project).keys.sortedWith(compareBy({ it.platform }, { it.name }))

internal fun kotlinTargets(project: Project): Map<MutationTarget, KotlinTarget> =
    when (val kotlin = project.extensions.getByType(KotlinProjectExtension::class.java)) {
        is KotlinJvmProjectExtension -> mapOf(MutationTarget("jvm", MutationPlatform.JVM, "test") to kotlin.target)
        is KotlinMultiplatformExtension -> kotlin.multiplatformTargets()
        else -> error("Unsupported Kotlin project in ${project.path}")
    }

private fun KotlinMultiplatformExtension.multiplatformTargets(): Map<MutationTarget, KotlinTarget> = buildMap {
    val macArm = System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") == "aarch64"
    for (target in targets) {
        val platform = when {
            target.platformType == KotlinPlatformType.jvm -> MutationPlatform.JVM
            macArm && target is KotlinNativeTarget && target.konanTarget.name == "macos_arm64" -> MutationPlatform.MACOS_ARM64
            else -> continue
        }
        put(MutationTarget(target.name, platform, "${target.name}Test"), target)
    }
}
