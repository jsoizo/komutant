package com.jsoizo.komutant

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkerConfigurationTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun readsBackTheConfigurationOfEveryTargetAndRun() {
        val targets = listOf(
            MutationTarget.Jvm("desktop", "integrationTest"),
            MutationTarget.Native("windows", NativePlatform.MINGW_X64, "windowsTest"),
            MutationTarget.Web("web", WebRunner.WASM_NODE),
            MutationTarget.Web("web", WebRunner.WASM_NODE, "customTest"),
            MutationTarget.Android("testAndroidHostTest", createHostTest = true),
        )
        val modes = listOf(
            RunMode.Preparation,
            RunMode.Baseline(900),
            RunMode.Baseline(900, BaselineRecording.TEST_TIMES),
            RunMode.Mutant(7, TimeLimit(180, 10), failFast = true),
            RunMode.Mutant(7, TimeLimit(180, 10), failFast = false, setOf("sample.Outer\$Inner")),
        )
        val filters = MutationFilters(
            includedFiles = listOf("**/100%, \"quoted\"\\Logic.kt"),
            includedOperators = listOf(MutationOperator.SAFE_CALL),
        )
        val files = InvocationFiles(directory)

        for (target in targets) for (mode in modes) {
            val windowsJob = "Local\\Komutant-1".takeIf { target is MutationTarget.Native && mode is RunMode.Tests }
            val configuration = WorkerConfiguration(WorkerSettings(":shared", target, filters, selectRelevantTests = true), mode, windowsJob)
            files.write(configuration)
            assertEquals(configuration, WorkerInvocation(files).configuration)
        }
    }

    @Test
    fun findsEachMutationOperatorByTheIdInReports() {
        for (operator in MutationOperator.entries) assertEquals(operator, MutationOperator.fromId(operator.id))
        assertNull(MutationOperator.fromId("BOUNDARY"))
    }
}
