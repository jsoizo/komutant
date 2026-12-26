package com.jsoizo.mutation

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.process.ExecOutput

/** The Kotlin [files] added or modified since [mergeBase], relative to the module directory like `Mutation.file`. */
internal data class SourceDiff(val base: String, val mergeBase: String, val files: Set<String>)

/** Compares the working tree with the merge base of `HEAD` and [base]. */
internal fun sourceDiff(project: Project, base: String): SourceDiff {
    fun git(vararg arguments: String): ExecOutput = project.providers.exec { spec ->
        spec.workingDir = project.projectDir
        spec.commandLine("git", *arguments)
        // Git sets GIT_DIR in the hooks of a linked worktree and would then take the module for the root of the worktree
        spec.environment = spec.environment - setOf("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE")
        spec.isIgnoreExitValue = true
    }

    fun fail(problem: String): Nothing = throw GradleException(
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
    val changed = git("diff", "--name-only", "-z", "--no-renames", "--diff-filter=d", "--relative", mergeBase).textOrFail()
    val untracked = git("ls-files", "-z", "--others", "--exclude-standard").textOrFail()
    // The manifest has canonical paths, while Git can keep the old case of a renamed file on macOS
    val root = project.projectDir.canonicalFile
    val files = (changed + untracked).split('\u0000').filter { it.endsWith(".kt") }
        .map { root.resolve(it).canonicalFile.relativeTo(root).invariantSeparatorsPath }
    return SourceDiff(base, mergeBase, files.toSet())
}
