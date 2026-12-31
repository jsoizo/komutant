package com.jsoizo.komutant

import kotlinx.serialization.json.Json
import org.gradle.api.Project
import org.gradle.util.internal.NameMatcher
import java.io.File

internal const val WORKER_PROPERTY = "komutant.worker"
internal const val FILTERS_PROPERTY = "komutant.filters"
internal const val CREATE_HOST_TEST_PROPERTY = "komutant.createAndroidHostTest"
internal const val TARGET_PROPERTY = "komutant.target"
internal const val TEST_TASK_PROPERTY = "komutant.testTask"
internal const val RECORD_TIMES_PROPERTY = "komutant.recordTimes"
internal const val RECORD_TEST_HITS_PROPERTY = "komutant.recordTestHits"
internal const val SELECTED_TEST_RUN_PROPERTY = "komutant.selectedTestRun"
internal const val FAIL_FAST_PROPERTY = "komutant.failFast"
internal const val ACTIVE_ID_PROPERTY = "komutant.activeId"
internal const val INVOCATION_DIR_PROPERTY = "komutant.invocationDir"
internal const val WINDOWS_JOB_PROPERTY = "komutant.windowsJob"
internal const val ACTIVE_ID_ENV = "KOMUTANT_ID"
internal const val HITS_ENV = "KOMUTANT_HITS"
internal const val TEST_HITS_ENV = "KOMUTANT_TEST_HITS"

internal val mutationEnvironmentKeys = setOf(ACTIVE_ID_ENV, HITS_ENV, TEST_HITS_ENV)

internal class GradleInvocation(
    private val gradleHome: File,
    project: Project,
    output: File,
    filters: MutationFilters,
    private val daemonEnabled: Boolean,
    private val windows: Boolean = runsOnWindows,
) {
    private val rootDir = project.rootDir
    private val workerPath = project.path
    private val start = project.gradle.startParameter
    private val userHome = start.gradleUserHomeDir
    private val invokingProject by lazy {
        project.rootProject.allprojects.firstOrNull { it.projectDir == start.currentDir } ?: project.rootProject
    }
    private val unqualifiedTaskNames by lazy { invokingProject.allprojects.flatMapTo(mutableSetOf()) { it.tasks.names } }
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
        val exclusions = excludedTasks.filterNot { task ->
            task in testTask || (':' !in task && NameMatcher().find(task, unqualifiedTaskNames) == target.testTask)
        }
        val buildArguments = arguments +
            listOf("-P$TARGET_PROPERTY=${target.name}", "-P$TEST_TASK_PROPERTY=${target.testTask}") + target.workerArguments +
            exclusions.flatMap { listOf("--exclude-task", it) }
        // A command line for gradle.bat would lose the quotes of the filters JSON
        return if (windows || (target.platform.backend == Backend.JVM && daemonEnabled)) {
            val windowsNative = target.platform == MutationPlatform.MINGW_X64
            GradleCommand.Tooling(gradleHome, userHome, rootDir, buildArguments, windowsNative)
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
    data class Tooling(
        val gradleHome: File,
        val userHome: File,
        val rootDir: File,
        val arguments: List<String>,
        val windowsNative: Boolean = false,
    ) : GradleCommand
}
