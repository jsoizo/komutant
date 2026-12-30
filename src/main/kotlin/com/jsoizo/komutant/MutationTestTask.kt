package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.junitplatform.JUnitPlatformOptions
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.internal.testing.KotlinTestRunnerListener
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.gradle.tasks.KotlinTest
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

internal class MutationEnvironment(val activeId: Int, val hits: Path) {
    val host = mapOf(ACTIVE_ID_ENV to activeId.toString(), HITS_ENV to hits.toString())
}

internal fun AbstractTestTask.configureMutationTest(
    files: InvocationFiles,
    excludedTests: List<String>,
    target: MutationTarget,
) {
    reports.junitXml.required.set(true)
    reports.junitXml.outputLocation.set(files.testResults.toFile())
    ignoreFailures = false
    excludedTests.forEach { filter.excludeTestsMatching(it) }
    val failureRecorder = TestRunFailureRecorder(files.testRunFailure)
    addTestListener(failureRecorder)
    val mutation = MutationEnvironment(project.providers.gradleProperty(ACTIVE_ID_PROPERTY).get().toInt(), files.hits)
    val environment = mutation.host
    inputs.properties(environment)
    val failFast = project.providers.gradleProperty(FAIL_FAST_PROPERTY).orNull.toBoolean()
    when (this) {
        is Test -> {
            configureJvmMutationTest(environment, failFast)
            if (target is MutationTarget.Jvm) configureTestSelection(files)
        }
        // simctl passes only variables with this prefix to the tests, without the prefix
        is KotlinNativeSimulatorTest ->
            configureNativeMutationTest(environment.mapKeys { (key, _) -> "SIMCTL_CHILD_$key" }, files.hits, failFast, failureRecorder)
        is KotlinNativeHostTest -> {
            val windowsJob = project.providers.gradleProperty(WINDOWS_JOB_PROPERTY).orNull
            if (windowsJob != null) {
                doFirst {
                    environment(WindowsTestJob.EXECUTABLE_ENV, executable.absolutePath)
                    args = WindowsTestJob.launcherArguments(windowsJob) + args
                    executable(File(WindowsTestJob.javaExecutable()))
                }
            }
            configureNativeMutationTest(environment, files.hits, failFast, failureRecorder, windowsJob)
        }
        is KotlinJsTest -> {
            check(target is MutationTarget.Web) { "Expected a web target for $path." }
            ignoreRunFailures = false
            this.environment.putAll(environment)
            configureWebMutationRunner(target.runner, mutation)
            configureExternalMutationTest(environment, failFast, failureRecorder, { this.environment }) {
                stopTestProcesses(files.hits)
            }
        }
        else -> throw GradleException("Unsupported test task: $path")
    }
    // The Kotlin Gradle plugin records wrong times for Native since Kotlin 2.4.
    if ((this is Test || this is KotlinJsTest) && project.providers.gradleProperty(RECORD_TIMES_PROPERTY).orNull.toBoolean()) {
        addTestListener(TestTimeRecorder(files.testTimes))
    }
}

private fun Test.configureTestSelection(files: InvocationFiles) {
    if (project.providers.gradleProperty(SELECTED_TEST_RUN_PROPERTY).orNull.toBoolean()) {
        filter.isFailOnNoMatchingTests = false
    }
    if (!project.providers.gradleProperty(RECORD_TEST_HITS_PROPERTY).orNull.toBoolean()
        || options !is JUnitPlatformOptions
        || javaLauncher.get().metadata.languageVersion.asInt() < 17
    ) return
    checkNotNull(MutationEnvironment::class.java.getResourceAsStream("/com/jsoizo/komutant/test-hit-listener.jar")).use {
        Files.copy(it, files.testHitListener.toPath())
    }
    Files.createDirectory(files.testHits)
    classpath = classpath.plus(project.files(files.testHitListener))
}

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
    settings: Map<String, String>,
    hits: Path,
    failFast: Boolean,
    failureRecorder: TestRunFailureRecorder,
    windowsJob: String? = null,
) {
    settings.forEach { (key, value) -> environment(key, value) }
    configureExternalMutationTest(settings, failFast, failureRecorder, { environment }) {
        if (windowsJob != null) WindowsTestJob.stop(windowsJob) else stopTestProcesses(hits)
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
