package com.jsoizo.komutant

import com.jsoizo.komutant.contract.MutatorName
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.Locale
import kotlin.math.roundToInt

internal enum class BaselineStatus { PASSED, ERROR, TIMEOUT }

internal enum class MutantStatus { KILLED, SURVIVED, NO_COVERAGE, ERROR, TIMEOUT }

@Serializable
internal data class Report(
    val schemaVersion: Int,
    val complete: Boolean,
    val requestedTargets: List<String>,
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

@Serializable(with = ReportTargetSerializer::class)
internal sealed interface ReportTarget {
    val mutants: List<ReportMutant>

    @Serializable
    data class ManifestLoaded(
        val baseline: ReportBaseline,
        override val mutants: List<ReportMutant>,
        val finalBaseline: ReportBaseline? = null,
        val skippedSources: List<String> = emptyList(),
    ) : ReportTarget

    @Serializable
    @ConsistentCopyVisibility
    data class ManifestUnavailable private constructor(
        override val mutants: List<ReportMutant>,
        val manifestError: ReportManifestError,
    ) : ReportTarget {
        constructor(manifestError: ReportManifestError) : this(emptyList(), manifestError)
    }
}

// ClassDiscriminatorMode would also omit the discriminator, but a root project can bring a kotlinx-serialization that lacks it
internal object ReportTargetSerializer : JsonContentPolymorphicSerializer<ReportTarget>(ReportTarget::class) {
    override fun selectDeserializer(element: JsonElement): DeserializationStrategy<ReportTarget> {
        val target = element as? JsonObject ?: throw SerializationException("Expected a JSON object for report target")
        return if ("manifestError" in target) {
            ReportTarget.ManifestUnavailable.serializer()
        } else {
            ReportTarget.ManifestLoaded.serializer()
        }
    }
}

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
    is TargetOutcome.ManifestUnavailable -> ReportTarget.ManifestUnavailable(ReportManifestError(summary, cause, log))
    is TargetResult.ManifestLoaded -> ReportTarget.ManifestLoaded(
        baseline = baseline.toReport(),
        mutants = mutants.map { it.toReport() },
        finalBaseline = finalBaseline?.toReport(),
        skippedSources = skippedSources,
    )
}

internal fun BaselineResult.toReport(log: String = this.log): ReportBaseline = when (this) {
    is BaselineResult.Passed -> ReportBaseline(status, log = log)
    is BaselineResult.Timeout -> ReportBaseline(
        status, "Gradle exceeded ${timeoutSeconds}s; if the tests need more time, increase baselineTimeoutSeconds", log,
    )
    is BaselineResult.Error -> ReportBaseline(status, reason.describe(), log, reason.failedTests())
}

private fun Reason.Baseline.failedTests(): List<String>? = when (this) {
    is Reason.BaselineTestsFailed -> failures.tests
    Reason.HitsMissingFromManifest, Reason.MutantListChangedDuringBaseline, Reason.TestTaskFailed, is Reason.Execution -> null
}

private fun MutantResult.toReport(): ReportMutant = with(mutation) {
    ReportMutant(
        id, file, line, column, endLine, endColumn, mutatorName, original, replacement,
        outcome.status, outcome.reasonText(), outcome.log(), outcome.failedTests(),
    )
}

internal val BaselineResult.status: BaselineStatus
    get() = when (this) {
        is BaselineResult.Passed -> BaselineStatus.PASSED
        is BaselineResult.Timeout -> BaselineStatus.TIMEOUT
        is BaselineResult.Error -> BaselineStatus.ERROR
    }

internal val MutantOutcome.status: MutantStatus
    get() = when (this) {
        MutantOutcome.NotReached -> MutantStatus.NO_COVERAGE
        is MutantOutcome.Survived -> MutantStatus.SURVIVED
        is MutantOutcome.Killed -> MutantStatus.KILLED
        is MutantOutcome.Timeout -> MutantStatus.TIMEOUT
        is MutantOutcome.Error -> MutantStatus.ERROR
    }

private fun MutantOutcome.log(): String? = when (this) {
    MutantOutcome.NotReached -> null
    is MutantOutcome.Survived -> log
    is MutantOutcome.Killed -> log
    is MutantOutcome.Timeout -> log
    is MutantOutcome.Error -> log
}

internal fun MutantOutcome.reasonText(): String? =
    reasons().takeIf { it.isNotEmpty() }?.joinToString("; ") { it.describe() }

internal fun Reason.describe(): String = when (this) {
    Reason.BaselineDidNotPass -> "baseline did not pass"
    is Reason.BaselineTestsFailed -> "baseline tests failed"
    Reason.HitsMissingFromManifest -> "baseline recorded hit IDs absent from manifest"
    Reason.MutantListChangedDuringBaseline -> "mutant list changed during the baseline"
    Reason.MutantListChangedAfterBaseline -> "mutant list changed after the baseline"
    Reason.NoExecutedTests -> "test result XML is missing or has no executed tests"
    Reason.TestInventoryChanged -> "test inventory differs from baseline"
    Reason.TestTaskFailed -> "test task failed without reporting a failed test"
    is Reason.GradleFailed -> "Gradle exited with $exitCode, XML reported $failedTests failures"
    is Reason.RunUnreadable -> message
    is Reason.TimedOut -> "Gradle exceeded ${seconds}s"
    is Reason.UnexpectedHits -> "expected hit for $expected, found ${hits.sorted()}"
}

internal fun TargetOutcome.headline(name: String): String = when (this) {
    is TargetOutcome.ManifestUnavailable -> "$name: $summary $cause"
    is TargetOutcome.ManifestLoaded -> with(baseline.toReport()) {
        "$name baseline: $status" + reason?.let { " ($it)" }.orEmpty()
    }
}

internal fun TargetPlan.Executable.describe(name: String): List<String> {
    val total = mutationsToRun.size
    val mutantLabel = if (total == 1) "mutant" else "mutants"
    val rows = mutantsByFile()
        .map { (file, count) -> Triple("$count", "(${(count * 100.0 / total).roundToInt()}%)", file) }
    val countWidth = rows.maxOfOrNull { (count) -> count.length } ?: 0
    val shareWidth = rows.maxOfOrNull { (_, share) -> share.length } ?: 0
    return listOf("$name: $total $mutantLabel to run, $noCoverageCount not reached by the baseline") +
        rows.map { (count, share, file) -> "  ${count.padStart(countWidth)} ${share.padStart(shareWidth)}  $file" } +
        describeSlowestTests(name, testTimes)
}

internal fun TargetPlan.Executable.mutantsByFile(): Map<String, Int> =
    mutationsToRun.values.groupingBy { it.file }.eachCount().toList()
        .sortedWith(compareByDescending<Pair<String, Int>> { (_, count) -> count }.thenBy { (file, _) -> file }).toMap()

internal val TargetPlan.Executable.noCoverageCount: Int get() = mutations.size - mutationsToRun.size

internal fun List<TestTime>.slowestFirst(): List<TestTime> =
    sortedWith(compareByDescending(TestTime::milliseconds).thenBy(TestTime::test))

private fun describeSlowestTests(name: String, times: List<TestTime>): List<String> {
    if (times.isEmpty()) return listOf("$name: test times are not available")
    val rows = times.slowestFirst().take(10)
        .map { "%.3fs".format(Locale.ROOT, it.milliseconds / 1000.0) to it.test }
    val timeWidth = rows.maxOf { (time) -> time.length }
    return listOf("$name: slowest tests in the baseline") + rows.map { (time, test) -> "  ${time.padStart(timeWidth)}  $test" }
}

internal fun TargetOutcome.warnings(name: String): List<String> = when (this) {
    is TargetOutcome.ManifestUnavailable -> emptyList()
    is TargetPlan.ManifestLoaded -> listOfNotNull(skippedSourcesWarning(name))
    is TargetResult.ManifestLoaded -> listOfNotNull(
        finalBaseline?.takeIf { unreliable }?.toReport()?.let {
            "$name did not pass its final run without a mutation (${it.reason}), so KILLED and TIMEOUT results can be wrong. " +
                "A test may have left files or other state behind. See ${it.log}."
        },
        skippedSourcesWarning(name),
    )
}

private fun TargetOutcome.ManifestLoaded.skippedSourcesWarning(name: String): String? =
    "$name skipped sources outside the module directory: ${skippedSources.joinToString(", ")}".takeIf { skippedSources.isNotEmpty() }

internal fun Collection<TargetOutcome>.unmatchedIncludesWarning(): String? =
    map { target ->
        when (target) {
            is TargetOutcome.ManifestUnavailable -> emptySet()
            is TargetOutcome.ManifestLoaded -> target.unmatchedIncludes.toSet()
        }
    }.reduceOrNull(Set<String>::intersect)?.takeIf { it.isNotEmpty() }
        ?.let { "No source file matches these include patterns: ${it.joinToString(", ")}" }

internal fun SourceDiff.summary(targets: Collection<TargetOutcome>, complete: Boolean = true): String {
    val range = "since $mergeBase, the merge base with $base"
    return when {
        files.isEmpty() -> "No mutants were selected because no Kotlin source file of this module was added or modified $range."
        complete && targets.all { it is TargetOutcome.ManifestLoaded && !it.hasMutants } ->
            "No mutants were selected because the Kotlin source files added or modified $range have no mutants to run."
        else -> "Selected only the mutants in Kotlin source files added or modified $range."
    }
}

internal fun Throwable.reportMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName.ifEmpty { javaClass.name }
