package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.CompilerOption
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.assertEquals
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

internal val runtimeSources = File(System.getProperty("runtimeSources"))

internal fun testScopeArguments(): List<String> =
    listOf("-Xplugin=${System.getProperty("compilerPlugin")}") + CompilerOption.TEST_SCOPE.arguments("true")

internal fun compileModule(
    files: List<File>,
    classpath: List<String>,
    output: File,
    pluginArguments: List<String> = emptyList(),
) {
    val log = ByteArrayOutputStream()
    val exit =
        K2JVMCompiler()
            .exec(
                PrintStream(log),
                "-no-stdlib",
                "-no-reflect",
                "-classpath",
                classpath.joinToString(File.pathSeparator),
                "-Xverify-ir=error",
                "-d",
                output.path,
                *pluginArguments.toTypedArray(),
                *files.map { it.path }.toTypedArray(),
            )
    assertEquals(ExitCode.OK, exit, log.toString())
}

internal data class ProcessRun(val exit: Int, val output: String)

internal fun runProgram(
    classpath: List<File>,
    mainClass: String,
    arguments: List<String>,
    environment: Map<String, String>,
): ProcessRun {
    val process =
        ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path,
                "-classpath",
                classpath.joinToString(File.pathSeparator),
                mainClass,
                *arguments.toTypedArray(),
            )
            .apply { environment().putAll(environment) }
            .start()
    val output = process.inputStream.bufferedReader().readText()
    return ProcessRun(process.waitFor(), output)
}

/** The journal lines that a baseline run wrote for [id]. */
internal fun readJournal(directory: File, id: Int): List<String> =
    directory
        .listFiles()
        .orEmpty()
        .filter { it.name.endsWith(".log") }
        .flatMap { it.readLines() }
        .filter { it.startsWith("$id\t") }

/**
 * Compiles a main module with the runtime and a test module with `testScope`, runs its main function and returns the
 * journal.
 */
internal fun compileTestScope(
    directory: File,
    mainSource: String,
    testSource: String,
    additionalTestSources: Map<String, String> = emptyMap(),
): List<String> {
    val mainDir = directory.resolve("main").apply { mkdirs() }
    val testDir = directory.resolve("test").apply { mkdirs() }
    val mainClasses = directory.resolve("main-classes")
    val testClasses = directory.resolve("test-classes")
    val journal = Files.createTempDirectory(directory.toPath(), "test-hits-").toFile()

    val mainFile = mainDir.resolve("Main.kt").apply { writeText(mainSource) }
    val testFile = testDir.resolve("TopLevelTest.kt").apply { writeText(testSource) }
    val testFiles =
        listOf(testFile) +
            additionalTestSources.map { (name, source) ->
                testDir.resolve(name).apply { writeText(source) }
            }
    compileModule(
        listOf(mainFile, runtimeSources.resolve("common.kt"), runtimeSources.resolve("jvm.kt")),
        listOf(testedStdlib),
        mainClasses,
    )
    compileModule(testFiles, listOf(testedStdlib, mainClasses.path), testClasses, testScopeArguments())

    val run =
        runProgram(
            listOf(testClasses, mainClasses, File(testedStdlib)),
            "com.example.probe.TopLevelTestKt",
            emptyList(),
            mapOf(
                "KOMUTANT_ID" to "0",
                "KOMUTANT_HITS" to journal.resolve("markers").apply { mkdirs() }.path,
                "KOMUTANT_TEST_HITS" to journal.path,
            ),
        )
    assertEquals(0, run.exit, run.output)
    return journal.listFiles().orEmpty().filter { it.name.endsWith(".log") }.flatMap { it.readLines() }
}
