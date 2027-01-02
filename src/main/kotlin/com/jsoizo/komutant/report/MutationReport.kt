package com.jsoizo.komutant.report

import com.jsoizo.komutant.configuration.MutationFilters
import com.jsoizo.komutant.configuration.SourceDiff
import com.jsoizo.komutant.result.TargetResult
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json

internal object MutationReport {
    private val json = Json { prettyPrint = true }

    private fun files(output: File) = listOf("report.json", "report.html", "summary.md").map { File(output, it) }

    fun delete(output: File) {
        rejectSymbolicLink(output.toPath(), "reports")
        files(output).forEach { Files.deleteIfExists(it.toPath()) }
    }

    fun write(
        output: File,
        projectDir: File,
        targets: Map<String, TargetResult>,
        requestedTargets: List<String>,
        filters: MutationFilters = MutationFilters(),
        diff: SourceDiff? = null,
        module: String = projectDir.name,
    ) {
        val missingTargets = if (diff?.changedLines?.isEmpty() == true) emptyList() else requestedTargets - targets.keys
        val filterLabels =
            mapOf(
                "Included files" to filters.includedFiles,
                "Excluded files" to filters.excludedFiles,
                "Excluded tests" to filters.excludedTests,
                "Included mutation operators" to filters.includedOperators.map { it.id },
                "Excluded mutation operators" to filters.excludedOperators.map { it.id },
                "Excluded calls" to filters.excludedCalls,
            )
        val report =
            Report(
                schemaVersion = 1,
                complete = missingTargets.isEmpty(),
                requestedTargets = requestedTargets,
                excludedTests = filters.excludedTests,
                includedOperators = filters.includedOperators.map { it.id },
                excludedOperators = filters.excludedOperators.map { it.id },
                excludedCalls = filters.excludedCalls,
                includedFiles = filters.includedFiles,
                excludedFiles = filters.excludedFiles,
                diff = diff?.toReport(),
                targets = targets.mapValues { (_, target) -> target.toReport() },
            )
        val (jsonFile, htmlFile, summaryFile) = files(output)
        rejectSymbolicLink(output.toPath(), "reports")
        files(output).forEach { rejectSymbolicLink(it.toPath(), it.name) }
        val jsonText = json.encodeToString(report) + "\n"
        val diffSummary = diff?.summary(targets.values, report.complete)
        val htmlText = HtmlReport.render(projectDir, targets, filterLabels, diffSummary, missingTargets)
        val summaryText = MarkdownSummary.render(module, targets, diffSummary, missingTargets)
        writeReportFile(jsonFile, jsonText)
        writeReportFile(htmlFile, htmlText)
        writeReportFile(summaryFile, summaryText)
    }
}
