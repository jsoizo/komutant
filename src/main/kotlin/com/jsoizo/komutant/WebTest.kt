package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.targets.js.testing.mocha.KotlinMocha
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions

private fun KotlinJsTestFramework.requireNodeRunner(path: String) {
    if (this !is KotlinMocha && javaClass.name != "org.jetbrains.kotlin.gradle.targets.js.testing.KotlinWasmNode") {
        throw GradleException("Unsupported Node.js test framework on $path: ${javaClass.name}.")
    }
}

private const val FIRST_WASI_PREOPEN = 3

internal fun wasmtimeOptions(environment: Map<String, String>): List<String> {
    val hits = environment.getValue(HITS_ENV)
    if ("::" in hits) {
        throw GradleException("Wasmtime cannot mount '$hits'. Use a build path without the '::' separator.")
    }
    return listOf(
        "--dir", "$hits::/komutant-hits",
        "--env", "$ACTIVE_ID_ENV=${environment.getValue(ACTIVE_ID_ENV)}",
        "--env", "$HITS_ENV=$FIRST_WASI_PREOPEN",
    )
}

internal fun KotlinJsTest.configureWebMutationRunner(wasmtimeEnvironment: Map<String, String>?) {
    doFirst {
        val original = testFramework ?: throw GradleException("Missing Kotlin test framework on $path.")
        if (wasmtimeEnvironment == null) {
            original.requireNodeRunner(path)
        } else if (original.javaClass.name != "org.jetbrains.kotlin.gradle.targets.wasm.testing.KotlinWasmtime") {
            throw GradleException("Expected the Kotlin Wasmtime test framework on $path.")
        }
        testFramework = MutationTestFramework(original, wasmtimeEnvironment)
    }
}

private class MutationTestFramework(
    private val original: KotlinJsTestFramework,
    private val wasmtimeEnvironment: Map<String, String>?,
) : KotlinJsTestFramework by original {
    override fun createTestExecutionSpec(
        task: KotlinJsTest,
        launchOpts: ProcessLaunchOptions,
        nodeJsArgs: MutableList<String>,
        debug: Boolean,
    ): TCServiceMessagesTestExecutionSpec {
        val spec = original.createTestExecutionSpec(task, launchOpts, nodeJsArgs, debug)
        // Rebuilding a subclass would discard its custom execution and reporting hooks.
        if (spec !is TCServiceMessagesTestExecutionSpec || spec.javaClass != TCServiceMessagesTestExecutionSpec::class.java) {
            throw GradleException("Unsupported Kotlin test execution specification on ${task.path}: ${spec.javaClass.name}.")
        }
        val processArgs = wasmtimeEnvironment?.let { environment ->
            wasmtimeOptions(environment) + withWasiArgvPlaceholder(task, spec.processArgs)
        } ?: spec.processArgs

        return TCServiceMessagesTestExecutionSpec(
            processLaunchOptions = launchOpts,
            processArgs = processArgs,
            checkExitCode = true,
            clientSettings = spec.clientSettings,
            // Kotlin's dry run executes outside the runner failure listener.
            dryRunArgs = null,
        )
    }

    private fun withWasiArgvPlaceholder(task: KotlinJsTest, args: List<String>): List<String> {
        val modulePath = task.inputFileProperty.get().asFile.absolutePath
        val moduleIndex = args.indexOf(modulePath)
        if (moduleIndex < 0) throw GradleException("Missing Wasmtime test module in the arguments for ${task.path}.")
        // Kotlin/WASI skips two arguments, but Wasmtime supplies only the module path.
        return args.take(moduleIndex + 1) + "startUnitTests" + args.drop(moduleIndex + 1)
    }
}
