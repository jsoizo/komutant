package com.jsoizo.komutant.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class RuntimeSelectTest {
    @TempDir lateinit var directory: File

    @Test
    fun jvmRuntimeCompilesInStrictExplicitApiMode() {
        compileModule(
            listOf(runtimeSources.resolve("common.kt"), runtimeSources.resolve("jvm.kt")),
            listOf(testedStdlib),
            directory.resolve("runtime"),
            listOf("-Xexplicit-api=strict"),
        )
    }

    @Test
    fun selectsOnlyTheActiveIdAndRecordsWhatWasReached() {
        val program =
            compile(
                directory,
                jvm =
                    """
                    import com.jsoizo.komutant.runtime.select
                    fun main() = println(listOf(1, 2, 1, 65_535, 65_536, 65_536).map { select(it) })
                    """
                        .trimIndent(),
            )
        fun run(id: Int?) = program.run(id).let { it.output.single() to it.hits }

        assertEquals("[false, false, false, false, false, false]" to emptySet(), run(null))
        assertEquals("[false, false, false, false, false, false]" to setOf(1, 2, 65_535, 65_536), run(0))
        assertEquals("[true, false, true, false, false, false]" to setOf(1), run(1))
        assertEquals("[false, false, false, false, true, true]" to setOf(65_536), run(65_536))
        assertEquals("[false, false, false, false, false, false]" to emptySet(), run(3))
    }

    @Test
    fun recordsEachReachedIdOnce() {
        val platform =
            directory.resolve("Platform.kt").apply {
                writeText(
                    """
                    package com.jsoizo.komutant.runtime
                    internal fun environment(name: String): String? = System.getenv(name)
                    internal fun recordHit(directory: String, id: Int) = println(id)
                    internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = null
                    """
                        .trimIndent(),
                )
            }
        val main =
            directory.resolve("Main.kt").apply {
                writeText(
                    """
                    import com.jsoizo.komutant.runtime.select
                    fun main() {
                        val ids = listOf(1, 65_535, 65_536, 65_537, 1_000_000)
                        ids.forEach { id -> repeat(3) { select(id) } }
                        ids.forEach { select(it) }
                    }
                    """
                        .trimIndent(),
                )
            }
        val classes = directory.resolve("classes")
        compileModule(listOf(runtimeSources.resolve("common.kt"), platform, main), listOf(testedStdlib), classes)
        val run =
            runProgram(
                listOf(classes, File(testedStdlib)),
                "MainKt",
                emptyList(),
                mapOf("KOMUTANT_ID" to "0", "KOMUTANT_HITS" to directory.path),
            )

        assertEquals(ProcessRun(0, "1\n65535\n65536\n65537\n1000000\n"), run)
    }
}
