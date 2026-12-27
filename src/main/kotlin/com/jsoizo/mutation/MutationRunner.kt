package com.jsoizo.mutation

import com.jsoizo.mutation.contract.MutationManifest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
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
    private val changedFiles: Set<String>?,
) {
    private val files = MutationFiles(instrumentedBuild, target)
    private val logDirectory = output.resolve(target)

    fun plan(): TargetPlan = preparePlan(recordTimes = true)

    private fun preparePlan(recordTimes: Boolean): TargetPlan {
        Files.deleteIfExists(files.manifest.toPath())
        val log = logDirectory.resolve("build.log")
        prepare(log)?.let { return it }
        return when (val file = readManifest(files.manifest)) {
            is ManifestFile.Invalid -> TargetResult.ManifestUnavailable(file.summary, file.cause, reportPath(log))
            is ManifestFile.Valid -> {
                val collectTimes = recordTimes && clearTestTimes()
                val (baseline, duration) = measureTimedValue { runBaseline(file.manifest, "baseline", collectTimes) }
                val testTimes = if (collectTimes && baseline is BaselineResult.Passed) readTestTimes(files.testTimes) else emptyList()
                TargetPlan.ManifestLoaded(file.manifest, baseline, duration, changedFiles, testTimes)
            }
        }
    }

    private fun clearTestTimes(): Boolean =
        files.testTimes.delete() || Files.notExists(files.testTimes.toPath(), NOFOLLOW_LINKS)

    fun run(): TargetResult = when (val plan = preparePlan(recordTimes = false)) {
        is TargetResult.ManifestUnavailable -> plan
        is TargetPlan.ManifestLoaded -> runMutants(plan)
    }

    private fun runMutants(plan: TargetPlan.ManifestLoaded): TargetResult.ManifestLoaded {
        val (manifest, baseline, baselineDuration) = plan
        val mutantLimit = mutantTimeLimit(fixedMutantTimeoutSeconds, baselineDuration)
        val mutants = plan.mutations.map { (id, mutation) ->
            val verdict = when {
                baseline !is BaselineResult.Passed -> MutationVerdict.Error(listOf(Reason.BaselineDidNotPass))
                id !in plan.mutationsToRun -> MutationVerdict.NoCoverage
                else -> {
                    val run = runTests(id, "$id", mutantLimit, failFast)
                    evaluateMutant(run, baseline, id, mutationsUnchanged(manifest), failFast)
                }
            }
            MutantResult(id, mutation, verdict)
        }
        val detected = mutants.any { it.verdict is MutationVerdict.Killed || it.verdict is MutationVerdict.Timeout }
        val finalBaseline = if (detected) runBaseline(manifest, "final-baseline") else null
        return TargetResult.ManifestLoaded(baseline, mutants, manifest.skippedSources, manifest.unmatchedIncludes, finalBaseline)
    }

    private fun runBaseline(manifest: MutationManifest, logName: String, recordTimes: Boolean = false): BaselineResult {
        val limit = TimeLimit(baselineTimeoutSeconds, baselineTimeoutSeconds)
        val run = runTests(NO_MUTANT, logName, limit, failFast = false, recordTimes = recordTimes)
        return evaluateBaseline(run, manifest.mutations.map { it.id }.toSet(), mutationsUnchanged(manifest))
    }

    private fun mutationsUnchanged(manifest: MutationManifest): Boolean = when (val file = readManifest(files.manifest)) {
        is ManifestFile.Invalid -> false
        is ManifestFile.Valid -> file.manifest.mutations == manifest.mutations
    }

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
            failure(error.reportMessage())
        }
    }

    private fun runTests(
        activeId: Int, logName: String, limit: TimeLimit, failFast: Boolean, recordTimes: Boolean = false,
    ): TestExecution {
        val log = logDirectory.resolve("$logName.log")
        // Passed even if false, because the child build also reads gradle.properties
        val arguments = listOf(testTaskPath, "--rerun", "-P$FAIL_FAST_PROPERTY=$failFast", "-P$RECORD_TIMES_PROPERTY=$recordTimes")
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
