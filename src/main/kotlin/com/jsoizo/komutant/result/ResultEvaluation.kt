package com.jsoizo.komutant.result

internal fun evaluateCompletedTestRun(
    exitCode: Int,
    testResults: TestResults,
    testRunFailed: Boolean,
    hits: Set<Int>,
    log: String,
): TestExecution {
    val (tests, failedTests) = testResults
    return when {
        exitCode == 1 && failedTests.isNotEmpty() ->
            TestExecution.Failed(log, hits, tests, KillCause.TestFailures(failedTests.first(), failedTests.drop(1)))
        exitCode == 1 && testRunFailed -> TestExecution.Failed(log, hits, tests, KillCause.TestTaskFailure)
        exitCode != 0 || failedTests.isNotEmpty() ->
            TestExecution.Error(log, Reason.GradleFailed(exitCode, failedTests.size), hits)
        tests.keys.all { it.skipped } -> TestExecution.Error(log, Reason.NoExecutedTests, hits)
        else -> TestExecution.Passed(log, hits, tests)
    }
}

internal fun evaluateBaseline(run: TestExecution, manifestIds: Set<Int>, mutantListUnchanged: Boolean): BaselineResult =
    when (run) {
        is TestExecution.Passed ->
            when {
                !mutantListUnchanged -> BaselineResult.Error(Reason.MutantListChangedDuringBaseline, run.log)
                run.hits.any { kotlin.math.abs(it) !in manifestIds } ->
                    BaselineResult.Error(Reason.HitsMissingFromManifest, run.log)
                else -> {
                    val eligible = run.hits.filterTo(mutableSetOf()) { it > 0 }
                    val nonDiverging =
                        run.hits.mapNotNullTo(mutableSetOf()) { hit ->
                            if (hit < 0 && -hit !in eligible) -hit else null
                        }
                    BaselineResult.Passed(
                        run.log,
                        run.tests,
                        eligible,
                        run.testTimes,
                        run.testClassesByHit,
                        nonDiverging,
                    )
                }
            }
        is TestExecution.Failed ->
            when (run.cause) {
                is KillCause.TestFailures -> BaselineResult.Error(Reason.BaselineTestsFailed(run.cause), run.log)
                KillCause.TestTaskFailure -> BaselineResult.Error(Reason.TestTaskFailed, run.log)
            }
        is TestExecution.Error -> BaselineResult.Error(run.reason, run.log)
        is TestExecution.Timeout -> BaselineResult.Timeout(run.log, run.timeoutSeconds)
    }

internal fun evaluateMutant(
    run: TestExecution,
    baseline: BaselineResult.Passed,
    activeId: Int,
    mutantListUnchanged: Boolean,
    failFast: Boolean,
    expectedTests: Map<TestCase, Int> = baseline.tests,
): MutantOutcome {
    val unexpectedHits =
        run.hits?.takeIf { hits ->
            hits.any { it != activeId } || (run is TestExecution.Recorded && hits.isEmpty())
        }
    fun inventoryChanged(tests: Map<TestCase, Int>) = unexpectedHits == null && tests != expectedTests

    val outcome =
        when (run) {
            is TestExecution.Error -> MutantOutcome.Error(run.reason, log = run.log)
            is TestExecution.Passed -> MutantOutcome.Survived(run.log, inventoryChanged(run.tests))
            is TestExecution.Failed ->
                MutantOutcome.Killed(run.log, run.cause, !failFast && inventoryChanged(run.tests))
            is TestExecution.Timeout -> MutantOutcome.Timeout(run.log, run.timeoutSeconds)
        }
    val invalidations =
        listOfNotNull(
            unexpectedHits?.let { Reason.UnexpectedHits(activeId, it) },
            Reason.MutantListChangedAfterBaseline.takeUnless { mutantListUnchanged },
        )
    return if (invalidations.isEmpty()) {
        outcome
    } else {
        val reasons = outcome.reasons() + invalidations
        MutantOutcome.Error(reasons.first(), reasons.drop(1), run.log, outcome.testFailures())
    }
}

internal fun MutantOutcome.reasons(): List<Reason.Mutant> =
    when (this) {
        MutantOutcome.NotReached -> emptyList()
        MutantOutcome.NoDivergence -> listOf(Reason.NoDivergence)
        is MutantOutcome.Survived -> listOfNotNull(Reason.TestInventoryChanged.takeIf { testInventoryChanged })
        is MutantOutcome.Killed ->
            listOfNotNull(
                Reason.TestTaskFailed.takeIf { cause is KillCause.TestTaskFailure },
                Reason.TestInventoryChanged.takeIf { testInventoryChanged },
            )
        is MutantOutcome.Timeout -> listOf(Reason.TimedOut(timeoutSeconds))
        is MutantOutcome.Error -> reasons
    }

internal fun MutantOutcome.failedTests(): List<String>? = testFailures()?.tests

private fun MutantOutcome.testFailures(): KillCause.TestFailures? =
    when (this) {
        is MutantOutcome.Killed -> cause as? KillCause.TestFailures
        is MutantOutcome.Error -> testFailures
        is MutantOutcome.Survived,
        is MutantOutcome.Timeout,
        MutantOutcome.NoDivergence,
        MutantOutcome.NotReached -> null
    }
