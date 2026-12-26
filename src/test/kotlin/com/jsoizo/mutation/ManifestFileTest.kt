package com.jsoizo.mutation

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ManifestFileTest {
    @TempDir
    lateinit var directory: File

    private val first = """{"id":1,"mutation":{"file":"Logic.kt","line":1,"column":5,"endLine":1,"endColumn":10,""" +
        """"mutatorName":"EqualityOperator","original":"a < b","replacement":"a <= b"}}"""
    private val second = first.replace("\"id\":1", "\"id\":2")

    @Test
    fun readsAValidManifest() {
        assertEquals(listOf(1, 2), assertIs<ManifestFile.Valid>(read(first, second)).manifest.mutations.map { it.id })
    }

    @Test
    fun rejectsRecordsMissingAMutationField() {
        for (field in listOf("endLine", "endColumn", "mutatorName", "original", "replacement")) {
            val incomplete = first.replace(Regex(""",\s*"$field":(\d+|"[^"]*")"""), "")

            assertTrue(field in rejectionCause(incomplete), field)
        }
    }

    @Test
    fun rejectsInvalidRecords() {
        val causes = mapOf(
            second.replace("\"id\":2", "\"id\":1") to "duplicate mutant id: 1",
            second.replace("\"id\":2", "\"id\":0") to "non-positive mutant id: 0",
            second.replace("\"endColumn\":10", "\"endColumn\":-1") to "mutant 2 has a non-positive source position",
            second.replace("Logic.kt", "") to "mutant 2 has an empty field",
            second.replace("a < b", "") to "mutant 2 has an empty field",
        )
        for ((record, cause) in causes) assertEquals(cause, rejectionCause(first, record))
    }

    private fun rejectionCause(vararg records: String): String {
        val invalid = assertIs<ManifestFile.Invalid>(read(*records))
        assertEquals("The mutation manifest file is invalid.", invalid.summary)
        return invalid.cause
    }

    private fun read(vararg records: String): ManifestFile = readManifest(
        directory.resolve("jvm.json").apply { writeText("""{"skippedSources":[],"mutations":[${records.joinToString(",")}]}""") },
    )
}
