package com.jsoizo.komutant.protocol

import com.jsoizo.komutant.configuration.MutationFilters
import com.jsoizo.komutant.configuration.MutationTarget
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gradle.api.Project

/**
 * The only Komutant property passed to a worker build on its command line. [WorkerConfiguration] holds everything else.
 */
internal const val INVOCATION_DIR_PROPERTY = "komutant.invocationDir"

internal const val BUILD_TASK = "buildMutationTests"

// A lookup of alternative names fails for sealed types if the user's build brings an older kotlinx-serialization
private val json = Json { useAlternativeNames = false }

/**
 * What a worker build needs to know from the build that starts it. Only tests of a `mingwX64` target have a
 * [windowsJob].
 */
@Serializable
internal data class WorkerConfiguration(
    val settings: WorkerSettings,
    val mode: RunMode,
    val windowsJob: String? = null,
)

/** The settings that every worker build of a target shares, so that Gradle compiles the code only once. */
@Serializable
internal data class WorkerSettings(
    val projectPath: String,
    val target: MutationTarget,
    val filters: MutationFilters,
    val selectRelevantTests: Boolean,
) {
    fun taskPath(name: String): String = "${projectPath.removeSuffix(":")}:$name"
}

/** What one worker build does, and how long it can take. */
@Serializable
internal sealed interface RunMode {
    /** Compiles the code and the tests without running them. */
    @Serializable data object Preparation : RunMode

    sealed interface Tests : RunMode {
        val failFast: Boolean
    }

    @Serializable
    data class Baseline(val timeoutSeconds: Int, val recording: BaselineRecording? = null) : Tests {
        override val failFast
            get() = false
    }

    /** Runs every test if [testClasses] is null. */
    @Serializable
    data class Mutant(
        val id: Int,
        val limit: TimeLimit,
        override val failFast: Boolean,
        val testClasses: Set<String>? = null,
    ) : Tests
}

@Serializable internal data class TimeLimit(val secondsToReachMutant: Int, val secondsAfterReachingMutant: Int)

internal enum class BaselineRecording {
    TEST_TIMES,
    TEST_HITS,
}

internal class WorkerInvocation(val files: InvocationFiles) {
    val configuration: WorkerConfiguration = json.decodeFromString(files.workerConfiguration.readText())

    fun mutates(project: Project): Boolean = project.path == configuration.settings.projectPath
}

/** Returns null unless [project] is configured in a worker build. */
internal fun workerInvocation(project: Project): WorkerInvocation? {
    // Reading the start parameter makes every -P value an input of the configuration cache
    if (!project.hasProperty(INVOCATION_DIR_PROPERTY)) return null
    // The start parameter has only values from the command line, so gradle.properties cannot turn a build into a worker
    return project.gradle.startParameter.projectProperties[INVOCATION_DIR_PROPERTY]?.let {
        WorkerInvocation(InvocationFiles(File(it)))
    }
}

internal fun InvocationFiles.write(configuration: WorkerConfiguration) {
    workerConfiguration.writeText(json.encodeToString(configuration))
}
