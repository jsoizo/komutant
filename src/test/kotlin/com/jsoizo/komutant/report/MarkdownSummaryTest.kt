package com.jsoizo.komutant.report

import com.jsoizo.komutant.configuration.ChangedLines
import com.jsoizo.komutant.configuration.DiffScope
import com.jsoizo.komutant.configuration.SourceDiff
import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.contract.MutatorName
import com.jsoizo.komutant.result.BaselineResult
import com.jsoizo.komutant.result.KillCause
import com.jsoizo.komutant.result.MutantOutcome
import com.jsoizo.komutant.result.MutantResult
import com.jsoizo.komutant.result.Reason
import com.jsoizo.komutant.result.TargetOutcome
import com.jsoizo.komutant.result.TargetResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

private const val GITHUB_COMMENT_LIMIT = 65_536

class MarkdownSummaryTest {
    @TempDir lateinit var directory: File

    private val passed = BaselineResult.Passed("baseline.log", emptyMap(), emptySet())
    private val survived = MutantOutcome.Survived("1.log", testInventoryChanged = false)
    private val failures = KillCause.TestFailures("A.b")
    private val killed = MutantOutcome.Killed("1.log", failures, testInventoryChanged = false)

    private fun mutant(
        outcome: MutantOutcome,
        line: Int = 1,
        file: String = "src/Logic.kt",
        original: String = "a < b",
        replacement: String = "a <= b",
    ) =
        MutantResult(
            line,
            Mutation(file, line, 1, line, 6, MutatorName.EqualityOperator, original, replacement),
            outcome,
        )

    private fun target(
        vararg mutants: MutantResult,
        baseline: BaselineResult = passed,
        finalBaseline: BaselineResult? = null,
        skippedSources: List<String> = emptyList(),
        unmatchedIncludes: List<String> = emptyList(),
        suppressedCount: Int = 0,
    ) =
        TargetResult.ManifestLoaded(
            baseline,
            mutants.toList(),
            skippedSources,
            unmatchedIncludes,
            suppressedCount,
            finalBaseline,
        )

    private fun summary(
        targets: Map<String, TargetResult>,
        requestedTargets: List<String> = targets.keys.toList(),
        diff: SourceDiff? = null,
        module: String = "project ':shared'",
    ): String {
        MutationReport.write(directory, directory, targets, requestedTargets, diff = diff, module = module)
        return directory.resolve("summary.md").readText()
    }

    @Test
    fun listsEachMutantOnceForEachStatusWithItsTargets() {
        val targets =
            mapOf(
                "jvm" to
                    target(
                        mutant(survived, line = 10),
                        mutant(survived, line = 9),
                        mutant(MutantOutcome.NotReached, line = 3),
                        mutant(killed, line = 4),
                        mutant(MutantOutcome.Timeout("5.log", 3), line = 5),
                        mutant(survived, line = 20, file = "src/Boarding.kt"),
                        suppressedCount = 2,
                    ),
                "native" to target(mutant(MutantOutcome.NotReached, line = 9), mutant(survived, line = 10)),
            )

        assertEquals(
            """
            ## Komutant mutation report: `project ':shared'`

            - `jvm`: **1 `NO_COVERAGE`, 3 `SURVIVED`**, 1 `KILLED`, 1 `TIMEOUT`, 2 suppressed
            - `native`: **1 `NO_COVERAGE`, 1 `SURVIVED`**

            ### `NO_COVERAGE`: 2 mutants

            - `src/Logic.kt:3:1` EqualityOperator: `a < b` → `a <= b` (`jvm`)
            - `src/Logic.kt:9:1` EqualityOperator: `a < b` → `a <= b` (`native`)

            ### `SURVIVED`: 3 mutants

            - `src/Boarding.kt:20:1` EqualityOperator: `a < b` → `a <= b` (`jvm`)
            - `src/Logic.kt:9:1` EqualityOperator: `a < b` → `a <= b` (`jvm`)
            - `src/Logic.kt:10:1` EqualityOperator: `a < b` → `a <= b` (`jvm, native`)

            """
                .trimIndent(),
            summary(targets),
        )
    }

    @Test
    fun saysThatThereIsNothingToActOnOnlyAfterARunThatWorked() {
        val nothing = "Nothing to act on: no `NO_COVERAGE` or `SURVIVED` mutants."
        val unavailable = TargetOutcome.ManifestUnavailable("No manifest.", "Gradle exited with 1", "build.log")
        val failedBaseline = BaselineResult.Error(Reason.TestTaskFailed, "baseline.log")
        val good = target(mutant(killed))

        assertContains(summary(mapOf("jvm" to good)), nothing)
        for (bad in
            listOf(
                unavailable,
                target(baseline = failedBaseline),
                target(mutant(killed), finalBaseline = failedBaseline),
                target(mutant(MutantOutcome.Error(Reason.NoExecutedTests))),
            )) {
            assertFalse(nothing in summary(mapOf("jvm" to good, "native" to bad)))
        }
        assertFalse(nothing in summary(mapOf("jvm" to good), requestedTargets = listOf("jvm", "native")))
        assertFalse(nothing in summary(mapOf("jvm" to target(mutant(survived)))))
    }

    @Test
    fun showsProblemsBeforeTheNumbers() {
        val error = MutantOutcome.Error(Reason.NoExecutedTests)
        val targets =
            mapOf(
                "jvm" to
                    target(
                        mutant(error, line = 1),
                        mutant(error, line = 2),
                        finalBaseline = BaselineResult.Timeout("final.log", 3),
                        skippedSources = listOf("../Other.kt"),
                    ),
                "js" to
                    target(
                        mutant(error),
                        baseline = BaselineResult.Error(Reason.BaselineTestsFailed(failures), "b.log"),
                    ),
                "native" to TargetOutcome.ManifestUnavailable("No manifest.", "Gradle exited with 1", "build.log"),
            )

        val text = summary(targets, requestedTargets = targets.keys.toList() + "wasmJs")

        assertEquals(
            """
            **This run has problems:**

            - `Incomplete run. Missing results for wasmJs.`
            - `jvm: 2 mutants ended in ERROR`
            - `js baseline: ERROR (baseline tests failed)`
            - `js: 1 mutant ended in ERROR`
            - `native: No manifest. Gradle exited with 1`
            - `${targets.getValue("jvm").warnings("jvm").first()}`
            - `jvm skipped sources outside the module directory: ../Other.kt`

            - `jvm`: **0 `NO_COVERAGE`, 0 `SURVIVED`**, 2 `ERROR`
            - `js`: **0 `NO_COVERAGE`, 0 `SURVIVED`**, 1 `ERROR`

            """
                .trimIndent(),
            text.substringAfter("\n\n"),
        )
    }

    @Test
    fun showsIncludePatternsThatMatchNoFile() {
        assertContains(
            summary(mapOf("jvm" to target(unmatchedIncludes = listOf("**/a/**")))),
            "`No source file matches these include patterns: **/a/**`",
        )
    }

    @Test
    fun showsWhatADiffSelected() {
        fun diff(changedLines: ChangedLines) = SourceDiff("origin/@main", "1a2b3c", DiffScope.LINE, changedLines)
        val selected = diff(ChangedLines(mapOf("src/Logic.kt" to listOf(1..1))))

        assertContains(
            summary(mapOf("jvm" to target(mutant(survived))), diff = selected),
            "\n`Selected only the mutants on Kotlin source lines changed since 1a2b3c, the merge base with origin/@main.`\n",
        )
        assertContains(
            summary(emptyMap(), requestedTargets = listOf("jvm"), diff = diff(ChangedLines(emptyMap()))),
            "\n`No mutants were selected because no line in a Kotlin source file of this module was changed since 1a2b3c, " +
                "the merge base with origin/@main.`\n",
        )
    }

    @Test
    fun keepsUntrustedTextInsideOneCodeSpan() {
        val targets =
            mapOf(
                "a|b" to
                    target(
                        mutant(
                            survived,
                            file = "src/`x` [y](z).kt",
                            original = "\"</code> | @user \\| \$x\" +\r\n\n    # `` ``` `",
                            replacement = "`is\u202e ok`\u2028&& <!-- b",
                        ),
                    ),
            )

        assertContains(
            summary(targets, module = "project ':`a`'"),
            """
            ### `SURVIVED`: 1 mutant

            - `` src/`x` [y](z).kt:1:1 `` EqualityOperator: ```` "</code> | @user \| ${'$'}x" + # `` ``` ` ```` → `` `is  ok` && <!-- b `` (`a|b`)

            """
                .trimIndent(),
        )
        assertContains(
            summary(targets, module = "project ':`a`'"),
            "## Komutant mutation report: `` project ':`a`' ``\n",
        )
    }

    @Test
    fun keepsSpacesInPathsAndSourceText() {
        val targets =
            mapOf(
                "jvm" to
                    target(
                        mutant(
                            survived,
                            file = "src/Order  Rules.kt",
                            original = "text == \"a b\" ||\n        text == \"a  b\"",
                            replacement = "text == \"a  b\"",
                        ),
                    ),
            )

        assertContains(
            summary(targets),
            "- `src/Order  Rules.kt:1:1` EqualityOperator: " +
                "`text == \"a b\" || text == \"a  b\"` → `text == \"a  b\"` (`jvm`)\n",
        )
    }

    @Test
    fun keepsCodeSpansAroundBlankText() {
        assertContains(
            summary(mapOf("jvm" to target(mutant(survived, original = "", replacement = "\n")))),
            "EqualityOperator: `  ` → `  ` (`jvm`)\n",
        )
    }

    @Test
    fun showsTheChangedPartOfALongExpression() {
        val start = "start".repeat(100)
        val end = "end".repeat(100)
        val row =
            summary(
                    mapOf(
                        "jvm" to target(mutant(survived, original = "$start < $end", replacement = "$start <= $end")),
                    ),
                )
                .lines()
                .single { "EqualityOperator" in it }

        assertContains(row, Regex("`…[start]+ < [end]+…` → `…[start]+ <= [end]+…`"))
        assertTrue(row.length < 400)
    }

    @Test
    fun keepsTheFileNameAndLineOfALongPath() {
        val text = summary(mapOf("jvm" to target(mutant(survived, line = 12_345, file = "dir/".repeat(200) + "A.kt"))))

        assertContains(text, Regex("- `…[dir/]+/A\\.kt:12345:1` "))
    }

    @Test
    fun keepsSurvivorsAndCountsWhatItLeftOutOfManyMutants() {
        val uncovered = List(1_000) { mutant(MutantOutcome.NotReached, line = it + 1) }
        val survivors = List(60) { mutant(survived, line = it + 2_000) }

        val text = summary(mapOf("jvm" to target(*(uncovered + survivors).toTypedArray())))

        fun listed(lines: IntRange) = lines.count { "`src/Logic.kt:$it:1`" in text }
        assertEquals(50, listed(1..1_000))
        assertEquals(50, listed(2_000..2_059))
        assertContains(text, "\n- `NO_COVERAGE` mutants not shown: 950. `report.html` has all of them.\n\n")
        assertContains(text, "\n- `SURVIVED` mutants not shown: 10. `report.html` has all of them.\n")
    }

    @Test
    fun fitsInAGitHubCommentWhateverTheInput() {
        for (long in listOf("`".repeat(600), "`a".repeat(600), "\uD83D\uDE00".repeat(600))) {
            val mutants =
                listOf(MutantOutcome.NotReached, survived).flatMap { outcome ->
                    List(20) {
                        mutant(outcome, line = it + 1, file = "$long.kt", original = long, replacement = "x$long")
                    }
                }
            val targets =
                (1..20).associate {
                    "$it$long" to
                        target(
                            *mutants.toTypedArray(),
                            baseline = BaselineResult.Error(Reason.RunUnreadable(long), "baseline.log"),
                            skippedSources = listOf(long),
                        )
                }
            val diff = SourceDiff(long, "1a2b3c", DiffScope.LINE, ChangedLines(mapOf("A.kt" to listOf(1..1))))

            val text = summary(targets, targets.keys.toList() + "missing", diff, module = long)

            assertTrue(text.length < GITHUB_COMMENT_LIMIT, "${text.length} characters")
            assertFalse("?" in text)
            for (status in listOf("NO_COVERAGE", "SURVIVED")) {
                assertContains(text, Regex("### `$status`: 20 mutants\n\n- .*:1:1`* "))
                assertContains(text, "`$status` mutants not shown: ")
            }
        }
    }

    @Test
    fun separatesTheSummariesOfSeveralModules() {
        val targets = mapOf("jvm" to target(mutant(survived)))

        val both = summary(targets, module = "project ':a'") + summary(targets, module = "project ':b'")

        assertEquals(
            listOf("## Komutant mutation report: `project ':a'`", "## Komutant mutation report: `project ':b'`"),
            both.lines().filter { it.startsWith("## ") },
        )
    }
}
