package com.jsoizo.mutation

import com.jsoizo.mutation.contract.MutationManifest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.measureTimedValue

private const val SECONDS_TO_REACH_MUTANT = 180
private const val NO_MUTANT = 0

internal fun mutantTimeLimit(fixedSeconds: Int?, baseline: Duration): TimeLimit {
    if (fixedSeconds != null) return TimeLimit(fixedSeconds, fixedSeconds)
    val seconds = ceil((baseline * 3).toDouble(DurationUnit.SECONDS)).toInt() + 10
    return TimeLimit(maxOf(SECONDS_TO_REACH_MUTANT, seconds), seconds)
}

internal class MutationRunner(
    target: String,
    instrumentedBuild: File,
    private val output: File,
    private val gradleCommand: GradleCommand,
    private val buildTaskPath: String,
    private val testTaskPath: String,
    private val baselineTimeoutSeconds: Int,
    private val fixedMutantTimeoutSeconds: Int?,
    private val failFast: Boolean,
    /** Only mutants in these files run, or all of them if `null`. */
    private val changedFiles: Set<String>?,
) {
    private val files = MutationFiles(instrumentedBuild, target)
    private val logDirectory = output.resolve(target)

    fun run(): TargetResult {
        Files.deleteIfExists(files.manifest.toPath())
        val log = logDirectory.resolve("build.log")
        prepare(log)?.let { return it }
        return when (val file = readManifest(files.manifest)) {
            is ManifestFile.Invalid -> TargetResult.ManifestUnavailable(file.summary, file.cause, reportPath(log))
            is ManifestFile.Valid -> runMutants(file.manifest)
        }
    }

    private fun runMutants(manifest: MutationManifest): TargetResult.ManifestLoaded {
        val mutations = manifest.mutations.associateTo(sortedMapOf()) { it.id to it.mutation }
        fun runBaseline(logName: String): BaselineResult {
            val run = runTests(NO_MUTANT, logName, TimeLimit(baselineTimeoutSeconds, baselineTimeoutSeconds), failFast = false)
            return evaluateBaseline(run, mutations.keys, mutationsUnchanged(manifest))
        }

        val (baseline, baselineDuration) = measureTimedValue { runBaseline("baseline") }
        val mutantLimit = mutantTimeLimit(fixedMutantTimeoutSeconds, baselineDuration)
        val selected = mutations.filterValues { changedFiles == null || it.file in changedFiles }
        val mutants = selected.map { (id, mutation) ->
            val verdict = when {
                baseline !is BaselineResult.Passed -> MutationVerdict.Error(listOf(Reason.BaselineDidNotPass))
                id !in baseline.hits -> MutationVerdict.NoCoverage
                else -> {
                    val run = runTests(id, "$id", mutantLimit, failFast)
                    evaluateMutant(run, baseline, id, mutationsUnchanged(manifest), failFast)
                }
            }
            MutantResult(id, mutation, verdict)
        }
        // A test that leaves files or other state behind can make every later run fail, whatever the mutant
        val detected = mutants.any { it.verdict is MutationVerdict.Killed || it.verdict is MutationVerdict.Timeout }
        val finalBaseline = if (detected) runBaseline("final-baseline") else null
        return TargetResult.ManifestLoaded(baseline, mutants, manifest.skippedSources, manifest.unmatchedIncludes, finalBaseline)
    }

    private fun mutationsUnchanged(manifest: MutationManifest): Boolean = when (val file = readManifest(files.manifest)) {
        is ManifestFile.Invalid -> false
        is ManifestFile.Valid -> file.manifest.mutations == manifest.mutations
    }

    // Reports are copied to other machines, for example as CI artifacts
    private fun reportPath(log: File): String = log.relativeTo(output).invariantSeparatorsPath

    private fun prepare(log: File): TargetResult.ManifestUnavailable? {
        fun failure(cause: String, buildErrors: List<String> = emptyList()) = TargetResult.ManifestUnavailable(
            "Could not load the mutation manifest because the preparation build failed.", cause, reportPath(log), buildErrors,
        )
        return try {
            when (val run = runGradle(gradleCommand, listOf(buildTaskPath), log, NO_MUTANT, null)) {
                is GradleRun.Completed ->
                    if (run.exitCode == 0) null else failure("Gradle exited with ${run.exitCode}", buildErrors(log))
                is GradleRun.TimedOut -> failure(Reason.TimedOut(run.seconds).describe())
            }
        } catch (error: IOException) {
            // The log may be from an earlier build
            failure(error.reportMessage())
        }
    }

    private fun runTests(activeId: Int, logName: String, limit: TimeLimit, failFast: Boolean): TestExecution {
        val log = logDirectory.resolve("$logName.log")
        // Passed even if false, because the child build also reads gradle.properties
        val arguments = listOf(testTaskPath, "--rerun", "-P$FAIL_FAST_PROPERTY=$failFast")
        return try {
            deleteTestResults(files.testResults.toPath())
            Files.deleteIfExists(files.testRunFailure.toPath())
            when (val run = runGradle(gradleCommand, arguments, log, activeId, limit)) {
                is GradleRun.TimedOut -> TestExecution.Timeout(reportPath(log), run.hits, run.seconds)
                is GradleRun.Completed -> when (val file = readTestResults(files.testResults.toPath(), failFast)) {
                    is TestResultFiles.Invalid -> TestExecution.Error(reportPath(log), Reason.RunUnreadable(file.message))
                    is TestResultFiles.Valid -> evaluateCompletedTestRun(
                        run.exitCode, file.results, files.testRunFailure.exists(), run.hits, reportPath(log),
                    )
                }
            }
        } catch (error: IOException) {
            TestExecution.Error(reportPath(log), Reason.RunUnreadable(error.reportMessage()))
        }
    }
}
