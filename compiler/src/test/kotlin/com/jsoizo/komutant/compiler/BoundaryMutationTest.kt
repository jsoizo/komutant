package com.jsoizo.komutant.compiler

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class BoundaryMutationTest {
    @TempDir lateinit var directory: File

    @Test
    fun recordsOnlyTestsAtTheBoundaryAndEvaluatesEachOperandOnce() {
        val program =
            compile(
                directory,
                operators = listOf("boundary"),
                jvm =
                    """
                    import com.jsoizo.komutant.runtime.enterScope
                    import com.jsoizo.komutant.runtime.exitScope
                    fun operand(value: Int): Int { print(value); return value }
                    fun checkLimit(value: Int) = operand(value) < operand(10)
                    fun main() {
                        for (value in listOf(9, 10, 11)) {
                            enterScope("Test" + value)
                            println(checkLimit(value))
                            exitScope("Test" + value)
                        }
                        println(operand(8).toLong() >= 10L)
                        println(operand(2).toDouble() <= 5.0)
                    }
                    """
                        .trimIndent(),
            )
        val journal = directory.resolve("journal").apply { mkdir() }
        val baseline = program.run(0, journal)
        assertEquals(listOf("910true", "1010false", "1110false", "8false", "2true"), baseline.output)
        assertEquals(setOf(-1, 1, -2, 3), baseline.hits)
        assertEquals(listOf("1\tTest10\t"), readJournal(journal, 1))
        assertEquals(emptyList(), readJournal(journal, 2))
        val selected = program.run(1)
        assertEquals(listOf("910true", "1010true", "1110false", "8false", "2true"), selected.output)
        assertEquals(setOf(1), selected.hits)
        assertEquals(baseline.output, program.run(null).output)
    }

    @Test
    fun skipsConstantsAnnotationArgumentsAndGeneratedComparisons() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boundary"),
                    jvm =
                        """
                        annotation class Enabled(val value: Boolean, val nested: BooleanArray = [])
                        const val CONSTANT = 1 < 2
                        object Constants { const val MEMBER = 3 > 2 }
                        @Enabled(1 <= 2, [2 >= 1]) class Annotated(val a: Int)
                        data class Generated(val a: Int, val b: String)
                        fun loop(a: Int, range: IntRange) { for (i in 0..a) check(i in range) }
                        fun plain(a: Int, b: Int) = a < b
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(listOf("a < b" to "a <= b"), manifest.changes())
    }

    @Test
    fun assignsIdsInRelativePathAndSourceOrder() {
        val nested =
            directory.resolve("Ahead/Last.kt").apply {
                parentFile.mkdirs()
                writeText(
                    """
                    fun first(a: Int, b: Int) = a < b
                    fun later(a: Int, b: Int) = b < a
                    """
                        .trimIndent(),
                )
            }
        val manifest =
            compile(
                    directory,
                    operators = listOf("boundary"),
                    common = "fun upper(a: Int, b: Int) = b < a",
                    jvm = "fun plain(a: Int, b: Int) = a < b",
                    extraSources = listOf(nested),
                )
                .manifest

        assertEquals(
            listOf(
                record(1, 1, 29, 1, 34, "a < b", "a <= b", file = "Ahead/Last.kt"),
                record(2, 2, 29, 2, 34, "b < a", "b <= a", file = "Ahead/Last.kt"),
                record(3, 1, 29, 1, 34, "b < a", "b <= a", file = "Common.kt"),
                record(4, 1, 29, 1, 34, "a < b", "a <= b"),
            ),
            manifest,
        )
    }

    @Test
    fun skipsCopiedExpectDefaultsEvenWhenActualSourceMatches() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boundary"),
                    common = "expect fun early(hour: Int, limit: Int, early: Boolean = hour < limit): Boolean",
                    jvm =
                        """
                        actual fun early(hour: Int, limit: Int, early: Boolean)/*hour < limit */: Boolean = early && hour < limit
                        fun ordinary(a: Int, b: Int, early: Boolean = a < b) = early
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf(
                record(1, 1, 94, 1, 106, "hour < limit", "hour <= limit"),
                record(2, 2, 47, 2, 52, "a < b", "a <= b"),
            ),
            manifest,
        )
    }

    @Test
    fun listsCompiledSourcesThatResolveOutsideTheModule() {
        val module = directory.resolve("module").apply { mkdir() }
        val shared = directory.resolve("module-shared").apply { mkdir() }
        val direct = shared.resolve("Direct.kt").apply { writeText("fun direct(a: Int, b: Int) = a < b") }
        val linked = shared.resolve("Linked.kt").apply { writeText("fun linked(a: Int, b: Int) = a < b") }
        val link = module.resolve("Link.kt")
        Files.createSymbolicLink(link.toPath(), linked.toPath())

        val program =
            compile(
                directory,
                operators = listOf("boundary"),
                jvm = "fun plain(a: Int, b: Int) = a < b",
                sourceRoot = module,
                extraSources = listOf(direct, link),
            )

        assertEquals(listOf(record(1, 1, 29, 1, 34, "a < b", "a <= b")), program.manifest)
        assertEquals(listOf("../module-shared/Direct.kt", "../module-shared/Linked.kt"), program.skippedSources)
    }
}
