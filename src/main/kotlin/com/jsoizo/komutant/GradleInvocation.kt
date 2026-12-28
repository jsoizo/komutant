package com.jsoizo.komutant

import kotlinx.serialization.json.Json
import org.gradle.api.Project
import org.gradle.util.GradleVersion
import org.gradle.util.internal.NameMatcher
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

internal const val WORKER_PROPERTY = "komutant.worker"
internal const val FILTERS_PROPERTY = "komutant.filters"
internal const val CREATE_HOST_TEST_PROPERTY = "komutant.createAndroidHostTest"
internal const val TARGET_PROPERTY = "komutant.target"
internal const val RECORD_TIMES_PROPERTY = "komutant.recordTimes"
internal const val FAIL_FAST_PROPERTY = "komutant.failFast"
internal const val ACTIVE_ID_PROPERTY = "komutant.activeId"
internal const val INVOCATION_DIR_PROPERTY = "komutant.invocationDir"
internal const val WINDOWS_JOB_PROPERTY = "komutant.windowsJob"
internal const val ACTIVE_ID_ENV = "KOMUTANT_ID"
internal const val HITS_ENV = "KOMUTANT_HITS"

internal val mutationEnvironmentKeys = setOf(ACTIVE_ID_ENV, HITS_ENV)

internal class GradleInvocation(
    private val gradleHome: File,
    project: Project,
    output: File,
    filters: MutationFilters,
    private val daemonEnabled: Boolean,
) {
    private val rootDir = project.rootDir
    private val workerPath = project.path
    private val start = project.gradle.startParameter
    private val userHome = start.gradleUserHomeDir
    private val invokingProject by lazy {
        project.rootProject.allprojects.firstOrNull { it.projectDir == start.currentDir } ?: project.rootProject
    }
    private val excludedTasks = start.excludedTaskNames.map { task ->
        when {
            ':' !in task -> task
            task.startsWith(':') -> project.rootProject.resolveTaskPath(task)
            else -> invokingProject.resolveTaskPath(task)
        }
    }
    private val arguments = buildList {
        addAll(listOf("--project-cache-dir", output.resolve("cache").absolutePath))
        addAll(listOf("--no-build-cache", "--no-configuration-cache", "-Pkotlin.incremental=false"))
        // The worker needs every module to find those that depend on mutated code
        add("--no-configure-on-demand")
        start.projectProperties.filterKeys { !it.startsWith("komutant.") && it != "kotlin.incremental" }
            .forEach { (key, value) -> add("-P$key=$value") }
        start.systemPropertiesArgs.forEach { (key, value) -> add("-D$key=$value") }
        add("-Dorg.gradle.logging.level=${start.logLevel.name.lowercase()}")
        add("-P$WORKER_PROPERTY=$workerPath")
        add("-P$FILTERS_PROPERTY=${Json.encodeToString(filters)}")
        if (start.isOffline) add("--offline")
        start.initScripts.forEach { addAll(listOf("--init-script", it.absolutePath)) }
        start.includedBuilds.forEach { addAll(listOf("--include-build", it.absolutePath)) }
    }

    fun commandFor(target: MutationTarget): GradleCommand {
        val testTask = setOf(target.testTask, "${workerPath.removeSuffix(":")}:${target.testTask}")
        val buildArguments = arguments + "-P$TARGET_PROPERTY=${target.name}" + target.workerArguments +
            (excludedTasks - testTask).flatMap { listOf("--exclude-task", it) }
        // The Tooling API ignores org.gradle.daemon=false
        return if (target.platform.backend == Backend.JVM && daemonEnabled) {
            GradleCommand.Tooling(gradleHome, userHome, rootDir, buildArguments)
        } else {
            val windowsNative = target.platform == MutationPlatform.MINGW_X64
            GradleCommand.Cli(
                gradleExecutable(windowsNative) + listOf("-p", rootDir.absolutePath, "--gradle-user-home", userHome.absolutePath) +
                    buildArguments,
                windowsNative = windowsNative,
            )
        }
    }

    private fun gradleExecutable(windowsNative: Boolean): List<String> {
        if (!windowsNative) {
            return listOf(gradleHome.resolve("bin/gradle").absolutePath)
        }
        val cli = gradleHome.resolve("lib/gradle-gradle-cli-main-${GradleVersion.current().version}.jar")
        return listOf(WindowsTestJob.javaExecutable(), "-Dorg.gradle.appname=gradle", "-jar", cli.absolutePath)
    }
}

private fun Project.resolveTaskPath(path: String): String {
    val matcher = NameMatcher()
    val parts = path.removePrefix(":").split(':')
    var owner = this
    for (name in parts.dropLast(1)) {
        val children = owner.childProjects
        val candidates = if (owner == rootProject) children.keys + gradle.includedBuilds.map { it.name } else children.keys
        owner = children[matcher.find(name, candidates)] ?: return absoluteProjectPath(path)
    }
    val task = matcher.find(parts.last(), owner.tasks.names) ?: parts.last()
    return owner.absoluteProjectPath(task)
}

internal sealed interface GradleCommand {
    data class Cli(val command: List<String>, val windowsNative: Boolean = false) : GradleCommand {
        fun commandLine(arguments: List<String>, directory: Path): List<String> {
            if (!windowsNative) return command + arguments
            // Windows ProcessBuilder's default quoting drops embedded quotes in the worker's filters JSON.
            val content = (command.drop(1) + arguments).joinToString("\n", transform = ::javaArgFileArgument)
            val encoding = Charset.forName(System.getProperty("native.encoding"))
            val argumentFile = Files.writeString(directory.resolve("gradle.args"), content, encoding)
            return listOf(command.first(), "@$argumentFile")
        }
    }

    data class Tooling(val gradleHome: File, val userHome: File, val rootDir: File, val arguments: List<String>) : GradleCommand
}

private fun javaArgFileArgument(argument: String): String = buildString {
    append('"')
    for (character in argument) {
        when (character) {
            '\\', '"' -> append('\\').append(character)
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(character)
        }
    }
    append('"')
}
