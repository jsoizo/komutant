package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.targets.js.testing.mocha.KotlinMocha
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions

private const val FIRST_WASI_PREOPEN = 3
private const val TEST_HITS_WASI_PREOPEN = 4

internal fun MutationEnvironment.wasmtimeOptions(): List<String> {
    if ("::" in hits.toString()) {
        throw GradleException("Wasmtime cannot mount '$hits'. Use a build path without the '::' separator.")
    }
    if (testHits != null && "::" in testHits.toString()) {
        throw GradleException("Wasmtime cannot mount '$testHits'. Use a build path without the '::' separator.")
    }
    return listOf(
        "--dir", "$hits::/komutant-hits",
        "--env", "$ACTIVE_ID_ENV=$activeId",
        "--env", "$HITS_ENV=$FIRST_WASI_PREOPEN",
    ) + testHits?.let {
        listOf("--dir", "$it::/komutant-test-hits", "--env", "$TEST_HITS_ENV=$TEST_HITS_WASI_PREOPEN")
    }.orEmpty()
}

internal fun KotlinJsTest.configureWebMutationRunner(target: MutationTarget.Web, mutation: MutationEnvironment) {
    doFirst {
        testFramework = MutationTestFramework(requireWebTestFramework(target), target.runner.host, mutation)
    }
}

internal fun KotlinJsTest.requireWebTestFramework(target: MutationTarget.Web): KotlinJsTestFramework {
    val runner = target.runner
    val description = "$path (target '${target.name}')"
    val framework = testFramework ?: throw GradleException("Missing Kotlin test framework for $runner on $description.")
    val supported = when (runner) {
        WebRunner.MOCHA -> framework is KotlinMocha
        WebRunner.WASM_NODE -> framework.javaClass.name == "org.jetbrains.kotlin.gradle.targets.js.testing.KotlinWasmNode"
        WebRunner.WASMTIME -> framework.javaClass.name == "org.jetbrains.kotlin.gradle.targets.wasm.testing.KotlinWasmtime"
    }
    if (!supported) throw GradleException("Unsupported test framework for $runner on $description: ${framework.javaClass.name}.")
    return framework
}

private class MutationTestFramework(
    private val original: KotlinJsTestFramework,
    private val host: WebHost,
    private val mutation: MutationEnvironment,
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
        val processArgs = when (host) {
            WebHost.NODE -> spec.processArgs
            WebHost.WASMTIME -> mutation.wasmtimeOptions() + withWasiArgvPlaceholder(task, spec.processArgs)
        }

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
