package com.jsoizo.komutant.result

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.TestResult.ResultType
import org.junit.jupiter.api.io.TempDir

class TestTimesTest {
    @TempDir lateinit var directory: File

    private val root = Descriptor("Gradle Test Run :jvmTest")

    @Test
    fun namesTestsSoThatTheFilterCanExcludeThem() {
        val outer = Descriptor("probe.Outer", "probe.Outer", root)
        val inner = Descriptor("probe.Outer\$Inner", "probe.Outer.Inner", outer)
        val names =
            listOf(
                Descriptor("quick()", "probe.Outer", outer) to "probe.Outer.quick",
                Descriptor("slow with spaces()", "probe.Outer", outer) to "probe.Outer.slow with spaces",
                Descriptor("nested()", "probe.Outer.Inner", inner) to "probe.Outer*Inner.nested",
                Descriptor(
                    "param(String, int[])[2]",
                    "probe.Outer.Inner",
                    Descriptor("param(String, int[])", "probe.Outer.Inner", inner),
                ) to "probe.Outer*Inner.param",
                Descriptor("dynamic()[1][2]", "probe.Outer", outer) to "probe.Outer.dynamic",
                Descriptor("plain", "probe.Outer", outer) to "probe.Outer.plain",
                Descriptor("junit4[n=[1, 2]]", "probe.Outer", outer) to "probe.Outer.junit4",
                Descriptor("returns (x) y", "probe.Outer", outer) to "probe.Outer.returns (x) y",
                Descriptor("returns (x)", "probe.Outer", outer) to "probe.Outer.returns (x)",
                Descriptor("orphan()", "probe.Orphan", root) to "probe.Orphan.orphan",
            )

        assertEquals(names.map { (_, name) -> TestTime(name, 5) }, record(names.map { (test) -> test to Result(5) }))
    }

    @Test
    fun sumsTheRunsOfATestAndLeavesOutSkippedTests() {
        val suite = Descriptor("probe.Times", "probe.Times", root)
        fun test(name: String) = Descriptor(name, "probe.Times", suite)

        assertEquals(
            listOf(TestTime("probe.Times.param", 70), TestTime("probe.Times.quick", 5)),
            record(
                listOf(
                    test("param(int)[1]") to Result(30),
                    test("quick()") to Result(5),
                    test("param(int)[2]") to Result(40),
                    test("param(int)[3]") to Result(100, ResultType.SKIPPED),
                    test("skipped()") to Result(100, ResultType.SKIPPED),
                ),
            ),
        )
    }

    @Test
    fun hasNoTimesIfTheFileIsMissing() {
        assertEquals(emptyList(), readTestTimes(directory.resolve("times.json")))
    }

    @Test
    fun ignoresIncompleteOrUnreadableTimes() {
        val file = directory.resolve("times.json")
        file.writeText("[{")
        assertEquals(emptyList(), readTestTimes(file))
        assertEquals(emptyList(), readTestTimes(directory))
    }

    @Test
    fun aFailedWriteDoesNotFailTheTestTask() {
        TestTimeRecorder(directory).afterSuite(root, Result(0))
    }

    private fun record(tests: List<Pair<TestDescriptor, TestResult>>): List<TestTime> {
        val file = directory.resolve("mutation/times.json")
        val recorder = TestTimeRecorder(file)
        tests.forEach { (test, result) -> recorder.afterTest(test, result) }
        recorder.afterSuite(root, Result(0))
        return readTestTimes(file)
    }

    private class Descriptor(
        private val name: String,
        private val className: String? = null,
        private val parent: TestDescriptor? = null,
    ) : TestDescriptor {
        override fun getName() = name

        override fun getDisplayName() = name

        override fun getClassName() = className

        override fun isComposite() = false

        override fun getParent() = parent
    }

    private class Result(private val milliseconds: Long, private val type: ResultType = ResultType.SUCCESS) :
        TestResult {
        override fun getResultType() = type

        override fun getStartTime() = 1_000L

        override fun getEndTime() = 1_000L + milliseconds

        override fun getException(): Throwable? = null

        override fun getExceptions() = emptyList<Throwable>()

        override fun getFailures() = emptyList<TestFailure>()

        override fun getAssumptionFailure(): TestFailure? = null

        override fun getTestCount() = 1L

        override fun getSuccessfulTestCount() = 0L

        override fun getFailedTestCount() = 0L

        override fun getSkippedTestCount() = 0L
    }
}
