package com.jsoizo.komutant.report

import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.result.MutantOutcome
import com.jsoizo.komutant.result.TargetOutcome
import com.jsoizo.komutant.result.TargetResult
import com.jsoizo.komutant.result.failedTests
import com.jsoizo.komutant.result.reasonText
import java.io.File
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

internal object HtmlReport {
    private val stylesheet by lazy {
        checkNotNull(javaClass.getResourceAsStream("report.css")).use { it.reader().readText() }
    }

    private val mutationOrder =
        compareBy(
            Mutation::file,
            Mutation::line,
            Mutation::column,
            Mutation::endLine,
            Mutation::endColumn,
            { it.mutatorName.name },
            Mutation::replacement,
        )

    fun render(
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
                    filters
                        .filterValues { it.isNotEmpty() }
                        .forEach { (label, values) ->
                            p { +"$label: ${values.joinToString(", ")}" }
                        }
                    diffSummary?.let { p { +it } }
                    targets
                        .flatMap { (name, target) ->
                            (target as? TargetResult.ManifestLoaded)?.describeSuppressed(name).orEmpty()
                        }
                        .forEach { p { +it } }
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
                                            code {
                                                +(line?.trim { Character.isWhitespace(it) } ?: "Source unavailable")
                                            }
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
        val (status, reason) =
            when {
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
}
