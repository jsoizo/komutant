package com.jsoizo.mutation

import com.jsoizo.mutation.contract.MutatorName
import kotlinx.serialization.Serializable

internal enum class BaselineStatus { PASSED, ERROR, TIMEOUT }

internal enum class MutantStatus { KILLED, SURVIVED, NO_COVERAGE, ERROR, TIMEOUT }

@Serializable
internal data class Report(
    val schemaVersion: Int,
    val excludedTests: List<String> = emptyList(),
    val includedOperators: List<String> = emptyList(),
    val excludedOperators: List<String> = emptyList(),
    val excludedCalls: List<String> = emptyList(),
    val includedFiles: List<String> = emptyList(),
    val excludedFiles: List<String> = emptyList(),
    val diff: ReportDiff? = null,
    val targets: Map<String, ReportTarget>,
)

@Serializable
internal data class ReportDiff(val base: String, val mergeBase: String)

@Serializable
internal data class ReportTarget(
    val baseline: ReportBaseline? = null,
    val mutants: List<ReportMutant>,
    val finalBaseline: ReportBaseline? = null,
    val manifestError: ReportManifestError? = null,
    val skippedSources: List<String> = emptyList(),
)

@Serializable
internal data class ReportManifestError(val summary: String, val cause: String, val log: String)

@Serializable
internal data class ReportBaseline(
    val status: BaselineStatus,
    val reason: String? = null,
    val log: String,
    val failedTests: List<String>? = null,
)

@Serializable
internal data class ReportMutant(
    val id: Int,
    val file: String,
    val line: Int,
    val column: Int,
    val endLine: Int,
    val endColumn: Int,
    val mutatorName: MutatorName,
    val original: String,
    val replacement: String,
    val status: MutantStatus,
    val reason: String? = null,
    val log: String? = null,
    val failedTests: List<String>? = null,
)

internal fun TargetResult.toReport(): ReportTarget = when (this) {
    is TargetResult.ManifestUnavailable ->
        ReportTarget(mutants = emptyList(), manifestError = ReportManifestError(summary, cause, log))
    is TargetResult.ManifestLoaded ->
        ReportTarget(baseline.toReport(), mutants.map { it.toReport() }, finalBaseline?.toReport(), skippedSources = skippedSources)
}

private fun BaselineResult.toReport(): ReportBaseline = when (this) {
    is BaselineResult.Passed -> ReportBaseline(status, log = log)
    is BaselineResult.Timeout -> ReportBaseline(status, Reason.BaselineTimedOut(timeoutSeconds).describe(), log)
    is BaselineResult.Error ->
        ReportBaseline(status, reason.describe(), log, (reason as? Reason.BaselineTestsFailed)?.tests)
}

private fun MutantResult.toReport(): ReportMutant = with(mutation) {
    ReportMutant(
        id, file, line, column, endLine, endColumn, mutatorName, original, replacement,
        verdict.status, verdict.reasonText(), verdict.log(), verdict.failedTests(),
    )
}

internal val BaselineResult.status: BaselineStatus
    get() = when (this) {
        is BaselineResult.Passed -> BaselineStatus.PASSED
        is BaselineResult.Timeout -> BaselineStatus.TIMEOUT
        is BaselineResult.Error -> BaselineStatus.ERROR
    }

internal val MutationVerdict.status: MutantStatus
    get() = when (this) {
        MutationVerdict.NoCoverage -> MutantStatus.NO_COVERAGE
        is MutationVerdict.Survived -> MutantStatus.SURVIVED
        is MutationVerdict.Killed -> MutantStatus.KILLED
        is MutationVerdict.Timeout -> MutantStatus.TIMEOUT
        is MutationVerdict.Error -> MutantStatus.ERROR
    }

private fun MutationVerdict.log(): String? = when (this) {
    MutationVerdict.NoCoverage -> null
    is MutationVerdict.Survived -> log
    is MutationVerdict.Killed -> log
    is MutationVerdict.Timeout -> log
    is MutationVerdict.Error -> log
}

internal fun MutationVerdict.reasonText(): String? =
    reasons().takeIf { it.isNotEmpty() }?.joinToString("; ") { it.describe() }

internal fun Reason.describe(): String = when (this) {
    Reason.BaselineDidNotPass -> "baseline did not pass"
    is Reason.BaselineTestsFailed -> "baseline tests failed"
    Reason.HitsMissingFromManifest -> "baseline recorded hit IDs absent from manifest"
    Reason.MutationsChangedDuringBaseline -> "mutation sites changed during the baseline"
    Reason.MutationsChangedAfterBaseline -> "mutation sites changed after the baseline"
    Reason.NoExecutedTests -> "test result XML is missing or has no executed tests"
    Reason.TestInventoryChanged -> "test inventory differs from baseline"
    Reason.TestTaskFailed -> "test task failed without reporting a failed test"
    is Reason.GradleFailed -> "Gradle exited with $exitCode, XML reported $failedTests failures"
    is Reason.RunUnreadable -> message
    is Reason.TimedOut -> "Gradle exceeded ${seconds}s"
    is Reason.BaselineTimedOut ->
        "Gradle exceeded ${seconds}s; if the tests need more time, increase baselineTimeoutSeconds"
    is Reason.UnexpectedHits -> "expected hit for $expected, found ${hits.sorted()}"
}

internal fun TargetResult.headline(name: String): String = when (this) {
    is TargetResult.ManifestUnavailable -> "$name: $summary $cause"
    is TargetResult.ManifestLoaded -> with(baseline.toReport()) {
        "$name baseline: $status" + reason?.let { " ($it)" }.orEmpty()
    }
}

/** Messages about [name] that affect how to read its results. */
internal fun TargetResult.warnings(name: String): List<String> = when (this) {
    is TargetResult.ManifestUnavailable -> emptyList()
    is TargetResult.ManifestLoaded -> listOfNotNull(
        finalBaseline?.takeIf { unreliable }?.toReport()?.let {
            "$name did not pass its final run without a mutation (${it.reason}), so KILLED and TIMEOUT results can be wrong. " +
                "A test may have left files or other state behind. See ${it.log}."
        },
        "$name skipped sources outside the module directory: ${skippedSources.joinToString(", ")}".takeIf { skippedSources.isNotEmpty() },
    )
}

/** A message about includes that matched no file in any target. A target without a manifest may have matched them. */
internal fun Collection<TargetResult>.unmatchedIncludesWarning(): String? =
    map { target ->
        when (target) {
            is TargetResult.ManifestUnavailable -> emptySet()
            is TargetResult.ManifestLoaded -> target.unmatchedIncludes.toSet()
        }
    }.reduceOrNull(Set<String>::intersect)?.takeIf { it.isNotEmpty() }
        ?.let { "No source file matches these include patterns: ${it.joinToString(", ")}" }

/** Which mutations this diff selected in [targets]. Targets without a manifest and, unless [complete], later targets may have more. */
internal fun SourceDiff.summary(targets: Collection<TargetResult>, complete: Boolean = true): String {
    val range = "since $mergeBase, the merge base with $base"
    return when {
        files.isEmpty() -> "No mutation was selected, because no Kotlin source file of this module was added or modified $range."
        complete && targets.all { it is TargetResult.ManifestLoaded && it.mutants.isEmpty() } ->
            "No mutation was selected, because the Kotlin source files added or modified $range, have no mutations to run."
        else -> "Selected only the mutations in Kotlin source files added or modified $range."
    }
}

internal fun Throwable.reportMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName.ifEmpty { javaClass.name }
