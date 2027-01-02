package com.jsoizo.komutant.configuration

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.process.ExecOutput

internal enum class DiffScope(val id: String) {
    LINE("line"),
    FILE("file"),
}

internal data class SourceDiff(
    val base: String,
    val mergeBase: String,
    val scope: DiffScope,
    val changedLines: ChangedLines,
)

// --relative would hide the old path of a file that moved from another module
private val LINE_DIFF =
    arrayOf(
        "-c",
        "core.quotePath=false",
        "-c",
        "diff.relative=false",
        "diff",
        "--unified=0",
        "--full-index",
        "--inter-hunk-context=0",
        "--find-renames",
        "-l1000",
        "--diff-algorithm=default",
        "--indent-heuristic",
        "--diff-filter=d",
        "--text",
        "--no-ext-diff",
        "--no-textconv",
        "--no-color",
        "--no-prefix",
    )
private const val KOTLIN_FILES = ":(top)*.kt"

internal fun sourceDiff(project: Project, base: String, scope: DiffScope): SourceDiff {
    fun git(vararg arguments: String): ExecOutput =
        project.providers.exec { spec ->
            spec.workingDir = project.projectDir
            spec.commandLine("git", *arguments)
            // Git sets GIT_DIR in the hooks of a linked worktree and would then take the module for the root of the
            // worktree. GIT_DIFF_OPTS overrides --unified, and the others turn off the wildcard in KOTLIN_FILES.
            spec.environment =
                spec.environment -
                    setOf(
                        "GIT_DIR",
                        "GIT_WORK_TREE",
                        "GIT_INDEX_FILE",
                        "GIT_DIFF_OPTS",
                        "GIT_LITERAL_PATHSPECS",
                        "GIT_GLOB_PATHSPECS",
                        "GIT_NOGLOB_PATHSPECS",
                    )
            spec.isIgnoreExitValue = true
        }

    fun fail(problem: String): Nothing =
        throw GradleException(
            "Could not find the files changed since -P$DIFF_BASE_PROPERTY=$base: $problem\n" +
                "If the history is missing, run `git fetch --unshallow`, or set `fetch-depth: 0` for actions/checkout.",
        )

    fun ExecOutput.textOrFail(): String {
        if (result.get().exitValue != 0) fail(standardError.asBytes.get().decodeToString().trim())
        return standardOutput.asBytes.get().decodeToString()
    }

    val search = git("merge-base", "--end-of-options", "HEAD", base)
    if (search.result.get().exitValue == 1) fail("HEAD and $base have no merge base.")
    val mergeBase = search.textOrFail().trim()
    // The manifest has canonical paths, while Git can keep the old case of a renamed file on macOS
    val root = project.projectDir.canonicalFile

    fun inModule(file: File): File? = file.canonicalFile.takeIf { it.startsWith(root) }

    fun wholeFiles(paths: ExecOutput): List<Pair<File, IntRange>> =
        paths
            .textOrFail()
            .split('\u0000')
            .filter { it.endsWith(".kt") }
            .mapNotNull { path -> inModule(root.resolve(path))?.let { it to WHOLE_FILE } }

    val tracked =
        when (scope) {
            DiffScope.FILE ->
                wholeFiles(
                    git("diff", "--name-only", "-z", "--no-renames", "--diff-filter=d", "--relative", mergeBase),
                )
            DiffScope.LINE -> {
                val repository = File(git("rev-parse", "--show-toplevel").textOrFail().removeSuffix("\n"))
                fileDiffs(git(*LINE_DIFF, mergeBase, "--", KOTLIN_FILES).textOrFail())
                    .mapNotNull { diff -> inModule(repository.resolve(diff.path))?.let { it to diff } }
                    .flatMap { (file, diff) ->
                        val lines = if (file.hasTheLinesOf(diff.blob)) diff.lines else listOf(WHOLE_FILE)
                        lines.map { file to it }
                    }
            }
        }
    val untracked = wholeFiles(git("ls-files", "-z", "--others", "--exclude-standard"))
    val rangesByFile =
        (tracked + untracked).groupBy(
            { (file) -> file.relativeTo(root).invariantSeparatorsPath },
            { (_, lines) -> lines },
        )
    return SourceDiff(base, mergeBase, scope, ChangedLines(rangesByFile))
}

/**
 * Whether Git and the Kotlin compiler count the same lines. They do not if a clean filter changed the lines or the file
 * is a link, and only the compiler ends a line at a CR without an LF.
 */
private fun File.hasTheLinesOf(blob: String): Boolean {
    if (!isFile) return false
    val text = readText(Charsets.ISO_8859_1)
    val unixText = text.replace("\r\n", "\n")
    return '\r' !in unixText && (text.hasObjectId(blob) || unixText.hasObjectId(blob))
}

private fun String.hasObjectId(id: String): Boolean {
    val algorithm = if (id.length == 64) "SHA-256" else "SHA-1"
    val digest = MessageDigest.getInstance(algorithm).digest("blob $length\u0000$this".toByteArray(Charsets.ISO_8859_1))
    return HexFormat.of().formatHex(digest) == id
}
