package com.jsoizo.komutant.configuration

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.io.TempDir

class SourceDiffTest {
    @TempDir lateinit var directory: File

    private val repository
        get() = directory.resolve("repository").apply { mkdirs() }

    private val module
        get() = repository.resolve("module")

    @Test
    fun collectsCommittedStagedUnstagedAndUntrackedChanges() {
        val base = createRepository("Committed.kt", "Staged.kt", "Unstaged.kt", "Unchanged.kt")
        write("Committed.kt", "changed")
        commit()
        write("Staged.kt", "changed")
        git("add", ".")
        write("Unstaged.kt", "changed")
        write("src/Untracked.kt", "new")

        assertEquals(
            SourceDiff("base", base, setOf("Committed.kt", "Staged.kt", "Unstaged.kt", "src/Untracked.kt")),
            diff(),
        )
    }

    @Test
    fun treatsARenamedFileAsAddedAndLeavesOutADeletedFile() {
        createRepository("Old.kt", "Deleted.kt", "DeletedLater.kt")
        git("mv", "module/Old.kt", "module/New.kt")
        git("rm", "-q", "module/Deleted.kt")
        commit()
        module.resolve("DeletedLater.kt").delete()

        assertEquals(setOf("New.kt"), diff().files)
    }

    @Test
    fun usesTheFileNameOnDiskIfOnlyItsCaseChanged() {
        createRepository("Route.kt")
        module.resolve("Route.kt").renameTo(module.resolve("route.kt"))
        write("route.kt", "changed")

        assertEquals(setOf("route.kt"), diff().files)
    }

    @Test
    fun leavesOutIgnoredFilesOtherModulesAndOtherFileTypes() {
        createRepository("Logic.kt")
        repository.resolve(".gitignore").writeText("generated/\n")
        write("generated/Generated.kt", "new")
        write("build.gradle.kts", "new")
        write("Logic.java", "new")
        repository.resolve("other").mkdirs()
        repository.resolve("other/Tracked.kt").writeText("new")
        git("add", "other")
        repository.resolve("other/Untracked.kt").writeText("new")

        assertEquals(emptySet(), diff().files)
    }

    @Test
    fun readsPathsWithSpacesAndNonAsciiText() {
        createRepository("価格 表.kt")
        write("価格 表.kt", "changed")
        write("src/新しい 価格.kt", "new")

        assertEquals(setOf("価格 表.kt", "src/新しい 価格.kt"), diff().files)
    }

    @Test
    fun leavesOutCommitsMadeOnlyOnTheBaseBranch() {
        val branchPoint = createRepository("Logic.kt", "Price.kt")
        write("Logic.kt", "changed")
        commit()
        git("switch", "-q", "base")
        write("Price.kt", "changed on the base branch")
        commit()
        git("switch", "-q", "work")

        assertEquals(SourceDiff("base", branchPoint, setOf("Logic.kt")), diff())
    }

    @Test
    fun explainsHowToGetTheHistoryIfThereIsNoMergeBase() {
        createRepository("Logic.kt")
        write("Logic.kt", "changed")
        commit()
        git("switch", "-q", "base")
        write("Logic.kt", "changed on the base branch")
        commit()
        val shallow = directory.resolve("shallow")
        git(
            "clone",
            "-q",
            "--depth=1",
            "--no-single-branch",
            "--branch=work",
            "file://${repository.path}",
            shallow.path,
        )

        assertEquals(
            "Could not find the files changed since -Pkomutant.diffBase=origin/base: " +
                "HEAD and origin/base have no merge base.\n$HISTORY_HINT",
            assertFailsWith<GradleException> { diff("origin/base", shallow.resolve("module")) }.message,
        )
    }

    @Test
    fun reportsTheErrorOfGit() {
        createRepository("Logic.kt")
        val outside = directory.resolve("outside").apply { mkdirs() }

        for ((base, projectDir, error) in
            listOf(
                Triple("missing", module, "missing"),
                Triple("--all", module, "--all"),
                Triple("base", outside, "not a git repository"),
            )) {
            val message = assertFailsWith<GradleException>(base) { diff(base, projectDir) }.message.orEmpty()
            assertContains(
                message,
                Regex("""^Could not find the files changed since -Pkomutant\.diffBase=$base: fatal: .*$error"""),
            )
            assertContains(message, HISTORY_HINT)
        }
    }

    private fun diff(base: String = "base", projectDir: File = module): SourceDiff =
        sourceDiff(ProjectBuilder.builder().withProjectDir(projectDir).build(), base)

    private fun createRepository(vararg files: String): String {
        git("init", "-q")
        git("symbolic-ref", "HEAD", "refs/heads/base")
        files.forEach { write(it, "original") }
        commit()
        git("switch", "-q", "-c", "work")
        return git("rev-parse", "HEAD").trim()
    }

    private fun write(path: String, text: String) =
        module.resolve(path).run {
            parentFile.mkdirs()
            writeText("// $path: $text\n")
        }

    private fun commit() {
        git("add", ".")
        git("commit", "-q", "-m", "Change")
    }

    private fun git(vararg arguments: String): String {
        val settings =
            listOf("user.name=Test", "user.email=test@example.com", "commit.gpgsign=false", "core.hooksPath=/dev/null")
        val process =
            ProcessBuilder(listOf("git") + settings.flatMap { listOf("-c", it) } + arguments)
                .directory(repository)
                .redirectErrorStream(true)
                .apply { environment().keys.removeAll(setOf("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE")) }
                .start()
        val output = process.inputStream.reader().readText()
        check(process.waitFor() == 0) { "git ${arguments.toList()} failed: $output" }
        return output
    }

    private companion object {
        const val HISTORY_HINT =
            "If the history is missing, run `git fetch --unshallow`, or set `fetch-depth: 0` for actions/checkout."
    }
}
