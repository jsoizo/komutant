package com.jsoizo.komutant.report

import com.jsoizo.komutant.result.BaselineResult
import com.jsoizo.komutant.result.TargetOutcome
import com.jsoizo.komutant.result.TargetResult

// A GitHub comment can have 65,536 characters. The summary has up to four sections of variable length.
private const val MAX_SECTION_LENGTH = 15_000
private const val MAX_ITEMS = 50
private const val MAX_TEXT_LENGTH = 500
private const val MAX_LOCATION_LENGTH = 200
private const val MAX_SOURCE_LENGTH = 120
private const val UNCHANGED_SOURCE_LENGTH = 30

private val statusesToActOn = listOf(MutantStatus.NO_COVERAGE, MutantStatus.SURVIVED)
private val lineBreaks = Regex("""[\n\r\u0085\u2028\u2029]+""")
private val invisibleCharacters = Regex("""[\p{Cc}\p{Cf}\p{Cs}]+""")
private val backticks = Regex("`+")

internal object MarkdownSummary {
    fun render(
        module: String,
        targets: Map<String, TargetResult>,
        diffSummary: String?,
        missingTargets: List<String>,
    ): String {
        val loaded =
            targets.entries.mapNotNull { (name, target) ->
                (target as? TargetResult.ManifestLoaded)?.let { name to it }
            }
        val problems =
            listOfNotNull(missingTargetsWarning(missingTargets)) +
                targets.flatMap { (name, target) -> target.failures(name) } +
                targets.flatMap { (name, target) -> target.warnings(name) } +
                listOfNotNull(targets.values.unmatchedIncludesWarning().takeIf { missingTargets.isEmpty() })
        val mutants =
            statusesToActOn.associateWith { status -> loaded.describeMutants(status) }.filterValues { it.isNotEmpty() }
        val failed = missingTargets.isNotEmpty() || targets.values.any { it.failed }
        return buildList {
                add("## Komutant mutation report: ${code(module)}")
                if (problems.isNotEmpty()) {
                    add("**This run has problems:**")
                    add(problems.map(::code).limited("Problems").toMarkdownList())
                }
                diffSummary?.let { add(code(it)) }
                if (loaded.isNotEmpty()) {
                    add(
                        loaded
                            .map { (name, target) -> target.describeCounts(name) }
                            .limited("Targets")
                            .toMarkdownList(),
                    )
                }
                if (mutants.isEmpty() && !failed) add("Nothing to act on: no `NO_COVERAGE` or `SURVIVED` mutants.")
                mutants.forEach { (status, items) ->
                    add("### `$status`: ${items.size.mutants()}")
                    add(items.limited("`$status` mutants").toMarkdownList())
                }
            }
            .joinToString("\n\n", postfix = "\n")
    }
}

private fun TargetResult.failures(name: String): List<String> =
    when (this) {
        is TargetOutcome.ManifestUnavailable -> listOf(headline(name))
        is TargetResult.ManifestLoaded -> {
            val errors = count(MutantStatus.ERROR)
            listOfNotNull(
                headline(name).takeIf { baseline !is BaselineResult.Passed },
                "$name: ${errors.mutants()} ended in ERROR".takeIf { errors > 0 },
            )
        }
    }

private fun TargetResult.ManifestLoaded.count(status: MutantStatus): Int = mutants.count { it.outcome.status == status }

private fun Int.mutants(): String = if (this == 1) "1 mutant" else "$this mutants"

private fun TargetResult.ManifestLoaded.describeCounts(name: String): String {
    val toActOn = statusesToActOn.joinToString(", ") { "${count(it)} `$it`" }
    val others = (MutantStatus.entries - statusesToActOn).filter { count(it) > 0 }.map { "${count(it)} `$it`" }
    val suppressed = listOfNotNull("$suppressedCount suppressed".takeIf { suppressedCount > 0 })
    return (listOf("${code(name)}: **$toActOn**") + others + suppressed).joinToString(", ")
}

private fun List<Pair<String, TargetResult.ManifestLoaded>>.describeMutants(status: MutantStatus): List<String> =
    flatMap { (name, target) ->
        target.mutants.filter { it.outcome.status == status }.map { it.mutation to name }
    }
    .groupBy({ (mutation) -> mutation }, { (_, name) -> name })
    .entries
    .sortedWith(compareBy(mutationOrder) { it.key })
    .map { (mutation, names) ->
        val location = "${mutation.file}:${mutation.line}:${mutation.column}"
        val locationEnd = location.excerpt(location.length - MAX_LOCATION_LENGTH, MAX_LOCATION_LENGTH)
        val (original, replacement) = excerpts(mutation.original.onOneLine(), mutation.replacement.onOneLine())
        "${code(locationEnd)} ${mutation.mutatorName}: " +
            "${code(original)} → ${code(replacement)} (${code(names.joinToString(", "))})"
    }

private fun excerpts(original: String, replacement: String): Pair<String, String> {
    val start =
        if (maxOf(original.length, replacement.length) <= MAX_SOURCE_LENGTH) 0
        else original.commonPrefixWith(replacement).length - UNCHANGED_SOURCE_LENGTH
    return original.excerpt(start, MAX_SOURCE_LENGTH) to replacement.excerpt(start, MAX_SOURCE_LENGTH)
}

private fun String.excerpt(start: Int, maxLength: Int): String {
    val rest = drop(start.coerceAtLeast(0))
    return "${if (start > 0) "…" else ""}${rest.take(maxLength)}${if (rest.length > maxLength) "…" else ""}"
}

private fun List<String>.limited(name: String): List<String> {
    val separator = "\n- "
    val lengths = take(MAX_ITEMS).runningFold(0) { length, item -> length + separator.length + item.length }.drop(1)
    val shown = take(lengths.count { it <= MAX_SECTION_LENGTH })
    val omitted = size - shown.size
    return shown + listOfNotNull("$name not shown: $omitted. `report.html` has all of them.".takeIf { omitted > 0 })
}

private fun List<String>.toMarkdownList(): String = joinToString("\n") { "- $it" }

private fun String.onOneLine(): String =
    split(lineBreaks).map(String::trim).filter(String::isNotEmpty).joinToString(" ").replace(invisibleCharacters, " ")

private fun code(text: String): String {
    val line = text.excerpt(0, MAX_TEXT_LENGTH).onOneLine()
    val fence = "`".repeat((backticks.findAll(line).maxOfOrNull { it.value.length } ?: 0) + 1)
    val padding = if (line.isEmpty() || '`' in line) " " else ""
    return "$fence$padding$line$padding$fence"
}
