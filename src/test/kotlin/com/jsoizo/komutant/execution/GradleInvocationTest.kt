package com.jsoizo.komutant.execution

import com.jsoizo.komutant.configuration.MutationFilters
import com.jsoizo.komutant.configuration.MutationTarget
import com.jsoizo.komutant.configuration.NativePlatform
import com.jsoizo.komutant.configuration.WebRunner
import com.jsoizo.komutant.process.TestProcessCleanup
import com.jsoizo.komutant.protocol.WorkerSettings
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import org.gradle.api.logging.LogLevel
import org.gradle.testfixtures.ProjectBuilder

class GradleInvocationTest {
    @Test
    fun forwardsChildBuildOptionsAndKeepsMutationPropertiesUnderPluginControl() {
        val gradleHome = File("Gradle home")
        val root = ProjectBuilder.builder().build()
        val shared = ProjectBuilder.builder().withParent(root).withName("shared").build()
        shared.tasks.register("integrationTest")
        val output = shared.projectDir.resolve("build/komutant")
        root.gradle.startParameter.apply {
            projectProperties =
                linkedMapOf(
                    "sample.kotlinVersion" to "2.3.21",
                    "komutant.invocationDir" to "stale",
                    "komutant.timeoutSeconds" to "60",
                    "komutant.unknownOption" to "keep out of the child build",
                    "kotlin.incremental" to "true",
                    "komutant" to "spaces = kept",
                )
            systemPropertiesArgs =
                linkedMapOf(
                    "komutant.example" to "also kept",
                    "kotlin.incremental" to "true",
                )
            isOffline = true
            logLevel = LogLevel.INFO
            setGradleUserHomeDir(File("user home").absoluteFile)
            addInitScript(File("company.gradle.kts").absoluteFile)
            includeBuild(File("included").absoluteFile)
            setExcludedTaskNames(
                listOf(
                    ":shared:lint",
                    "desktopTest",
                    "integrationTest",
                    "integT",
                    ":shared:integrationTest",
                    "shared:integrationTest",
                ),
            )
        }

        val filters = MutationFilters(includedFiles = listOf("**/100%, \"quoted\"\\Logic.kt"))
        val invocation =
            GradleInvocation(gradleHome, shared, output, filters, selectRelevantTests = true, daemonEnabled = true)

        val target = MutationTarget.Jvm("desktop", "integrationTest")

        val command = assertIs<GradleCommand.Tooling>(invocation.commandFor(target))

        assertEquals(gradleHome, command.gradleHome)
        assertEquals(File("user home").absoluteFile, command.userHome)
        assertEquals(root.rootDir, command.rootDir)
        assertEquals(WorkerSettings(":shared", target, filters, selectRelevantTests = true), command.settings)
        assertEquals(
            listOf(
                "--project-cache-dir",
                output.resolve("cache").absolutePath,
                "--no-build-cache",
                "--no-configuration-cache",
                "-Pkotlin.incremental=false",
                "--no-configure-on-demand",
                "-Psample.kotlinVersion=2.3.21",
                "-Pkomutant=spaces = kept",
                "-Dkomutant.example=also kept",
                "-Dkotlin.incremental=true",
                "-Dorg.gradle.logging.level=info",
                "--offline",
                "--init-script",
                File("company.gradle.kts").absolutePath,
                "--include-build",
                File("included").absolutePath,
                "--exclude-task",
                ":shared:lint",
                "--exclude-task",
                "desktopTest",
            ),
            command.arguments,
        )
    }

    @Test
    fun resolvesRelativeExclusionsFromTheInvokingSubproject() {
        val root = ProjectBuilder.builder().build()
        val app = ProjectBuilder.builder().withParent(root).withName("app").build()
        val shared = ProjectBuilder.builder().withParent(app).withName("shared").build()
        val sibling = ProjectBuilder.builder().withParent(root).withName("sibling").build()
        shared.tasks.register("jvmTest")
        shared.tasks.register("shapeCheck")
        sibling.tasks.register("jvmTask")
        root.gradle.startParameter.apply {
            setCurrentDir(app.projectDir)
            setExcludedTaskNames(
                listOf(
                    "jT",
                    "shaC",
                    "shared:jvmTest",
                    "sha:jvmTest",
                    ":app:shared:jT",
                    "other:jvmTest",
                    ":shared:jvmTest",
                    "shared:lint",
                ),
            )
        }

        val invocation =
            GradleInvocation(
                File("Gradle home"),
                shared,
                shared.projectDir.resolve("build"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = false,
                windows = false,
            )
        val command = assertIs<GradleCommand.Cli>(invocation.commandFor(MutationTarget.Jvm("jvm", "jvmTest")))

        assertEquals(
            listOf("shaC", ":app:other:jvmTest", ":shared:jvmTest", ":app:shared:lint"),
            command.command.zipWithNext().filter { it.first == "--exclude-task" }.map { it.second },
        )
    }

    @Test
    fun selectsEachTargetIndependentlyForAnOnlineRootBuild() {
        val gradleHome = File("Gradle home")
        val root = ProjectBuilder.builder().build()
        val rootDir = root.rootDir
        val invocation =
            GradleInvocation(
                gradleHome,
                root,
                rootDir.resolve("build/komutant"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = true,
                windows = false,
            )

        val nativeTarget = MutationTarget.Native("host", NativePlatform.MACOS_ARM64, "hostTest")
        val jvmTarget = MutationTarget.Jvm("desktop", "desktopTest")
        val nativeCommand = assertIs<GradleCommand.Cli>(invocation.commandFor(nativeTarget))
        val jvmCommand = assertIs<GradleCommand.Tooling>(invocation.commandFor(jvmTarget))
        val native = nativeCommand.command

        assertEquals(gradleHome.resolve("bin/gradle").absolutePath, native.first())
        assertContains(native.zipWithNext(), "-p" to rootDir.absolutePath)
        assertContains(
            native.zipWithNext(),
            "--gradle-user-home" to root.gradle.startParameter.gradleUserHomeDir.absolutePath,
        )
        assertFalse("--offline" in native || "--offline" in jvmCommand.arguments)
        for ((target, command) in mapOf(jvmTarget to jvmCommand, nativeTarget to nativeCommand)) {
            assertEquals(WorkerSettings(":", target, MutationFilters(), selectRelevantTests = false), command.settings)
        }
    }

    @Test
    fun avoidsTheGradleScriptOnWindowsEvenWhenTheDaemonIsDisabled() {
        val root = ProjectBuilder.builder().build()
        val invocation =
            GradleInvocation(
                File("Gradle home"),
                root,
                root.rootDir.resolve("build"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = false,
                windows = true,
            )

        assertIs<GradleCommand.Tooling>(invocation.commandFor(MutationTarget.Jvm("desktop", "desktopTest")))
    }

    @Test
    fun selectsTheWindowsJobCleanupOnlyForNativeWindowsTargets() {
        val root = ProjectBuilder.builder().build()
        val invocation =
            GradleInvocation(
                File("Gradle home"),
                root,
                root.rootDir.resolve("build"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = true,
                windows = true,
            )
        val targets =
            listOf(
                MutationTarget.Jvm("desktop", "desktopTest"),
                MutationTarget.Native("windows", NativePlatform.MINGW_X64, "windowsTest"),
            )

        assertEquals(
            listOf(TestProcessCleanup.HITS_PATH, TestProcessCleanup.WINDOWS_JOB),
            targets.map { assertIs<GradleCommand.Tooling>(invocation.commandFor(it)).testProcessCleanup },
        )
    }

    @Test
    fun disablesBothWebKlibIncrementalCompilationModes() {
        val project = ProjectBuilder.builder().build()
        val properties = listOf("kotlin.incremental.js", "kotlin.incremental.js.klib")
        project.gradle.startParameter.projectProperties = properties.associateWith { "true" }
        val invocation =
            GradleInvocation(
                File("Gradle home"),
                project,
                project.rootDir.resolve("build"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = true,
                windows = false,
            )
        val command =
            assertIs<GradleCommand.Cli>(
                invocation.commandFor(MutationTarget.Web("web", WebRunner.MOCHA)),
            )

        for (property in properties) {
            assertEquals("-P$property=false", command.command.last { it.startsWith("-P$property=") })
        }
    }

    @Test
    fun usesTheCommandLineForJvmTargetsWhenTheDaemonIsDisabled() {
        val root = ProjectBuilder.builder().build()
        val invocation =
            GradleInvocation(
                File("Gradle home"),
                root,
                root.rootDir.resolve("build"),
                MutationFilters(),
                selectRelevantTests = false,
                daemonEnabled = false,
                windows = false,
            )

        assertIs<GradleCommand.Cli>(invocation.commandFor(MutationTarget.Jvm("desktop", "desktopTest")))
    }
}
