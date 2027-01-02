package com.jsoizo.komutant.execution

import com.jsoizo.komutant.Backend
import com.jsoizo.komutant.configuration.MutationFilters
import com.jsoizo.komutant.configuration.MutationTarget
import com.jsoizo.komutant.process.HostOs
import com.jsoizo.komutant.process.TestProcessCleanup
import com.jsoizo.komutant.protocol.WorkerSettings
import java.io.File
import org.gradle.api.Project
import org.gradle.util.internal.NameMatcher

internal class GradleInvocation(
    private val gradleHome: File,
    project: Project,
    output: File,
    private val filters: MutationFilters,
    private val selectRelevantTests: Boolean,
    private val daemonEnabled: Boolean,
    private val windows: Boolean = HostOs.current == HostOs.WINDOWS,
) {
    private val rootDir = project.rootDir
    private val workerPath = project.path
    private val start = project.gradle.startParameter
    private val userHome = start.gradleUserHomeDir
    private val invokingProject by lazy {
        project.rootProject.allprojects.firstOrNull { it.projectDir == start.currentDir } ?: project.rootProject
    }
    private val unqualifiedTaskNames by lazy {
        invokingProject.allprojects.flatMapTo(mutableSetOf()) { it.tasks.names }
    }
    private val excludedTasks =
        start.excludedTaskNames.map { task ->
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
        start.projectProperties
            .filterKeys { !it.startsWith("komutant.") && it != "kotlin.incremental" }
            .forEach { (key, value) -> add("-P$key=$value") }
        start.systemPropertiesArgs.forEach { (key, value) -> add("-D$key=$value") }
        add("-Dorg.gradle.logging.level=${start.logLevel.name.lowercase()}")
        if (start.isOffline) add("--offline")
        start.initScripts.forEach { addAll(listOf("--init-script", it.absolutePath)) }
        start.includedBuilds.forEach { addAll(listOf("--include-build", it.absolutePath)) }
    }

    fun commandFor(target: MutationTarget): GradleCommand {
        val settings = WorkerSettings(workerPath, target, filters, selectRelevantTests)
        val testTask = setOf(target.testTask, settings.taskPath(target.testTask))
        val exclusions = excludedTasks.filterNot { task ->
            task in testTask || (':' !in task && NameMatcher().find(task, unqualifiedTaskNames) == target.testTask)
        }
        val buildArguments = arguments + target.workerArguments + exclusions.flatMap { listOf("--exclude-task", it) }
        // gradle.bat would lose the quotes in the user's properties, and only a Tooling API build can use a Windows job
        return if (windows || (target.platform.backend == Backend.JVM && daemonEnabled)) {
            GradleCommand.Tooling(gradleHome, userHome, rootDir, buildArguments, target.testProcessCleanup, settings)
        } else {
            GradleCommand.Cli(
                listOf(
                    gradleHome.resolve("bin/gradle").absolutePath,
                    "-p",
                    rootDir.absolutePath,
                    "--gradle-user-home",
                    userHome.absolutePath,
                ) + buildArguments,
                settings,
            )
        }
    }
}

private fun Project.resolveTaskPath(path: String): String {
    val matcher = NameMatcher()
    val parts = path.removePrefix(":").split(':')
    var owner = this
    for (name in parts.dropLast(1)) {
        val children = owner.childProjects
        val candidates =
            if (owner == rootProject) children.keys + gradle.includedBuilds.map { it.name } else children.keys
        owner = children[matcher.find(name, candidates)] ?: return absoluteProjectPath(path)
    }
    val task = matcher.find(parts.last(), owner.tasks.names) ?: parts.last()
    return owner.absoluteProjectPath(task)
}

internal sealed interface GradleCommand {
    val settings: WorkerSettings

    data class Cli(val command: List<String>, override val settings: WorkerSettings) : GradleCommand

    data class Tooling(
        val gradleHome: File,
        val userHome: File,
        val rootDir: File,
        val arguments: List<String>,
        val testProcessCleanup: TestProcessCleanup,
        override val settings: WorkerSettings,
    ) : GradleCommand
}
