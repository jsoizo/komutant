package com.jsoizo.mutation

import kotlinx.serialization.json.Json
import org.gradle.api.Project
import org.gradle.util.internal.NameMatcher
import java.io.File

internal const val WORKER_PROPERTY = "mutation.worker"
internal const val FILTERS_PROPERTY = "mutation.filters"
internal const val CREATE_HOST_TEST_PROPERTY = "mutation.createAndroidHostTest"
internal const val TARGET_PROPERTY = "mutation.target"
internal const val RECORD_TIMES_PROPERTY = "mutation.recordTimes"
internal const val FAIL_FAST_PROPERTY = "mutation.failFast"
internal const val ACTIVE_ID_PROPERTY = "mutation.activeId"
internal const val INVOCATION_DIR_PROPERTY = "mutation.invocationDir"
internal const val ACTIVE_ID_ENV = "KOTLIN_MUTATION_ID"
internal const val HITS_ENV = "KOTLIN_MUTATION_HITS"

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
        start.projectProperties.filterKeys { !it.startsWith("mutation.") && it != "kotlin.incremental" }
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
        val buildArguments = buildList {
            addAll(arguments)
            add("-P$TARGET_PROPERTY=${target.name}")
            if (target.createAndroidHostTest) add("-P$CREATE_HOST_TEST_PROPERTY")
            for (task in excludedTasks - testTask) addAll(listOf("--exclude-task", task))
        }
        // The Tooling API ignores org.gradle.daemon=false
        return if (target.platform.backend == Backend.JVM && daemonEnabled) {
            GradleCommand.Tooling(gradleHome, userHome, rootDir, buildArguments)
        } else {
            GradleCommand.Cli(
                listOf(
                    gradleHome.resolve("bin/gradle").absolutePath, "-p", rootDir.absolutePath,
                    "--gradle-user-home", userHome.absolutePath,
                ) + buildArguments,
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
        val candidates = if (owner == rootProject) children.keys + gradle.includedBuilds.map { it.name } else children.keys
        owner = children[matcher.find(name, candidates)] ?: return absoluteProjectPath(path)
    }
    val task = matcher.find(parts.last(), owner.tasks.names) ?: parts.last()
    return owner.absoluteProjectPath(task)
}

internal sealed interface GradleCommand {
    data class Cli(val command: List<String>) : GradleCommand
    data class Tooling(val gradleHome: File, val userHome: File, val rootDir: File, val arguments: List<String>) : GradleCommand
}
