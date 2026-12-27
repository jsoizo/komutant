package com.jsoizo.komutant

import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.contract.MutatorName
import io.github.optimumcode.json.schema.JsonSchema
import io.github.optimumcode.json.schema.ValidationError
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportSchemaTest {
    @TempDir
    lateinit var directory: File

    private val schemaText = File("schemas/report-v1.schema.json").readText()
    private val schema = JsonSchema.fromDefinition(schemaText)
    private val definitions = Json.parseToJsonElement(schemaText).jsonObject.let { root ->
        root.getValue("\$defs").jsonObject.mapValues { it.value.jsonObject } + ("report" to root)
    }

    private fun errors(report: JsonElement): List<ValidationError> = buildList { schema.validate(report, ::add) }

    private fun errors(target: String): List<ValidationError> =
        errors(Json.parseToJsonElement("""{"schemaVersion": 1, "complete": true, "requestedTargets": ["jvm"], "targets": {"jvm": $target}}"""))

    private fun JsonObject.strings(name: String): Set<String> =
        getValue(name).jsonArray.map { it.jsonPrimitive.content }.toSet()

    private data class Field(val type: String, val required: Boolean)

    private fun SerialDescriptor.jsonType(): String = when (kind) {
        PrimitiveKind.BOOLEAN -> "boolean"
        PrimitiveKind.INT -> "integer"
        PrimitiveKind.STRING, SerialKind.ENUM -> "string"
        StructureKind.LIST -> "array"
        StructureKind.MAP, StructureKind.CLASS -> "object"
        else -> error("no JSON type for $kind")
    }

    private fun JsonObject.jsonType(): String {
        val definition = get("\$ref")?.let { definitions.getValue(it.jsonPrimitive.content.substringAfterLast('/')) } ?: this
        return definition.getValue("type").jsonPrimitive.content
    }

    @Test
    fun acceptsReportsWithEveryKindOfResult() {
        val log = "jvm/run.log"
        val failures = KillCause.TestFailures("Boundary.equal")
        val verdicts = listOf(
            MutationVerdict.NoCoverage,
            MutationVerdict.Survived(log, testInventoryChanged = true),
            MutationVerdict.Killed(log, failures, testInventoryChanged = false),
            MutationVerdict.Killed(log, KillCause.TestTaskFailure, testInventoryChanged = false),
            MutationVerdict.Timeout(log, 3),
            MutationVerdict.Error(Reason.BaselineDidNotPass),
            MutationVerdict.Error(Reason.NoExecutedTests, log = log, testFailures = failures),
        )
        val mutants = verdicts.mapIndexed { index, verdict ->
            MutantResult(index + 1, Mutation("Logic.kt", 1, 1, 1, 6, MutatorName.EqualityOperator, "a < b", "a <= b"), verdict)
        }
        val baselines = listOf(
            BaselineResult.Passed(log, emptyMap(), emptySet()),
            BaselineResult.Timeout(log, 900),
            BaselineResult.Error(Reason.BaselineTestsFailed(failures), log),
        )
        val targets = baselines.withIndex().associate { (index, baseline) ->
            "target$index" to TargetResult.ManifestLoaded(baseline, mutants, listOf("../Shared.kt"), emptyList(), baseline)
        } + ("unavailable" to TargetResult.ManifestUnavailable("No manifest.", "Gradle exited with 1", log))

        MutationReport.write(
            directory, directory, targets, requestedTargets = targets.keys.toList(),
            filters = MutationFilters(
                excludedTests = listOf("*.SlowTest"),
                includedOperators = listOf("boundary"),
                excludedOperators = listOf("elvis"),
                excludedCalls = listOf("log.*"),
                includedFiles = listOf("a/"),
                excludedFiles = listOf("b/"),
            ),
            diff = SourceDiff("main", "1a2b3c", setOf("Logic.kt")),
        )

        assertEquals(emptyList(), errors(Json.parseToJsonElement(File(directory, "report.json").readText())))
    }

    @Test
    fun describesEveryFieldOfTheReport() {
        val descriptors = mapOf(
            "report" to Report.serializer().descriptor,
            "diff" to ReportDiff.serializer().descriptor,
            "target" to ReportTarget.serializer().descriptor,
            "baseline" to ReportBaseline.serializer().descriptor,
            "manifestError" to ReportManifestError.serializer().descriptor,
            "mutant" to ReportMutant.serializer().descriptor,
        )
        val written = descriptors.mapValues { (definition, descriptor) ->
            descriptor.elementNames.withIndex().associate { (index, name) ->
                val field = descriptor.getElementDescriptor(index)
                val required = !descriptor.isElementOptional(index)
                assertFalse(required && field.isNullable, "$name would be written as null")
                name to Field(field.jsonType(), required)
            }
        }
        val described = definitions.mapValues { (_, definition) ->
            val required = definition.strings("required")
            definition.getValue("properties").jsonObject.mapValues { (name, field) ->
                Field(field.jsonObject.jsonType(), name in required)
            }
        }

        assertEquals(written, described)
    }

    @Test
    fun listsEveryStatus() {
        fun statuses(definition: String) =
            definitions.getValue(definition).getValue("properties").jsonObject.getValue("status").jsonObject.strings("enum")

        assertEquals(BaselineStatus.entries.map { it.name }.toSet(), statuses("baseline"))
        assertEquals(MutantStatus.entries.map { it.name }.toSet(), statuses("mutant"))
    }

    @Test
    fun requiresEitherABaselineOrAManifestError() {
        val baseline = """"baseline": {"status": "PASSED", "log": "jvm/baseline.log"}"""
        val manifestError = """"manifestError": {"summary": "No manifest.", "cause": "Gradle exited with 1", "log": "jvm/build.log"}"""

        assertEquals(emptyList(), errors("""{"mutants": [], $baseline}"""))
        assertEquals(emptyList(), errors("""{"mutants": [], $manifestError}"""))
        assertTrue(errors("""{"mutants": []}""").isNotEmpty())
        assertTrue(errors("""{"mutants": [], $baseline, $manifestError}""").isNotEmpty())
    }

    @Test
    fun acceptsFieldsAndMutatorNamesOfLaterReleases() {
        fun report(status: String) = Json.parseToJsonElement(
            """
            {
              "schemaVersion": 1,
              "complete": true,
              "requestedTargets": ["jvm", "native"],
              "diff": {"base": "main", "mergeBase": "1a2b3c", "newField": 1},
              "targets": {
                "jvm": {
                  "baseline": {"status": "PASSED", "log": "jvm/baseline.log", "newField": 1},
                  "mutants": [
                    {"id": 1, "file": "Logic.kt", "line": 1, "column": 1, "endLine": 1, "endColumn": 6, "mutatorName": "NewOperator",
                     "original": "a", "replacement": "b", "status": "$status", "newField": 1}
                  ],
                  "newField": 1
                },
                "native": {
                  "mutants": [],
                  "manifestError": {"summary": "No manifest.", "cause": "Gradle exited with 1", "log": "native/build.log", "newField": 1}
                }
              },
              "newField": 1
            }
            """,
        )

        assertEquals(emptyList(), errors(report("NO_COVERAGE")))
        assertTrue(errors(report("NEW_STATUS")).isNotEmpty())
    }
}
