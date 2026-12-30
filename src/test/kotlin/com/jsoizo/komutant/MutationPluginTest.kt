package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MutationPluginTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun findsJvmTargetsByPlatformInsteadOfName() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            linuxArm64("arm")
            jvm("desktop")
            linuxX64("jvm")
            macosArm64("workstation")
        }
        val extension = project.extensions.getByType(MutationExtension::class.java)
        extension.platforms.add(MutationPlatform.JVM)

        assertEquals(listOf(MutationTarget.Jvm("desktop", "desktopTest")), runOptions(project, extension).targets)
    }

    @Test
    fun findsLinuxX64TargetOnlyOnLinuxX64() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).linuxX64("linux")
        val linuxX64 = System.getProperty("os.name") == "Linux" && System.getProperty("os.arch") in listOf("amd64", "x86_64")
        val expected = if (linuxX64) listOf(MutationTarget.Native("linux", MutationPlatform.LINUX_X64, "linuxTest")) else emptyList()

        assertEquals(expected, mutationTargets(project))
    }

    @OptIn(ExperimentalWasmDsl::class)
    @Test
    fun selectsOnlyNodeForWasmJsWithBrowserTests() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).wasmJs("web") {
            browser()
            nodejs()
        }
        val expected = if (runsOnWindows) emptyList() else listOf(
            MutationTarget.Web("web", MutationPlatform.WASM_JS, "webNodeTest"),
        )
        assertEquals(expected, mutationTargets(project))
    }

    @Test
    fun selectsOnlyNodeForJsWithBrowserTests() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).js("scripts") {
            browser()
            nodejs()
        }
        val expected = if (runsOnWindows) emptyList() else listOf(
            MutationTarget.Web("scripts", MutationPlatform.JS, "scriptsNodeTest"),
        )
        assertEquals(expected, mutationTargets(project))
    }

    @Test
    fun ignoresBrowserOnlyTargetsWithoutAddingRunners() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).js { browser() }
        val registeredTasks = project.tasks.names.toSet()

        assertEquals(emptyList(), mutationTargets(project))
        assertEquals(registeredTasks, project.tasks.names)
    }

    @OptIn(ExperimentalWasmDsl::class)
    @Suppress("DEPRECATION")
    @Test
    fun selectsWasmtimeTestsForCustomWasiTargets() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            wasmWasi("guest") { wasmtime() }
            wasmWasi("nodeGuest") { nodejs() }
        }
        val registeredTasks = project.tasks.names.toSet()
        val expected = if (runsOnWindows) emptyList() else listOf(
            MutationTarget.Web("guest", MutationPlatform.WASM_WASI, "guestWasmtimeTest"),
        )

        assertEquals(expected, mutationTargets(project))
        assertEquals(registeredTasks, project.tasks.names)
    }

    @Test
    fun rejectsHitDirectoriesThatWouldPreopenAnotherDirectoryInWasmtime() {
        val hits = "/tmp/build::other/hits"
        val error = assertFailsWith<GradleException> {
            wasmtimeOptions(mapOf(HITS_ENV to hits, ACTIVE_ID_ENV to "0"))
        }
        assertTrue(error.message.orEmpty().contains(hits))
    }

    @Test
    fun collectsSourceFilePatterns() {
        val extension = multiplatformProject().extensions.getByType(MutationExtension::class.java)

        extension.include("**/domain/**", "**/rules/**")
        extension.include("**/Price.kt")
        extension.exclude("**/generated/**")

        assertEquals(setOf("**/domain/**", "**/rules/**", "**/Price.kt"), extension.includedFiles.get())
        assertEquals(setOf("**/generated/**"), extension.excludedFiles.get())
    }

    @Test
    fun registersTheTasksInWorkerBuildsWithoutRunningThem() {
        for (task in listOf("testMutant", "planMutant")) {
            assertTrue(multiplatformProject().tasks.getByName(task).enabled, task)
            for (worker in listOf(":", ":other")) {
                assertFalse(multiplatformProject(worker).tasks.getByName(task).enabled, "$task $worker")
            }
        }
    }

    @Test
    fun usesTheStandardTestTaskOfAKotlinJvmModule() {
        val project = project("org.jetbrains.kotlin.jvm")

        assertTrue(project.tasks.getByName("testMutant").enabled)
        assertEquals(listOf(MutationTarget.Jvm("jvm", "test")), mutationTargets(project))
    }

    @Test
    fun readsTheBaselineTimeLimitFromTheBuildScript() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).jvm()
        val extension = project.extensions.getByType(MutationExtension::class.java)

        assertEquals(900, runOptions(project, extension).baselineTimeoutSeconds)
        extension.baselineTimeoutSeconds.set(1200)
        assertEquals(1200, runOptions(project, extension).baselineTimeoutSeconds)
        for (invalid in listOf(0, -1)) {
            extension.baselineTimeoutSeconds.set(invalid)
            assertEquals(
                "Invalid value for baselineTimeoutSeconds in the komutant block: $invalid. Use a positive number of seconds.",
                assertFailsWith<GradleException> { runOptions(project, extension) }.message,
            )
        }
    }

    private fun multiplatformProject(worker: String? = null): Project = project("org.jetbrains.kotlin.multiplatform", worker)

    private fun project(kotlinPlugin: String, worker: String? = null): Project =
        ProjectBuilder.builder().withProjectDir(directory).build().also { project ->
            worker?.let { project.extensions.extraProperties.set(WORKER_PROPERTY, it) }
            project.pluginManager.apply(kotlinPlugin)
            project.pluginManager.apply(MutationPlugin::class.java)
        }
}
