package com.jsoizo.komutant.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class SourceFileMutationTest {
    @TempDir lateinit var directory: File

    private fun source(path: String, text: String): File =
        directory.resolve(path).also { it.parentFile.mkdirs() }.also { it.writeText(text) }

    private fun compileShop(
        includedFiles: List<String> = emptyList(),
        excludedFiles: List<String> = emptyList(),
    ): CompiledProgram =
        compile(
            directory,
            jvm =
                """
                fun main() {
                    println("price " + isCheap(10))
                    println("tax " + isTaxed(10))
                    println("log " + isLogged(10))
                }
                """
                    .trimIndent(),
            extraSources =
                listOf(
                    source("src/domain/Price.kt", "fun isCheap(price: Int) = price < 10"),
                    source("src/domain/generated/Tax.kt", "fun isTaxed(price: Int) = price > 10"),
                    source("src/log/Log.kt", "fun isLogged(price: Int) = price >= 10"),
                ),
            operators = listOf("boundary"),
            includedFiles = includedFiles,
            excludedFiles = excludedFiles,
        )

    private val original = listOf("price false", "tax false", "log true")
    private val price = ("price < 10" to "price <= 10") to listOf("price true")
    private val tax = ("price > 10" to "price >= 10") to listOf("tax true")
    private val log = ("price >= 10" to "price > 10") to listOf("log false")

    @Test
    fun mutatesOnlyIncludedFiles() {
        compileShop(includedFiles = listOf("**/domain/**")).assertMutantOutputs(original, price, tax)
    }

    @Test
    fun mutatesAllButExcludedFiles() {
        compileShop(excludedFiles = listOf("**/generated/**", "src/log/")).assertMutantOutputs(original, price)
    }

    @Test
    fun excludesFilesThatAnIncludeMatches() {
        val program =
            compileShop(
                includedFiles = listOf("**/domain/**", "**/log/*", "**/generated/*", "**/domian/**"),
                excludedFiles = listOf("**/generated/**", "**/missing/**"),
            )

        program.assertMutantOutputs(original, price, log)
        assertEquals(listOf("**/domian/**"), program.unmatchedIncludes)
    }

    @Test
    fun matchesPathsLikeGradle() {
        val patterns =
            listOf(
                "**" to true,
                "**/Price.kt" to true,
                "**/src/**" to true,
                "src/**/domain/*.kt" to true,
                "src/domain/" to true,
                "src/domain" to false,
                "domain/**" to false,
                "/src//domain/*" to true,
                "src\\domain\\" to true,
                "src/*/Pr*.kt" to true,
                "src/*.kt" to false,
                "src/dom**" to false,
                "src/domain/Pric??kt" to true,
                "src/domain/Price?.kt" to false,
                "src?domain/*" to false,
                "src/domain/Pr.ce.kt" to false,
                "src/Domain/**" to false,
                "src/domain/{Price,Tax}.kt" to false,
                "src/%2C/*" to false,
            )

        val program =
            compile(
                directory,
                jvm = "",
                extraSources = listOf(source("src/domain/Price.kt", "val price = 10")),
                includedFiles = patterns.map { (pattern, _) -> pattern },
            )

        assertEquals(
            patterns.filterNot { (_, matches) -> matches }.map { (pattern, _) -> pattern },
            program.unmatchedIncludes,
        )
    }
}
