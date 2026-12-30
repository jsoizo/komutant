package com.jsoizo.komutant

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object MutationPlan {
    const val LOG_DIRECTORY = "plan"
    private const val FILE_NAME = "plan.json"
    private val json = Json { prettyPrint = true }

    fun delete(output: File) {
        Files.deleteIfExists(output.toPath().resolve(FILE_NAME))
    }

    fun write(output: File, targets: Map<String, TargetPlan>, requestedTargets: List<String>, diff: SourceDiff?) {
        val plan = Plan(
            schemaVersion = 1,
            complete = diff?.files?.isEmpty() == true || targets.keys.containsAll(requestedTargets),
            requestedTargets = requestedTargets,
            diff = diff?.let { ReportDiff(it.base, it.mergeBase) },
            targets = targets.mapValues { (_, target) -> target.toPlan() },
        )
        val directory = Files.createDirectories(output.toPath())
        val file = directory.resolve(FILE_NAME)
        val temporary = Files.createTempFile(directory, "plan-", ".tmp")
        try {
            Files.writeString(temporary, json.encodeToString(plan) + "\n")
            try {
                Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file, REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun TargetPlan.toPlan(): PlanTarget = when (this) {
        is TargetResult.ManifestUnavailable -> PlanTarget(manifestError = ReportManifestError(summary, cause, "$LOG_DIRECTORY/$log"))
        is TargetPlan.ManifestLoaded -> {
            val reportBaseline = baseline.toReport("$LOG_DIRECTORY/${baseline.log}")
            if (failed) PlanTarget(baseline = reportBaseline) else PlanTarget(
                baseline = reportBaseline,
                mutantsByFile = mutantsByFile(),
                noCoverageCount = noCoverageCount,
                testTimes = testTimes.slowestFirst(),
            )
        }
    }
}

@Serializable
private data class Plan(
    val schemaVersion: Int,
    val complete: Boolean,
    val requestedTargets: List<String>,
    val diff: ReportDiff? = null,
    val targets: Map<String, PlanTarget>,
)

@Serializable
private data class PlanTarget(
    val baseline: ReportBaseline? = null,
    val manifestError: ReportManifestError? = null,
    val mutantsByFile: Map<String, Int>? = null,
    val noCoverageCount: Int? = null,
    val testTimes: List<TestTime>? = null,
)
