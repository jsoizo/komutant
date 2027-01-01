package com.jsoizo.komutant

import org.gradle.api.logging.LogLevel
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class GradleInvocationTest {
    @Test
    fun forwardsChildBuildOptionsAndKeepsMutationPropertiesUnderPluginControl() {
        val gradleHome = File("Gradle home")
        val root = ProjectBuilder.builder().build()
        val shared = ProjectBuilder.builder().withParent(root).withName("shared").build()
        shared.tasks.register("integrationTest")
        val output = shared.projectDir.resolve("build/komutant")
        root.gradle.startParameter.apply {
            projectProperties = linkedMapOf(
                "sample.kotlinVersion" to "2.3.21",
                "komutant.worker" to ":other",
                "komutant.target" to "macosArm64",
                "komutant.testTask" to "staleTest",
                "komutant.activeId" to "999",
                "komutant.invocationDir" to "stale",
                "komutant.timeoutSeconds" to "60",
                "komutant.unknownOption" to "keep out of the child build",
                "kotlin.incremental" to "true",
                "komutant" to "spaces = kept",
            )
            systemPropertiesArgs = linkedMapOf(
                "komutant.example" to "also kept",
                "kotlin.incremental" to "true",
            )
            isOffline = true
            logLevel = LogLevel.INFO
            setGradleUserHomeDir(File("user home").absoluteFile)
            addInitScript(File("company.gradle.kts").absoluteFile)
            includeBuild(File("included").absoluteFile)
            setExcludedTaskNames(
                listOf(":shared:lint", "desktopTest", "integrationTest", "integT", ":shared:integrationTest", "shared:integrationTest"),
            )
        }

        val filters = MutationFilters(includedFiles = listOf("**/100%, \"quoted\"\\Logic.kt"))
        val invocation = GradleInvocation(gradleHome, shared, output, filters, daemonEnabled = true)

        val command = assertIs<GradleCommand.Tooling>(
            invocation.commandFor(MutationTarget.Jvm("desktop", "integrationTest")),
        )

        assertEquals(gradleHome, command.gradleHome)
        assertEquals(File("user home").absoluteFile, command.userHome)
        assertEquals(root.rootDir, command.rootDir)
        assertEquals(
            listOf(
                "--project-cache-dir", output.resolve("cache").absolutePath,
                "--no-build-cache",
                "--no-configuration-cache",
                "-Pkotlin.incremental=false",
                "--no-configure-on-demand",
                "-Psample.kotlinVersion=2.3.21",
                "-Pkomutant=spaces = kept",
                "-Dkomutant.example=also kept",
                "-Dkotlin.incremental=true",
                "-Dorg.gradle.logging.level=info",
                "-Pkomutant.worker=:shared",
                """-Pkomutant.filters={"includedFiles":["**/100%, \"quoted\"\\Logic.kt"]}""",
                "--offline",
                "--init-script", File("company.gradle.kts").absolutePath,
                "--include-build", File("included").absolutePath,
                "-Pkomutant.target=desktop",
                "-Pkomutant.testTask=integrationTest",
                "--exclude-task", ":shared:lint",
                "--exclude-task", "desktopTest",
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
                listOf("jT", "shaC", "shared:jvmTest", "sha:jvmTest", ":app:shared:jT", "other:jvmTest", ":shared:jvmTest", "shared:lint"),
            )
        }

        val invocation = GradleInvocation(File("Gradle home"), shared, shared.projectDir.resolve("build"), MutationFilters(), daemonEnabled = false, windows = false)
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
        val invocation = GradleInvocation(gradleHome, root, rootDir.resolve("build/komutant"), MutationFilters(), daemonEnabled = true, windows = false)

        val native = assertIs<GradleCommand.Cli>(
            invocation.commandFor(MutationTarget.Native("host", NativePlatform.MACOS_ARM64, "hostTest")),
        ).command
        val jvm = assertIs<GradleCommand.Tooling>(
            invocation.commandFor(MutationTarget.Jvm("desktop", "desktopTest")),
        ).arguments

        assertEquals(gradleHome.resolve("bin/gradle").absolutePath, native.first())
        assertContains(native.zipWithNext(), "-p" to rootDir.absolutePath)
        assertContains(native.zipWithNext(), "--gradle-user-home" to root.gradle.startParameter.gradleUserHomeDir.absolutePath)
        for ((target, arguments) in mapOf("desktop" to jvm, "host" to native)) {
            assertFalse("--offline" in arguments)
            assertEquals(
                listOf("-Pkomutant.worker=:", "-Pkomutant.filters={}", "-Pkomutant.target=$target", "-Pkomutant.testTask=${target}Test"),
                arguments.filter { it.startsWith("-Pkomutant.") },
            )
        }
    }

    @Test
    fun avoidsTheGradleScriptOnWindowsEvenWhenTheDaemonIsDisabled() {
        val root = ProjectBuilder.builder().build()
        val invocation = GradleInvocation(
            File("Gradle home"), root, root.rootDir.resolve("build"), MutationFilters(), daemonEnabled = false, windows = true,
        )

        assertIs<GradleCommand.Tooling>(invocation.commandFor(MutationTarget.Jvm("desktop", "desktopTest")))
    }

    @Test
    fun selectsTheWindowsJobCleanupOnlyForNativeWindowsTargets() {
        val root = ProjectBuilder.builder().build()
        val invocation = GradleInvocation(
            File("Gradle home"), root, root.rootDir.resolve("build"), MutationFilters(), daemonEnabled = true, windows = true,
        )
        val targets = listOf(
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
        val invocation = GradleInvocation(
            File("Gradle home"), project, project.rootDir.resolve("build"), MutationFilters(), daemonEnabled = true, windows = false,
        )
        val command = assertIs<GradleCommand.Cli>(
            invocation.commandFor(MutationTarget.Web("web", WebRunner.MOCHA)),
        )

        for (property in properties) {
            assertEquals("-P$property=false", command.command.last { it.startsWith("-P$property=") })
        }
    }

    @Test
    fun usesTheCommandLineForJvmTargetsWhenTheDaemonIsDisabled() {
        val root = ProjectBuilder.builder().build()
        val invocation = GradleInvocation(File("Gradle home"), root, root.rootDir.resolve("build"), MutationFilters(), daemonEnabled = false, windows = false)

        assertIs<GradleCommand.Cli>(invocation.commandFor(MutationTarget.Jvm("desktop", "desktopTest")))
    }
}
