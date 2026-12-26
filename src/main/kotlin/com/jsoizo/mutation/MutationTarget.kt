package com.jsoizo.mutation

import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

internal enum class MutationRuntime(val source: String) {
    JVM("jvm.kt"),
    MACOS_ARM64("macosArm64.kt"),
}

internal data class MutationTarget(val name: String, val runtime: MutationRuntime, val testTask: String)

internal fun kotlinTargets(project: Project): Map<String, KotlinTarget> =
    project.extensions.findByType(KotlinMultiplatformExtension::class.java)?.targets?.asMap
        // The target of a Kotlin/JVM module has no usable name
        ?: mapOf("jvm" to project.extensions.getByType(KotlinJvmProjectExtension::class.java).target)

internal fun mutationTargets(project: Project): List<MutationTarget> {
    val macArm = System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") == "aarch64"
    return kotlinTargets(project)
        .mapNotNull { (name, target) -> runtime(target, macArm)?.let { MutationTarget(name, it, testTask(target)) } }
        .sortedWith(compareBy({ it.runtime }, { it.name }))
}

private fun testTask(target: KotlinTarget): String = target.disambiguationClassifier?.let { "${it}Test" } ?: "test"

private fun runtime(target: KotlinTarget, macArm: Boolean): MutationRuntime? = when {
    target.platformType == KotlinPlatformType.jvm -> MutationRuntime.JVM
    macArm && target is KotlinNativeTarget && target.konanTarget.name == "macos_arm64" -> MutationRuntime.MACOS_ARM64
    else -> null
}
