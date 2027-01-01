package com.jsoizo.komutant

import com.jsoizo.komutant.contract.Mutation
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.TD
import kotlinx.html.body
import kotlinx.html.code
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.html
import kotlinx.html.lang
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.stream.appendHTML
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.unsafe
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal object MutationReport {
    private val json = Json { prettyPrint = true }
    private val stylesheet by lazy {
        checkNotNull(javaClass.getResourceAsStream("report.css")).use { it.reader().readText() }
    }

    private val mutationOrder = compareBy(
        Mutation::file, Mutation::line, Mutation::column, Mutation::endLine, Mutation::endColumn,
        { it.mutatorName.name }, Mutation::replacement,
    )

    private fun files(output: File) = listOf(File(output, "report.json"), File(output, "report.html"))

    fun delete(output: File) = files(output).forEach { Files.deleteIfExists(it.toPath()) }

    fun write(
        output: File,
        projectDir: File,
        targets: Map<String, TargetResult>,
        requestedTargets: List<String>,
        filters: MutationFilters = MutationFilters(),
        diff: SourceDiff? = null,
    ) {
        val missingTargets = if (diff?.files?.isEmpty() == true) emptyList() else requestedTargets - targets.keys
        val filterLabels = mapOf(
            "Included files" to filters.includedFiles,
            "Excluded files" to filters.excludedFiles,
            "Excluded tests" to filters.excludedTests,
            "Included mutation operators" to filters.includedOperators.map { it.id },
            "Excluded mutation operators" to filters.excludedOperators.map { it.id },
            "Excluded calls" to filters.excludedCalls,
        )
        val report = Report(
            schemaVersion = 1,
            complete = missingTargets.isEmpty(),
            requestedTargets = requestedTargets,
            excludedTests = filters.excludedTests,
            includedOperators = filters.includedOperators.map { it.id },
            excludedOperators = filters.excludedOperators.map { it.id },
            excludedCalls = filters.excludedCalls,
            includedFiles = filters.includedFiles,
            excludedFiles = filters.excludedFiles,
            diff = diff?.let { ReportDiff(it.base, it.mergeBase) },
            targets = targets.mapValues { (_, target) -> target.toReport() },
        )
        Files.createDirectories(output.toPath())
        val (jsonFile, htmlFile) = files(output)
        jsonFile.writeText(json.encodeToString(report) + "\n")
        htmlFile.writeText(render(projectDir, targets, filterLabels, diff?.summary(targets.values, report.complete), missingTargets))
    }

    private fun render(
        projectDir: File,
        targets: Map<String, TargetResult>,
        filters: Map<String, List<String>>,
        diffSummary: String?,
        missingTargets: List<String>,
    ): String {
        val outcomesByTarget = targets.mapValues { (_, target) ->
            when (target) {
                is TargetOutcome.ManifestUnavailable -> emptyMap()
                is TargetResult.ManifestLoaded -> target.mutants.associate { it.mutation to it.outcome }
            }
        }
        val mutations = outcomesByTarget.values.flatMap { it.keys }.distinct().sortedWith(mutationOrder)
        val sources = mutations.map { it.file }.distinct().associateWith { readSource(projectDir, it) }
        return buildString {
            appendLine("<!doctype html>")
            appendHTML(prettyPrint = false).html {
                lang = "en"
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title("Komutant mutation report")
                    style { unsafe { +stylesheet } }
                }
                body {
                    h1 { +"Komutant mutation report" }
                    if (missingTargets.isNotEmpty()) {
                        p { +"Incomplete run. Missing results for ${missingTargets.joinToString(", ")}." }
                    }
                    p {
                        +targets.entries.joinToString(" · ") { (name, target) -> target.headline(name) }
                    }
                    filters.filterValues { it.isNotEmpty() }.forEach { (label, values) ->
                        p { +"$label: ${values.joinToString(", ")}" }
                    }
                    diffSummary?.let { p { +it } }
                    targets.flatMap { (name, target) -> target.warnings(name) }.forEach { p { +it } }
                    if (missingTargets.isEmpty()) {
                        targets.values.unmatchedIncludesWarning()?.let { p { +it } }
                    }
                    main {
                        table {
                            thead {
                                tr {
                                    th { +"Source" }
                                    targets.keys.forEach { th { +it } }
                                }
                            }
                            tbody {
                                mutations.forEach { mutation ->
                                    val line = sources.getValue(mutation.file).getOrNull(mutation.line - 1)
                                    tr {
                                        td {
                                            small { +"${mutation.file}:${mutation.line}:${mutation.column}" }
                                            code { +(line?.trim { Character.isWhitespace(it) } ?: "Source unavailable") }
                                            small { +mutation.mutatorName.name }
                                            code { +"${mutation.original} → ${mutation.replacement}" }
                                        }
                                        targets.forEach { (name, target) ->
                                            td { result(target, outcomesByTarget.getValue(name)[mutation]) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    p {
                        inlineCode("SURVIVED")
                        +": all tests passed with the mutation. "
                        inlineCode("NO_COVERAGE")
                        +": the baseline run (with no active mutant) never reached a state where the mutation could change behavior. "
                        inlineCode("ABSENT")
                        +": no matching entry in this target's manifest."
                    }
                }
            }
            appendLine()
        }
    }

    private fun TD.result(target: TargetResult, outcome: MutantOutcome?) {
        val (status, reason) = when {
            outcome != null -> outcome.status.name to outcome.reasonText()
            target is TargetOutcome.ManifestUnavailable -> MutantStatus.ERROR.name to target.summary
            else -> "ABSENT" to null
        }
        span(status) { +status }
        reason?.let { p { +it } }
        outcome?.failedTests().orEmpty().forEach { code { +it } }
    }

    private fun FlowOrPhrasingContent.inlineCode(text: String) = code {
        style = "display:inline"
        +text
    }

    private fun readSource(projectDir: File, file: String): List<String> {
        return try {
            val root = projectDir.toPath().toRealPath()
            val relative = Path.of(file)
            val source = root.resolve(relative).normalize()
            if (relative.isAbsolute || !source.startsWith(root)) {
                return emptyList()
            }
            val realSource = source.toRealPath()
            if (realSource.startsWith(root) && Files.isRegularFile(realSource)) {
                Files.readAllLines(realSource)
            } else {
                emptyList()
            }
        } catch (_: IOException) {
            emptyList()
        } catch (_: InvalidPathException) {
            emptyList()
        }
    }
}
