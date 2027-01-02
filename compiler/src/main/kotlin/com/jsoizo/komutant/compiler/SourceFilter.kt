package com.jsoizo.komutant.compiler

internal class SourceFilter(includes: List<String> = emptyList(), excludes: List<String> = emptyList()) {
    private val includes = includes.map(::PathPattern)
    private val excludes = excludes.map(::PathPattern)

    fun selects(path: String): Boolean =
        (includes.isEmpty() || includes.any { it.matches(path) }) && excludes.none { it.matches(path) }

    fun unmatchedIncludes(paths: List<String>): List<String> =
        includes.filter { include -> paths.none(include::matches) }.map { it.text }
}

private class PathPattern(val text: String) {
    private val regex =
        (if (text.endsWith('/') || text.endsWith('\\')) "$text**" else text)
            .split('/', '\\')
            .filter { it.isNotEmpty() }
            .joinToString("") { segment -> if (segment == "**") "(?:[^/]+/)*" else segmentRegex(segment) + "/" }
            .toRegex()

    fun matches(path: String): Boolean = regex.matches("$path/")
}

private val wildcardOrText = Regex("""[*?]|[^*?]+""")

private fun segmentRegex(segment: String): String =
    wildcardOrText.replace(segment) { part ->
        when (part.value) {
            "*" -> "[^/]*"
            "?" -> "[^/]"
            else -> Regex.escape(part.value)
        }
    }
