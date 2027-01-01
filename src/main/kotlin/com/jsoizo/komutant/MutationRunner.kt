package com.jsoizo.komutant

import com.jsoizo.komutant.contract.MutationManifest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.gradle.api.logging.Logging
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
    private val target: String,
    instrumentedBuild: File,
    private val output: File,
    private val gradleCommand: GradleCommand,
    private val buildTaskPath: String,
    private val testTaskPath: String,
    private val baselineTimeoutSeconds: Int,
    private val fixedMutantTimeoutSeconds: Int?,
    private val failFast: Boolean,
    private val changedFiles: Set<String>?,
    private val selectRelevantTests: Boolean = false,
    private val warn: (String) -> Unit = Logging.getLogger(MutationRunner::class.java)::warn,
) {
    private val files = MutationFiles(instrumentedBuild, target)
    private val logDirectory = output.resolve(target)
    // The worker build instruments test compilations only when test selection is on.
    private val selection = "-P$SELECT_RELEVANT_TESTS_PROPERTY=$selectRelevantTests"

    fun plan(): TargetPlan = preparePlan(recordTimes = true)

    private fun preparePlan(recordTimes: Boolean): TargetPlan {
        Files.deleteIfExists(files.manifest.toPath())
        val log = logDirectory.resolve("build.log")
        prepare(log)?.let { return it }
        return when (val file = readManifest(files.manifest)) {
            is ManifestFile.Invalid -> TargetResult.ManifestUnavailable(file.summary, file.cause, reportPath(log))
            is ManifestFile.Valid -> {
                file.manifest.skippedMutationsWarning(target, changedFiles)?.let(warn)
                val (baseline, duration) = measureTimedValue {
                    runBaseline(file.manifest, "baseline", recordTimes, recordTestHits = selectRelevantTests && !recordTimes)
                }
                TargetPlan.ManifestLoaded(file.manifest, baseline, duration, changedFiles)
            }
        }
    }

    fun run(): TargetResult = when (val plan = preparePlan(recordTimes = false)) {
        is TargetResult.ManifestUnavailable -> plan
        is TargetPlan.ManifestLoaded -> runMutants(plan)
    }

    private fun runMutants(plan: TargetPlan.ManifestLoaded): TargetResult.ManifestLoaded {
        val (manifest, baseline, baselineDuration) = plan
        val mutantLimit = mutantTimeLimit(fixedMutantTimeoutSeconds, baselineDuration)
        val mutants = plan.mutations.map { (id, mutation) ->
            val outcome = when {
                baseline !is BaselineResult.Passed -> MutantOutcome.Error(Reason.BaselineDidNotPass)
                id !in plan.mutationsToRun -> MutantOutcome.NotReached
                else -> runMutant(manifest, baseline, id, mutantLimit)
            }
            MutantResult(id, mutation, outcome)
        }
        val detected = mutants.any { it.outcome is MutantOutcome.Killed || it.outcome is MutantOutcome.Timeout }
        val finalBaseline = if (detected) runBaseline(manifest, "final-baseline") else null
        return TargetResult.ManifestLoaded(baseline, mutants, manifest.skippedSources, manifest.unmatchedIncludes, finalBaseline)
    }

    private fun runMutant(
        manifest: MutationManifest, baseline: BaselineResult.Passed, id: Int, limit: TimeLimit,
    ): MutantOutcome {
        val selection = baseline.selectTests(id)
        if (selection != null) {
            val log = Logging.getLogger(MutationRunner::class.java)
            log.info("Mutant $id: running selected tests ${selection.classes.sorted()}")
            val run = runTests(id, "$id-selected", limit, failFast, selected = selection)
            val unchanged = mutantListUnchanged(manifest)
            val hits = run.hits.orEmpty()
            val fallback = if (unchanged && hits.all { it == id }) selection.fallbackReason(run, id, failFast) else null
            if (fallback == null) {
                return evaluateMutant(run, baseline, id, unchanged, failFast, selection.expected)
            }
            log.info("Mutant $id: running the full suite after ${run.log}: $fallback")
        }
        val run = runTests(id, "$id", limit, failFast)
        return evaluateMutant(run, baseline, id, mutantListUnchanged(manifest), failFast)
    }

    private fun runBaseline(
        manifest: MutationManifest, logName: String, recordTimes: Boolean = false, recordTestHits: Boolean = false,
    ): BaselineResult {
        val limit = TimeLimit(baselineTimeoutSeconds, baselineTimeoutSeconds)
        val run = runTests(NO_MUTANT, logName, limit, failFast = false, recordTimes = recordTimes, recordTestHits = recordTestHits)
        return evaluateBaseline(run, manifest.mutations.map { it.id }.toSet(), mutantListUnchanged(manifest))
    }

    private fun mutantListUnchanged(manifest: MutationManifest): Boolean = when (val file = readManifest(files.manifest)) {
        is ManifestFile.Invalid -> false
        is ManifestFile.Valid -> file.manifest.mutations == manifest.mutations
    }

    private fun reportPath(log: File): String = log.relativeTo(output).invariantSeparatorsPath

    private fun prepare(log: File): TargetResult.ManifestUnavailable? {
        fun failure(cause: String, buildErrors: List<String> = emptyList()) = TargetResult.ManifestUnavailable(
            "Could not load the mutation manifest because the preparation build failed.", cause, reportPath(log), buildErrors,
        )
        return try {
            runGradle(gradleCommand, listOf(buildTaskPath, selection), log, NO_MUTANT, null) { run, _ ->
                when (run) {
                    is GradleRun.Completed ->
                        if (run.exitCode == 0) null else failure("Gradle exited with ${run.exitCode}", buildErrors(log))
                    is GradleRun.TimedOut -> failure(Reason.TimedOut(run.seconds).describe())
                }
            }
        } catch (error: IOException) {
            failure(error.reportMessage())
        }
    }

    private fun runTests(
        activeId: Int, logName: String, limit: TimeLimit, failFast: Boolean, recordTimes: Boolean = false,
        recordTestHits: Boolean = false, selected: SelectedTests? = null,
    ): TestExecution {
        val log = logDirectory.resolve("$logName.log")
        // Passed even if false, because the child build also reads gradle.properties
        val arguments = buildList {
            addAll(listOf(testTaskPath, "--rerun", "-P$FAIL_FAST_PROPERTY=$failFast", "-P$RECORD_TIMES_PROPERTY=$recordTimes"))
            add("-P$RECORD_TEST_HITS_PROPERTY=$recordTestHits")
            add(selection)
            add("-P$SELECTED_TEST_RUN_PROPERTY=${selected != null}")
            if (selected != null) {
                for (testClass in selected.classes.sorted()) addAll(listOf("--tests", testClass))
            }
        }
        return try {
            runGradle(gradleCommand, arguments, log, activeId, limit) { run, invocation ->
                val execution = when (run) {
                    is GradleRun.TimedOut -> TestExecution.Timeout(reportPath(log), run.hits, run.seconds)
                    is GradleRun.Completed -> when (val file = readTestResults(invocation.testResults, failFast)) {
                        is TestResultFiles.Invalid -> TestExecution.Error(reportPath(log), Reason.RunUnreadable(file.message), run.hits)
                        is TestResultFiles.Valid -> evaluateCompletedTestRun(
                            run.exitCode, file.results, invocation.testRunFailure.exists(), run.hits, reportPath(log),
                        )
                    }
                }
                when {
                    execution !is TestExecution.Passed -> execution
                    recordTimes -> execution.copy(testTimes = readTestTimes(invocation.testTimes))
                    recordTestHits -> execution.copy(testClassesByHit = readTestHits(invocation.testHits))
                    else -> execution
                }
            }
        } catch (error: IOException) {
            TestExecution.Error(reportPath(log), Reason.RunUnreadable(error.reportMessage()))
        }
    }
}
