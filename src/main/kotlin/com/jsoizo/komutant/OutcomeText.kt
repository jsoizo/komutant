package com.jsoizo.komutant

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
