package com.jsoizo.komutant.configuration

import com.jsoizo.komutant.MutationPlugin
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import java.util.Properties

private val compilerPublication by lazy {
    Properties().apply {
        checkNotNull(MutationPlugin::class.java.getResourceAsStream("compiler.properties")).use(::load)
    }
}

internal fun supportedKotlinVersion(version: String): KotlinMinorVersion =
    KotlinMinorVersion.ofStableRelease(version)?.takeIf { "$it" in compilerPublication.getProperty("kotlinLines").split(',') }
        ?: throw GradleException("Unsupported Kotlin version $version. Use a stable release from a supported Kotlin minor version.")

internal fun compilerCoordinates(version: String): String {
    val kotlin = supportedKotlinVersion(version)
    val group = compilerPublication.getProperty("group")
    val release = compilerPublication.getProperty("version")
    return "$group:komutant-compiler-$kotlin:$release"
}

internal fun compilerPlugin(project: Project): FileCollection {
    val dependency = project.dependencies.create(compilerCoordinates(project.getKotlinPluginVersion()))
    return project.configurations.detachedConfiguration(dependency).apply { isTransitive = false }
}
