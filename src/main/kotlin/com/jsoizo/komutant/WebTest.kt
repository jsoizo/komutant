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

internal fun KotlinJsTest.checkRunnerExit() {
    doFirst {
        val original = testFramework ?: throw GradleException("Missing Kotlin test framework on $path.")
        original.requireNodeRunner(path)
        testFramework = ExitCheckingFramework(original)
    }
}

private class ExitCheckingFramework(
    private val original: KotlinJsTestFramework,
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
        return TCServiceMessagesTestExecutionSpec(
            processLaunchOptions = launchOpts,
            processArgs = spec.processArgs,
            checkExitCode = true,
            clientSettings = spec.clientSettings,
            // Kotlin's dry run loads the mutated module before runner failures can be recorded.
            dryRunArgs = null,
        )
    }
}
