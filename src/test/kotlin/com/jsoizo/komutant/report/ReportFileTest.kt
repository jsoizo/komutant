package com.jsoizo.komutant.report

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.api.GradleException
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class ReportFileTest {
    @TempDir lateinit var directory: File

    private val files = listOf("report.json", "report.html", "summary.md", "plan.json")

    private fun writeAll(output: File, requestedTarget: String = "jvm") {
        MutationReport.write(output, directory, emptyMap(), listOf(requestedTarget))
        MutationPlan.write(output, emptyMap(), listOf(requestedTarget), diff = null)
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun replacesAFileWithoutChangingWhatAReaderOfThePreviousOneSees() {
        writeAll(directory, requestedTarget = "first")
        val previous = files.associateWith { directory.resolve(it).readText() }
        val readers = files.associateWith { directory.resolve(it).reader() }

        writeAll(directory, requestedTarget = "second")

        assertEquals(previous, readers.mapValues { (_, reader) -> reader.use { it.readText() } })
        for (name in files) assertTrue("second" in directory.resolve(name).readText(), name)
    }

    @Test
    fun leavesOnlyTheReportsAfterAnInterruptedRun() {
        for (name in files) directory.resolve("$name.tmp").writeText("{")

        writeAll(directory)

        assertEquals(files.toSet(), directory.list().orEmpty().toSet())
    }

    @Test
    fun doesNotWriteThroughALinkWithTheNameOfTheTemporaryFile() {
        val outside = directory.resolve("outside").apply { writeText("keep") }
        val output = directory.resolve("output").apply { mkdirs() }
        for (name in files) Files.createSymbolicLink(output.resolve("$name.tmp").toPath(), outside.toPath())

        writeAll(output)

        assertEquals("keep", outside.readText())
        assertEquals(files.toSet(), output.list().orEmpty().toSet())
    }

    @Test
    fun removesTheTemporaryFileIfTheReportCannotBeReplaced() {
        val file = directory.resolve("report.json")
        file.resolve("child").mkdirs()

        assertFailsWith<IOException> { writeReportFile(file, "{}") }

        assertEquals(listOf(file.name), directory.list().orEmpty().toList())
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun givesAReportTheDefaultPermissions() {
        val ordinary = directory.resolve("ordinary").apply { writeText("") }

        writeAll(directory)

        for (name in files) {
            assertEquals(
                Files.getPosixFilePermissions(ordinary.toPath()),
                Files.getPosixFilePermissions(directory.resolve(name).toPath()),
                name,
            )
        }
    }

    @Test
    fun rejectsASymbolicLinkInPlaceOfAReport() {
        for (name in files) {
            val output = directory.resolve("output-$name").apply { mkdirs() }
            val outside = directory.resolve("outside-$name").apply { writeText("keep") }
            val link = output.resolve(name)
            Files.createSymbolicLink(link.toPath(), outside.toPath())

            val failure = assertFailsWith<GradleException> { writeAll(output) }

            assertEquals("Cannot write $name through a symbolic link: $link", failure.message)
            assertEquals("keep", outside.readText())

            MutationReport.delete(output)
            MutationPlan.delete(output)
            writeAll(output)

            assertFalse(Files.isSymbolicLink(link.toPath()), name)
            assertEquals("keep", outside.readText())
        }
    }

    @Test
    fun writesIntoALinkedBuildDirectory() {
        val elsewhere = directory.resolve("elsewhere").apply { mkdirs() }
        val build = directory.resolve("build")
        Files.createSymbolicLink(build.toPath(), elsewhere.toPath())

        writeAll(build.resolve("komutant"))

        assertEquals(files.toSet(), elsewhere.resolve("komutant").list().orEmpty().toSet())
    }

    @Test
    fun rejectsASymbolicLinkAsTheReportDirectory() {
        val outside = directory.resolve("outside").apply { mkdirs() }
        for (name in files) outside.resolve(name).writeText("keep")
        val output = directory.resolve("komutant")
        Files.createSymbolicLink(output.toPath(), outside.toPath())

        assertFailsWith<GradleException> { MutationReport.delete(output) }
        assertFailsWith<GradleException> { MutationPlan.delete(output) }
        assertFailsWith<GradleException> { MutationReport.write(output, directory, emptyMap(), listOf("jvm")) }
        assertFailsWith<GradleException> { MutationPlan.write(output, emptyMap(), listOf("jvm"), diff = null) }

        for (name in files) assertEquals("keep", outside.resolve(name).readText(), name)
    }

    @Test
    fun doesNotOverwriteReportJsonWhenAnotherReportIsASymbolicLink() {
        for (name in listOf("report.html", "summary.md")) {
            val output = directory.resolve("output-$name")
            MutationReport.write(output, directory, emptyMap(), listOf("first"))
            val previousJson = output.resolve("report.json").readText()
            val outside = directory.resolve("outside-$name").apply { writeText("keep") }
            val link = output.resolve(name)
            Files.delete(link.toPath())
            Files.createSymbolicLink(link.toPath(), outside.toPath())

            val failure =
                assertFailsWith<GradleException> {
                    MutationReport.write(output, directory, emptyMap(), listOf("second"))
                }

            assertEquals("Cannot write $name through a symbolic link: $link", failure.message)
            assertEquals(previousJson, output.resolve("report.json").readText())
            assertEquals("keep", outside.readText())
        }
    }

    @Test
    fun writesARelativeReportFileWithoutParentDirectory() {
        val file = File("komutant-relative-report-${System.nanoTime()}.json")
        try {
            writeReportFile(file, "{}\n")
            assertEquals("{}\n", file.readText())
        } finally {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(File("${file.name}.tmp").toPath())
        }
    }
}
