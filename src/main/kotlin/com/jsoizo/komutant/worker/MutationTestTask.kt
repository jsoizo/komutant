package com.jsoizo.komutant.worker

import com.jsoizo.komutant.configuration.MutationTarget
import com.jsoizo.komutant.process.MutationEnvironment
import com.jsoizo.komutant.process.startInWindowsJob
import com.jsoizo.komutant.process.stopTestProcesses
import com.jsoizo.komutant.process.stopWindowsJob
import com.jsoizo.komutant.protocol.BaselineRecording
import com.jsoizo.komutant.protocol.InvocationFiles
import com.jsoizo.komutant.protocol.RunMode
import com.jsoizo.komutant.protocol.WorkerSettings
import com.jsoizo.komutant.result.TestTimeRecorder
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import org.gradle.api.GradleException
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.internal.testing.KotlinTestRunnerListener
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.gradle.tasks.KotlinTest

private const val NO_MUTANT = 0

internal fun AbstractTestTask.configureMutationTest(
    files: InvocationFiles,
    settings: WorkerSettings,
    mode: RunMode.Tests,
    windowsJob: String?,
) {
    reports.junitXml.required.set(true)
    reports.junitXml.outputLocation.set(files.testResults.toFile())
    ignoreFailures = false
    settings.filters.excludedTests.forEach { filter.excludeTestsMatching(it) }
    val failureRecorder = TestRunFailureRecorder(files.testRunFailure)
    addTestListener(failureRecorder)
    val recording = (mode as? RunMode.Baseline)?.recording
    val recordTestHits = recording == BaselineRecording.TEST_HITS
    if (recordTestHits) Files.createDirectories(files.testHits)
    val mutation =
        MutationEnvironment(
            when (mode) {
                is RunMode.Baseline -> NO_MUTANT
                is RunMode.Mutant -> mode.id
            },
            files.hits,
            files.testHits.takeIf { recordTestHits },
        )
    val environment = mutation.host
    inputs.properties(environment)
    if (mode is RunMode.Mutant && mode.testClasses != null) {
        filter.isFailOnNoMatchingTests = false
    }
    when (val target = settings.target) {
        is MutationTarget.Jvm,
        is MutationTarget.Android -> requireType<Test>().configureJvmMutationTest(environment, mode.failFast)
        is MutationTarget.Native -> {
            val simulator = target.nativePlatform.simulator
            val nativeTask =
                if (simulator) requireType<KotlinNativeSimulatorTest>() else requireType<KotlinNativeHostTest>()
            nativeTask.configureNativeMutationTest(
                simulator,
                environment,
                files.hits,
                windowsJob,
                mode.failFast,
                failureRecorder,
            )
        }
        is MutationTarget.Web ->
            requireType<KotlinJsTest>().configureWebMutationTest(target, mutation, mode.failFast, failureRecorder)
    }
    if (settings.target.recordsTestTimes && recording == BaselineRecording.TEST_TIMES) {
        addTestListener(TestTimeRecorder(files.testTimes))
    }
}

private inline fun <reified T : AbstractTestTask> AbstractTestTask.requireType(): T =
    this as? T ?: throw GradleException("Unsupported test task: $path")

private fun Test.configureJvmMutationTest(settings: Map<String, String>, failFast: Boolean) {
    this.failFast = failFast
    environment(settings)
    // JVM arguments survive a doFirst action that calls setEnvironment.
    jvmArgumentProviders.add(
        CommandLineArgumentProvider { settings.map { (key, value) -> "-D$key=$value" } },
    )
    // Test JVMs wait up to 2 minutes for the lock of Kover's result file, for example if a stopped JVM left it behind.
    project.gradle.taskGraph.whenReady {
        jvmArgumentProviders.removeIf { it.javaClass.name.startsWith("kotlinx.kover.") }
    }
}

private fun KotlinNativeTest.configureNativeMutationTest(
    simulator: Boolean,
    settings: Map<String, String>,
    hits: Path,
    windowsJob: String?,
    failFast: Boolean,
    failureRecorder: TestRunFailureRecorder,
) {
    if (windowsJob != null) startInWindowsJob(windowsJob)
    // simctl passes only variables with this prefix to the tests, without the prefix
    val launcherSettings = if (simulator) settings.mapKeys { (key, _) -> "SIMCTL_CHILD_$key" } else settings
    launcherSettings.forEach { (key, value) -> environment(key, value) }
    configureExternalMutationTest(launcherSettings, failFast, failureRecorder, { environment }) {
        if (windowsJob != null) stopWindowsJob(windowsJob) else stopTestProcesses(hits)
    }
}

private fun KotlinJsTest.configureWebMutationTest(
    target: MutationTarget.Web,
    mutation: MutationEnvironment,
    failFast: Boolean,
    failureRecorder: TestRunFailureRecorder,
) {
    ignoreRunFailures = false
    environment.putAll(mutation.host)
    configureWebMutationRunner(target, mutation)
    configureExternalMutationTest(mutation.host, failFast, failureRecorder, { environment }) {
        stopTestProcesses(mutation.hits)
    }
}

private fun KotlinTest.configureExternalMutationTest(
    settings: Map<String, String>,
    failFast: Boolean,
    failureRecorder: TestRunFailureRecorder,
    testEnvironment: () -> Map<String, *>,
    stopTests: () -> Unit,
) {
    addRunListener(failureRecorder)
    if (failFast) addTestListener(ExternalFailFast(stopTests))
    doLast {
        val environment = testEnvironment()
        if (settings.any { (key, value) -> environment[key] != value }) {
            throw GradleException(
                "The environment of $path was replaced, so the tests ran without the mutation settings. " +
                    "Add variables with environment(name, value) instead of replacing the whole environment.",
            )
        }
    }
}

private class TestRunFailureRecorder(private val marker: File) : TestListener, KotlinTestRunnerListener {
    override fun beforeSuite(suite: TestDescriptor) {
        if (suite.parent == null) marker.delete()
    }

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) = Unit

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        if (suite.parent == null && result.resultType == TestResult.ResultType.FAILURE) record()
    }

    // On Kotlin/Native, the root suite succeeds if the process crashes outside a test, such as in @AfterClass
    override fun runningFailure(failure: Error) = record()

    private fun record() {
        marker.parentFile.mkdirs()
        marker.createNewFile()
    }
}

/** [KotlinTest] does not support Gradle's `failFast` ([KT-32108](https://youtrack.jetbrains.com/issue/KT-32108)). */
private class ExternalFailFast(private val stopTests: () -> Unit) : TestListener {
    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun afterSuite(suite: TestDescriptor, result: TestResult) = Unit

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {
        if (result.resultType == TestResult.ResultType.FAILURE) stopTests()
    }
}
