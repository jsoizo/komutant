package com.jsoizo.komutant.result

import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class TestSelectionTest {
    @TempDir lateinit var directory: Path

    @Test
    fun matchesTaskPrefixedAndNestedClassNames() {
        val nested = TestCase("probe.NestedJvmTest\u0024Inner", "test", false)
        val taskClass = TestCase("nodeTask.probe.AlphaTest", "test", false)

        assertTrue(nested.belongsTo("probe.NestedJvmTest*Inner"))
        assertFalse(nested.belongsTo("probe.NestedJvmTest"))
        assertTrue(taskClass.belongsTo("probe.AlphaTest"))
        assertTrue(taskClass.belongsTo("probe.*Test"))
    }

    @Test
    fun wildcardOwnersAcceptSegmentsAndKeepExactNames() {
        assertTrue(TestCase("probe.NestedJvmTest.Inner", "test", false).belongsTo("probe.NestedJvmTest*Inner"))
        assertTrue(TestCase("probe.TopLevelTestKt", "test", false).belongsTo("probe.*Kt"))
        assertFalse(TestCase("probe.OtherTest.Inner", "test", false).belongsTo("probe.OtherTest"))
    }

    @Test
    fun readsWildcardOwnersAndUnattributedRecords() {
        directory.resolve("fork-1.log").writeText("1\tprobe.NestedJvmTest*Inner\t\n2\t\t\n")

        assertEquals(mapOf(1 to setOf("probe.NestedJvmTest*Inner")), readTestHits(directory))
    }

    @Test
    fun ignoresHelperOwnersNextToTestOwners() {
        val alpha = TestCase("probe.AlphaTest", "alpha", false)
        val topLevel = TestCase("probe.TopLevelTestKt", "topLevel", false)
        val beta = TestCase("probe.BetaTest", "beta", false)
        val tests = mapOf(alpha to 1, topLevel to 1, beta to 1)
        val helpers = setOf("probe.AlphaTestKt", "probe.HelpersKt", "probe.Helper")

        assertEquals(
            SelectedTests(setOf("probe.AlphaTest"), mapOf(alpha to 1)),
            baseline(tests, helpers + "probe.AlphaTest").selectTests(1),
        )
        assertEquals(
            SelectedTests(setOf("probe.TopLevelTestKt"), mapOf(topLevel to 1)),
            baseline(tests, helpers + "probe.TopLevelTestKt").selectTests(1),
        )
        assertNull(baseline(tests, helpers).selectTests(1))
    }

    @Test
    fun ignoresOwnersWhoseBaselineTestsWereAllSkipped() {
        val alpha = TestCase("probe.AlphaTest", "alpha", false)
        val skippedAlpha = TestCase("probe.AlphaTest", "skipped", true)
        val skipped = TestCase("probe.SkippedTest", "skipped", true)
        val tests = mapOf(alpha to 1, skippedAlpha to 1, skipped to 1)

        assertEquals(
            SelectedTests(setOf("probe.AlphaTest"), mapOf(alpha to 1, skippedAlpha to 1)),
            baseline(tests, setOf("probe.AlphaTest", "probe.SkippedTest")).selectTests(1),
        )
        assertNull(baseline(tests, setOf("probe.SkippedTest")).selectTests(1))
    }

    @Test
    fun selectsNothingWhenOwnersCoverAllTestsOrAreMissing() {
        val tests =
            mapOf(TestCase("probe.AlphaTest", "alpha", false) to 1, TestCase("probe.BetaTest", "beta", false) to 1)
        val baseline = baseline(tests, setOf("probe.AlphaTest", "probe.BetaTest"))

        assertNull(baseline.selectTests(1))
        assertNull(baseline.selectTests(999))
    }

    @Test
    fun truncatedClassNamesDoNotBecomeSelectors() {
        directory.resolve("fork-1.log").writeText("1\tsample.Example\t\n2\tsample.A")

        assertEquals(emptyMap(), readTestHits(directory))
    }

    private fun baseline(tests: Map<TestCase, Int>, owners: Set<String>) =
        BaselineResult.Passed("baseline.log", tests, setOf(1), testClassesByHit = mapOf(1 to owners))
}
