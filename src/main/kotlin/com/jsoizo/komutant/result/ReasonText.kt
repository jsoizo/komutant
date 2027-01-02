package com.jsoizo.komutant.result

internal fun MutantOutcome.reasonText(): String? =
    reasons().takeIf { it.isNotEmpty() }?.joinToString("; ") { it.describe() }

internal fun Reason.describe(): String =
    when (this) {
        Reason.BaselineDidNotPass -> "baseline did not pass"
        is Reason.BaselineTestsFailed -> "baseline tests failed"
        Reason.HitsMissingFromManifest -> "baseline recorded hit IDs absent from manifest"
        Reason.MutantListChangedDuringBaseline -> "mutant list changed during the baseline"
        Reason.MutantListChangedAfterBaseline -> "mutant list changed after the baseline"
        Reason.NoDivergence -> "mutant run skipped because the mutation left every baseline comparison result unchanged"
        Reason.NoExecutedTests -> "test result XML is missing or has no executed tests"
        Reason.TestInventoryChanged -> "test inventory differs from baseline"
        Reason.TestTaskFailed -> "test task failed without reporting a failed test"
        is Reason.GradleFailed -> "Gradle exited with $exitCode, XML reported $failedTests failures"
        is Reason.RunUnreadable -> message
        is Reason.TimedOut -> "Gradle exceeded ${seconds}s"
        is Reason.UnexpectedHits -> "expected hit for $expected, found ${hits.sorted()}"
    }
