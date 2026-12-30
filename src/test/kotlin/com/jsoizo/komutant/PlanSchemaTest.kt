package com.jsoizo.komutant

import com.jsoizo.komutant.contract.ManifestEntry
import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.contract.MutationManifest
import com.jsoizo.komutant.contract.MutatorName
import io.github.optimumcode.json.schema.JsonSchema
import io.github.optimumcode.json.schema.ValidationError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

class PlanSchemaTest {
    @TempDir
    lateinit var directory: File

    private val schema = JsonSchema.fromDefinition(File("schemas/plan-v1.schema.json").readText())

    private fun errors(plan: JsonElement): List<ValidationError> = buildList { schema.validate(plan, ::add) }

    @Test
    fun acceptsPlansWithEveryKindOfTargetResult() {
        val mutation = Mutation("Logic.kt", 1, 1, 1, 6, MutatorName.EqualityOperator, "a < b", "a <= b")
        val manifest = MutationManifest(listOf(ManifestEntry(1, mutation)), skippedSources = emptyList())
        val targets = mapOf(
            "passed" to TargetPlan.ManifestLoaded(
                manifest,
                BaselineResult.Passed("passed/baseline.log", emptyMap(), setOf(1), listOf(TestTime("LogicTest.boundary", 42))),
                Duration.ZERO,
                changedFiles = null,
            ),
            "failed" to TargetPlan.ManifestLoaded(
                manifest, BaselineResult.Error(Reason.NoExecutedTests, "failed/baseline.log"), Duration.ZERO, changedFiles = null,
            ),
            "timedOut" to TargetPlan.ManifestLoaded(
                manifest, BaselineResult.Timeout("timedOut/baseline.log", 900), Duration.ZERO, changedFiles = null,
            ),
            "unavailable" to TargetResult.ManifestUnavailable("No manifest.", "Gradle exited with 1", "unavailable/build.log"),
        )

        MutationPlan.write(directory, targets, targets.keys.toList(), diff = SourceDiff("main", "1a2b3c", setOf("Logic.kt")))

        assertEquals(emptyList(), errors(Json.parseToJsonElement(directory.resolve("plan.json").readText())))
    }

    @Test
    fun rejectsPassingBaselineWithoutCountsOrTimings() {
        val plan = Json.parseToJsonElement(
            """
            {
              "schemaVersion": 1,
              "complete": true,
              "requestedTargets": ["jvm"],
              "targets": {"jvm": {"baseline": {"status": "PASSED", "log": "plan/jvm/baseline.log"}}}
            }
            """,
        )

        assertTrue(errors(plan).isNotEmpty())
    }
}
