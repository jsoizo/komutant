package com.jsoizo.mutation.compiler

/** Selects source files by their path relative to the module directory. Without `includes`, it selects all but the `excludes`. */
internal class SourceFilter(includes: List<String> = emptyList(), excludes: List<String> = emptyList()) {
    private val includes = includes.map(::PathPattern)
    private val excludes = excludes.map(::PathPattern)

    fun selects(path: String): Boolean =
        (includes.isEmpty() || includes.any { it.matches(path) }) && excludes.none { it.matches(path) }

    fun unmatchedIncludes(paths: List<String>): List<String> =
        includes.filter { include -> paths.none(include::matches) }.map { it.text }
}

/** An Ant-style pattern, as in Gradle's `include` and `exclude`. */
private class PathPattern(val text: String) {
    private val regex = (if (text.endsWith('/') || text.endsWith('\\')) "$text**" else text)
        .split('/', '\\').filter { it.isNotEmpty() }
        .joinToString("") { segment -> if (segment == "**") "(?:[^/]+/)*" else segmentRegex(segment) + "/" }
        .toRegex()

    // The regex ends every segment with a slash, so that `**` can also match no segment
    fun matches(path: String): Boolean = regex.matches("$path/")
}

private val wildcardOrText = Regex("""[*?]|[^*?]+""")

private fun segmentRegex(segment: String): String = wildcardOrText.replace(segment) { part ->
    when (part.value) {
        "*" -> "[^/]*"
        "?" -> "[^/]"
        else -> Regex.escape(part.value)
    }
}
