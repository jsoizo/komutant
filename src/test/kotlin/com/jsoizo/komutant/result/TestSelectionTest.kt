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
    fun selectsOnlyWhenAllOwnersMatchSomeButNotAllBaselineTests() {
        val alpha = TestCase("probe.AlphaTest", "alpha", false)
        val beta = TestCase("probe.BetaTest", "beta", false)
        val baseline =
            BaselineResult.Passed(
                "baseline.log",
                mapOf(alpha to 1, beta to 1),
                setOf(1),
                testClassesByHit = mapOf(1 to setOf("probe.Helper", "probe.AlphaTest")),
            )

        assertNull(baseline.selectTests(1))
        val verified = baseline.copy(testClassesByHit = mapOf(1 to setOf("probe.AlphaTest")))
        assertEquals(SelectedTests(setOf("probe.AlphaTest"), mapOf(alpha to 1)), verified.selectTests(1))
        val full = baseline.copy(testClassesByHit = mapOf(1 to setOf("probe.AlphaTest", "probe.BetaTest")))
        assertNull(full.selectTests(1))
        assertNull(baseline.selectTests(999))
    }

    @Test
    fun truncatedClassNamesDoNotBecomeSelectors() {
        directory.resolve("fork-1.log").writeText("1\tsample.Example\t\n2\tsample.A")

        assertEquals(emptyMap(), readTestHits(directory))
    }
}
