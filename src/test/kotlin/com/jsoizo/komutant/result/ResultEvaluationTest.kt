package com.jsoizo.komutant.result

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ResultEvaluationTest {
    private val tests = mapOf(TestCase("Boundary", "equal", skipped = false) to 1)
    private val failedTests = listOf("Boundary.equal")
    private val baseline = BaselineResult.Passed("jvm/baseline.log", tests, setOf(1))
    private val log = "jvm/1.log"

    @Test
    fun observedTestFailuresTakePrecedenceOverTheTestRunFailure() {
        assertEquals(
            TestExecution.Failed(log, setOf(1), tests, KillCause.TestFailures("Boundary.equal")),
            evaluateCompletedTestRun(1, TestResults(tests, failedTests), true, setOf(1), log),
        )
        assertEquals(
            TestExecution.Error(log, Reason.GradleFailed(exitCode = 0, failedTests = 1), setOf(1)),
            evaluateCompletedTestRun(0, TestResults(tests, failedTests), false, setOf(1), log),
        )
    }

    @Test
    fun recordedFailureNamesDoNotChangeWhenTheInputListChanges() {
        val names = mutableListOf("Boundary.equal", "Boundary.different")
        val execution = evaluateCompletedTestRun(1, TestResults(tests, names), true, setOf(1), log)

        names.clear()

        val outcome =
            assertIs<MutantOutcome.Killed>(
                evaluateMutant(execution, baseline, 1, mutantListUnchanged = true, failFast = false),
            )
        assertEquals(listOf("Boundary.equal", "Boundary.different"), outcome.failedTests())
    }

    @Test
    fun errorRetainsItsReasonsWhenTheInputListChanges() {
        val additionalReasons = mutableListOf<Reason.Mutant>(Reason.MutantListChangedAfterBaseline)
        val outcome = MutantOutcome.Error(Reason.NoExecutedTests, additionalReasons)

        additionalReasons.clear()

        assertEquals(listOf(Reason.NoExecutedTests, Reason.MutantListChangedAfterBaseline), outcome.reasons())
    }

    @Test
    fun runsWithoutExecutedTestsAreErrors() {
        val skipped = mapOf(TestCase("Boundary", "equal", skipped = true) to 1)
        for (results in listOf(TestResults(skipped, emptyList()), TestResults(emptyMap(), emptyList()))) {
            assertEquals(
                TestExecution.Error(log, Reason.NoExecutedTests, setOf(1)),
                evaluateCompletedTestRun(0, results, testRunFailed = false, setOf(1), log),
            )
        }
    }

    @Test
    fun crashedTestRunFailsTheBaseline() {
        val run = TestExecution.Failed(baseline.log, setOf(1), emptyMap(), KillCause.TestTaskFailure)

        assertEquals(
            BaselineResult.Error(Reason.TestTaskFailed, baseline.log),
            evaluateBaseline(run, setOf(1), mutantListUnchanged = true),
        )
    }

    @Test
    fun passingBaselineRequiresAnUnchangedManifestContainingEveryRecordedHit() {
        val run = TestExecution.Passed(baseline.log, baseline.hits, baseline.tests)

        assertEquals(baseline, evaluateBaseline(run, setOf(1, 2), mutantListUnchanged = true))
        assertEquals(
            BaselineResult.Error(Reason.HitsMissingFromManifest, baseline.log),
            evaluateBaseline(run, setOf(2), mutantListUnchanged = true),
        )
        assertEquals(
            BaselineResult.Error(Reason.MutantListChangedDuringBaseline, baseline.log),
            evaluateBaseline(run, setOf(1, 2), mutantListUnchanged = false),
        )
    }

    @Test
    fun timeoutWithAMissingHitAndChangedSitesReportsBothErrorsInOrder() {
        val reached = TestExecution.Timeout(log, setOf(1), 4)
        val unreached = TestExecution.Timeout(log, emptySet(), 4)

        assertEquals(
            MutantOutcome.Timeout(log, 4),
            evaluateMutant(reached, baseline, 1, mutantListUnchanged = true, failFast = false),
        )
        assertEquals(
            MutantOutcome.Error(
                Reason.TimedOut(4),
                listOf(Reason.UnexpectedHits(1, emptySet()), Reason.MutantListChangedAfterBaseline),
                log,
            ),
            evaluateMutant(unreached, baseline, 1, mutantListUnchanged = false, failFast = false),
        )
    }

    @Test
    fun invalidationRetainsFailedTestsAndReportsInventoryOnlyAfterAValidHit() {
        val changedTests = mapOf(TestCase("Boundary", "different", skipped = false) to 1)
        val failures = KillCause.TestFailures("Boundary.different")
        val run = TestExecution.Failed(log, setOf(1), changedTests, failures)

        assertEquals(
            MutantOutcome.Killed(log, failures, testInventoryChanged = true),
            evaluateMutant(run, baseline, 1, mutantListUnchanged = true, failFast = false),
        )
        assertEquals(
            MutantOutcome.Error(
                Reason.TestInventoryChanged,
                listOf(Reason.MutantListChangedAfterBaseline),
                log,
                failures,
            ),
            evaluateMutant(run, baseline, 1, mutantListUnchanged = false, failFast = false),
        )
        assertEquals(
            MutantOutcome.Error(Reason.UnexpectedHits(1, setOf(2, 3)), log = log, testFailures = failures),
            evaluateMutant(run.copy(hits = setOf(3, 2)), baseline, 1, mutantListUnchanged = true, failFast = false),
        )
    }

    @Test
    fun requiresExactlyTheActiveMutantHit() {
        val runs =
            mapOf(
                TestExecution.Passed(log, emptySet(), tests) to emptyList(),
                TestExecution.Passed(log, setOf(3), tests) to emptyList(),
                TestExecution.Failed(log, emptySet(), tests, KillCause.TestTaskFailure) to
                    listOf(Reason.TestTaskFailed),
            )
        for ((run, reasons) in runs) {
            val outcome =
                assertIs<MutantOutcome.Error>(
                    evaluateMutant(run, baseline, 1, mutantListUnchanged = true, failFast = false),
                )
            assertEquals(
                reasons + Reason.UnexpectedHits(1, run.hits),
                outcome.reasons(),
            )
            assertEquals(log, outcome.log)
        }
    }

    @Test
    fun executionErrorsSkipHitValidationAndStillReportChangedSites() {
        val run = TestExecution.Error(log, Reason.NoExecutedTests)

        assertEquals(
            MutantOutcome.Error(Reason.NoExecutedTests, listOf(Reason.MutantListChangedAfterBaseline), log),
            evaluateMutant(run, baseline, 1, mutantListUnchanged = false, failFast = false),
        )
    }
}
