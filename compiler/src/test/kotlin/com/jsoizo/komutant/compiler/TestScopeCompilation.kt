package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.CompilerOption
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.assertEquals
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/** Compiles a main module with the runtime and a test module with `testScope`, runs its main function and returns the journal. */
internal fun compileTestScope(directory: File, mainSource: String, testSource: String): List<String> {
    val runtime = File(System.getProperty("runtimeSources"))
    val mainDir = directory.resolve("main")
    val testDir = directory.resolve("test")
    val mainClasses = directory.resolve("main-classes")
    val testClasses = directory.resolve("test-classes")
    val journal = Files.createTempDirectory(directory.toPath(), "test-hits-").toFile()

    mainDir.mkdirs()
    testDir.mkdirs()
    val mainFile = mainDir.resolve("Main.kt").apply { writeText(mainSource) }
    val testFile = testDir.resolve("TopLevelTest.kt").apply { writeText(testSource) }

    fun compile(files: List<File>, classpath: String, output: File, extra: Array<String>) {
        val log = ByteArrayOutputStream()
        val exit = K2JVMCompiler().exec(
            PrintStream(log),
            "-no-stdlib", "-no-reflect", "-classpath", classpath,
            "-Xverify-ir=error", "-d", output.path,
            *extra,
            *files.map { it.path }.toTypedArray(),
        )
        assertEquals(ExitCode.OK, exit, log.toString())
    }

    compile(
        listOf(mainFile, runtime.resolve("common.kt"), runtime.resolve("jvm.kt")),
        testedStdlib,
        mainClasses,
        emptyArray(),
    )
    compile(
        listOf(testFile),
        listOf(testedStdlib, mainClasses).joinToString(File.pathSeparator),
        testClasses,
        (listOf("-Xplugin=${System.getProperty("compilerPlugin")}") + CompilerOption.TEST_SCOPE.arguments("true")).toTypedArray(),
    )

    val process = ProcessBuilder(
        File(System.getProperty("java.home"), "bin/java").path,
        "-classpath", listOf(testClasses.path, mainClasses.path, testedStdlib).joinToString(File.pathSeparator),
        "com.example.probe.TopLevelTestKt",
    ).apply {
        environment()["KOMUTANT_ID"] = "0"
        environment()["KOMUTANT_HITS"] = journal.resolve("markers").apply { mkdirs() }.path
        environment()["KOMUTANT_TEST_HITS"] = journal.path
    }.start()
    val output = process.inputStream.bufferedReader().readLines()
    assertEquals(0, process.waitFor(), output.joinToString("\n"))

    return journal.listFiles().orEmpty().filter { it.name.endsWith(".log") }.flatMap { it.readLines() }
}
