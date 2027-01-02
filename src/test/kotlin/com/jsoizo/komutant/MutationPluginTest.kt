package com.jsoizo.komutant

import com.jsoizo.komutant.configuration.MutationFilters
import com.jsoizo.komutant.configuration.MutationTarget
import com.jsoizo.komutant.configuration.NativePlatform
import com.jsoizo.komutant.configuration.mutationTargets
import com.jsoizo.komutant.configuration.runOptions
import com.jsoizo.komutant.process.HostOs
import com.jsoizo.komutant.process.MutationEnvironment
import com.jsoizo.komutant.protocol.INVOCATION_DIR_PROPERTY
import com.jsoizo.komutant.protocol.InvocationFiles
import com.jsoizo.komutant.protocol.RunMode
import com.jsoizo.komutant.protocol.WorkerConfiguration
import com.jsoizo.komutant.protocol.WorkerSettings
import com.jsoizo.komutant.protocol.write
import com.jsoizo.komutant.worker.configureMutationTest
import com.jsoizo.komutant.worker.wasmtimeOptions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test as GradleTest
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class MutationPluginTest {
    @TempDir lateinit var directory: File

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
    fun findsOnlyTheNativeTargetsThatTheHostRuns() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            macosArm64("mac")
            iosArm64()
            iosSimulatorArm64("phone")
            tvosSimulatorArm64("tv")
            watchosSimulatorArm64("watch")
            linuxArm64()
            linuxX64("linux")
            mingwX64("windows")
        }
        val os = System.getProperty("os.name")
        val x64 = System.getProperty("os.arch") in listOf("amd64", "x86_64")
        val expected =
            when {
                os.startsWith("Mac") && System.getProperty("os.arch") == "aarch64" ->
                    listOf(
                        MutationTarget.Native("mac", NativePlatform.MACOS_ARM64, "macTest"),
                        MutationTarget.Native("phone", NativePlatform.IOS_SIMULATOR_ARM64, "phoneTest"),
                        MutationTarget.Native("tv", NativePlatform.TVOS_SIMULATOR_ARM64, "tvTest"),
                        MutationTarget.Native("watch", NativePlatform.WATCHOS_SIMULATOR_ARM64, "watchTest"),
                    )
                os == "Linux" && x64 -> listOf(MutationTarget.Native("linux", NativePlatform.LINUX_X64, "linuxTest"))
                os.startsWith("Windows") && x64 ->
                    listOf(MutationTarget.Native("windows", NativePlatform.MINGW_X64, "windowsTest"))
                else -> emptyList()
            }

        assertEquals(expected, mutationTargets(project))
    }

    @Test
    fun hasANativePlatformForExactlyTheNativeBackendPlatforms() {
        assertEquals(
            MutationPlatform.entries.filter { it.backend == Backend.NATIVE },
            NativePlatform.entries.map { it.platform },
        )
    }

    @OptIn(ExperimentalWasmDsl::class)
    @Test
    fun selectsOnlyNodeForJsAndWasmJsWithBrowserTests() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            js("scripts") {
                browser()
                nodejs()
            }
            wasmJs("web") {
                browser()
                nodejs()
            }
        }
        val expected =
            if (HostOs.current == HostOs.WINDOWS) emptyList()
            else
                listOf(
                    MutationPlatform.WASM_JS to "webNodeTest",
                    MutationPlatform.JS to "scriptsNodeTest",
                )
        assertEquals(expected, mutationTargets(project).map { it.platform to it.testTask })
    }

    @OptIn(ExperimentalWasmDsl::class)
    @Test
    fun omitsWebTargetsWithoutThrowingWhenKotlinVersionIsUnsupported() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            jvm()
            js { nodejs() }
            wasmJs { nodejs() }
        }

        assertEquals(
            listOf(MutationTarget.Jvm("jvm", "jvmTest")),
            mutationTargets(project, kotlinVersion = null),
        )
    }

    @Test
    fun rejectsNativeTestTasksOfAnotherKindOfPlatform() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            iosSimulatorArm64("phone")
            macosArm64("mac")
        }
        val simulatorTarget = MutationTarget.Native("phone", NativePlatform.IOS_SIMULATOR_ARM64, "phoneTest")
        val hostTarget = MutationTarget.Native("mac", NativePlatform.MACOS_ARM64, "macTest")
        fun configure(task: String, target: MutationTarget) =
            (project.tasks.getByName(task) as AbstractTestTask).configureMutationTest(
                InvocationFiles(directory),
                WorkerSettings(project.path, target, MutationFilters(), selectRelevantTests = false),
                RunMode.Baseline(timeoutSeconds = 1),
                windowsJob = null,
            )

        configure("phoneTest", simulatorTarget)
        configure("macTest", hostTarget)
        assertFailsWith<GradleException> { configure("phoneTest", hostTarget) }
        assertFailsWith<GradleException> { configure("macTest", simulatorTarget) }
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
        val expected =
            if (HostOs.current == HostOs.WINDOWS) emptyList()
            else
                listOf(
                    MutationPlatform.WASM_WASI to "guestWasmtimeTest",
                )

        assertEquals(expected, mutationTargets(project).map { it.platform to it.testTask })
        assertEquals(registeredTasks, project.tasks.names)
    }

    @Test
    fun wasmtimePreopensHitAndTestHitDirectoriesOnFd3AndFd4() {
        val hits = directory.toPath().resolve("hits")
        val testHits = directory.toPath().resolve("test-hits")

        assertEquals(
            listOf(
                "--dir",
                "$hits::/komutant-hits",
                "--env",
                "KOMUTANT_ID=7",
                "--env",
                "KOMUTANT_HITS=3",
                "--dir",
                "$testHits::/komutant-test-hits",
                "--env",
                "KOMUTANT_TEST_HITS=4",
            ),
            MutationEnvironment(7, hits, testHits).wasmtimeOptions(),
        )
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun rejectsHitDirectoriesThatWouldPreopenAnotherDirectoryInWasmtime() {
        val hits = directory.toPath().resolve("build::other/hits")
        val testHits = directory.toPath().resolve("test-hits")
        val error =
            assertFailsWith<GradleException> {
                MutationEnvironment(0, hits, testHits).wasmtimeOptions()
            }
        assertTrue(error.message.orEmpty().contains(hits.toString()))
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun rejectsTestHitDirectoriesContainingWasmtimeSeparator() {
        val hits = directory.toPath().resolve("hits")
        val testHits = directory.toPath().resolve("build::other/test-hits")
        val error =
            assertFailsWith<GradleException> {
                MutationEnvironment(0, hits, testHits).wasmtimeOptions()
            }
        assertTrue(error.message.orEmpty().contains(testHits.toString()))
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
    fun startsNoWorkerBecauseOfAValueInGradleProperties() {
        val project = ProjectBuilder.builder().withProjectDir(directory).build()
        project.extensions.extraProperties.set(INVOCATION_DIR_PROPERTY, "missing")
        project.pluginManager.apply("org.jetbrains.kotlin.jvm")
        project.pluginManager.apply(MutationPlugin::class.java)

        assertTrue(project.tasks.getByName("testMutant").enabled)
    }

    @Test
    fun usesTheStandardTestTaskOfAKotlinJvmModule() {
        val project = project("org.jetbrains.kotlin.jvm")

        assertTrue(project.tasks.getByName("testMutant").enabled)
        assertEquals(listOf(MutationTarget.Jvm("jvm", "test")), mutationTargets(project))
    }

    @Test
    fun resolvesTestTasksOnlyForSelectedTargets() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            jvm("desktop")
            macosArm64("mac")
            linuxX64("linux")
            mingwX64("windows")
        }
        project.tasks.register("integrationTest", GradleTest::class.java)
        val extension = project.extensions.getByType(MutationExtension::class.java)
        extension.platforms.add(MutationPlatform.JVM)
        extension.testTasks.putAll(
            mapOf("desktop" to "integrationTest", "mac" to "missing", "linux" to "missing", "windows" to "missing"),
        )

        assertEquals(listOf(MutationTarget.Jvm("desktop", "integrationTest")), runOptions(project, extension).targets)
    }

    @Test
    fun rejectsATestTaskFromAnotherJvmTarget() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).apply {
            jvm("desktop")
            jvm("server")
        }
        val extension = project.extensions.getByType(MutationExtension::class.java)
        extension.testTasks.put("desktop", "serverTest")

        val failure = assertFailsWith<GradleException> { runOptions(project, extension) }
        assertContains(
            failure.message.orEmpty(),
            "target 'desktop' in project ':': Task 'serverTest' belongs to target 'server'.",
        )
    }

    @Test
    fun rejectsAMissingTestTaskOrOneOfTheWrongType() {
        val cases =
            mapOf(
                "missing" to "Task 'missing' was not found.",
                ":test" to "Task ':test' was not found.",
                "" to "Task '' was not found.",
                "lint" to "Task 'lint' has the wrong type.",
            )
        for ((task, problem) in cases) {
            val project = project("org.jetbrains.kotlin.jvm")
            project.tasks.register("lint")
            val extension = project.extensions.getByType(MutationExtension::class.java)
            extension.testTasks.put("jvm", task)

            assertEquals(
                "Invalid komutant.testTasks entry for target 'jvm' in project ':': $problem " +
                    "Expected a Test task registered by exact name in project ':'.",
                assertFailsWith<GradleException> { runOptions(project, extension) }.message,
            )
        }
    }

    @Test
    fun rejectsATestTaskForTheMetadataTarget() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).jvm()
        val extension = project.extensions.getByType(MutationExtension::class.java)
        extension.testTasks.put("metadata", "jvmTest")

        val failure = assertFailsWith<GradleException> { runOptions(project, extension) }
        assertContains(failure.message.orEmpty(), "Declared targets: [jvm].")
    }

    @Test
    fun rejectsATestTaskForAnUndeclaredTarget() {
        val project = project("org.jetbrains.kotlin.jvm")
        val extension = project.extensions.getByType(MutationExtension::class.java)
        extension.testTasks.put("desktop", "test")

        val failure = assertFailsWith<GradleException> { runOptions(project, extension) }
        assertContains(
            failure.message.orEmpty(),
            "target 'desktop' in project ':': Task 'test' refers to an undeclared target.",
        )
        assertContains(failure.message.orEmpty(), "Declared targets: [jvm].")
    }

    @Test
    fun readsTheBaselineTimeLimitFromTheBuildScript() {
        val project = multiplatformProject()
        project.extensions.getByType(KotlinMultiplatformExtension::class.java).jvm()
        val extension = project.extensions.getByType(MutationExtension::class.java)

        assertEquals(900, runOptions(project, extension).policy.baselineTimeoutSeconds)
        extension.baselineTimeoutSeconds.set(1200)
        assertEquals(1200, runOptions(project, extension).policy.baselineTimeoutSeconds)
        for (invalid in listOf(0, -1)) {
            extension.baselineTimeoutSeconds.set(invalid)
            assertEquals(
                "Invalid value for baselineTimeoutSeconds in the komutant block: $invalid. Use a positive number of seconds.",
                assertFailsWith<GradleException> { runOptions(project, extension) }.message,
            )
        }
    }

    private fun multiplatformProject(worker: String? = null): Project =
        project("org.jetbrains.kotlin.multiplatform", worker)

    private fun project(kotlinPlugin: String, worker: String? = null): Project =
        ProjectBuilder.builder().withProjectDir(directory).build().also { project ->
            worker?.let { projectPath ->
                val settings =
                    WorkerSettings(
                        projectPath,
                        MutationTarget.Jvm("jvm", "test"),
                        MutationFilters(),
                        selectRelevantTests = false,
                    )
                InvocationFiles(directory).write(WorkerConfiguration(settings, RunMode.Preparation))
                // Gradle does both for a -P option
                project.gradle.startParameter.projectProperties = mapOf(INVOCATION_DIR_PROPERTY to directory.path)
                project.extensions.extraProperties.set(INVOCATION_DIR_PROPERTY, directory.path)
            }
            project.pluginManager.apply(kotlinPlugin)
            project.pluginManager.apply(MutationPlugin::class.java)
        }
}
