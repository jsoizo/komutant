package com.jsoizo.mutation

import com.jsoizo.mutation.contract.CompilerOption
import kotlinx.serialization.json.Json
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.testing.AbstractTestTask
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile
import java.io.File
import java.util.zip.ZipFile
import kotlin.io.path.writeText

internal fun configureWorker(project: Project) {
    val targetName = project.property(TARGET_PROPERTY)
    val filters = Json.decodeFromString<MutationFilters>(project.providers.gradleProperty(FILTERS_PROPERTY).get())
    val (mutationTarget, kotlinTarget) = kotlinTargets(project).entries.single { it.key.name == targetName }
    val buildRoot = project.layout.buildDirectory.get().asFile
    val work = buildRoot.resolve("mutation/work")
    val files = MutationFiles(work, mutationTarget.name)
    val invocation = InvocationFiles(File(project.providers.gradleProperty(INVOCATION_DIR_PROPERTY).get()))
    project.layout.buildDirectory.set(work)
    daemonPidFile(invocation.hits).writeText(ProcessHandle.current().pid().toString())

    project.configureMutationCompilation(mutationTarget, kotlinTarget, buildRoot, files, compilerPlugin(project), filters)
    val testTask = project.tasks.named(mutationTarget.testTask, AbstractTestTask::class.java)
    testTask.configure { task ->
        task.configureMutationTest(invocation, filters.excludedTests)
    }
    project.tasks.register(BUILD_TASK) { task ->
        // Mapping the provider instead would also depend on the test task itself
        task.dependsOn(testTask.get().taskDependencies)
    }
}

private fun Project.configureMutationCompilation(
    mutationTarget: MutationTarget,
    kotlinTarget: KotlinTarget,
    buildRoot: File,
    files: MutationFiles,
    compilerPlugin: FileCollection,
    filters: MutationFilters,
) {
    val target = mutationTarget.name
    val tools = files.tools
    val compiler = tools.resolve("compiler.jar")
    val runtime = tools.resolve("runtime")
    val prepare = tasks.register("prepareMutationTools") { task ->
        task.inputs.property("target", target)
        task.inputs.files(compilerPlugin).withPropertyName("compilerPlugin")
        task.outputs.dir(tools)
        task.doLast {
            val jar = compilerPlugin.singleFile
            jar.copyTo(compiler, overwrite = true)
            ZipFile(jar).use { archive ->
                archive.extractRuntime("common.kt", runtime.resolve("Select.kt"))
                archive.extractRuntime(mutationTarget.platform.runtimeSource, runtime.resolve("Env.kt"))
            }
        }
    }
    val compilation = kotlinTarget.compilations.getByName("main")
    compilation.defaultSourceSet.kotlin.srcDir(prepare.map { runtime })
    compilation.compileTaskProvider.configure { task ->
        task.dependsOn(prepare)
        task.inputs.file(compiler)
        task.outputs.file(files.manifest)
        val arguments = CompilerOption.MANIFEST.arguments(files.manifest.absolutePath) +
            CompilerOption.SOURCE_ROOT.arguments(projectDir.absolutePath) +
            CompilerOption.BUILD_ROOT.arguments(buildRoot.absolutePath) +
            filters.includedOperators.flatMap(CompilerOption.OPERATOR::arguments) +
            filters.excludedOperators.flatMap(CompilerOption.EXCLUDED_OPERATOR::arguments) +
            filters.excludedCalls.flatMap(CompilerOption.EXCLUDED_CALL::arguments) +
            filters.includedFiles.flatMap(CompilerOption.INCLUDED_FILE::arguments) +
            filters.excludedFiles.flatMap(CompilerOption.EXCLUDED_FILE::arguments)
        task.compilerOptions.freeCompilerArgs.addAll(arguments)
    }
    // Compiler plugins run in the order of their classpath. Compose removes the positions of the code that it changes, and
    // serialization copies code into generated functions, so both must run after the mutants are embedded.
    when (mutationTarget.platform) {
        MutationPlatform.JVM -> tasks.named(compilation.compileKotlinTaskName, KotlinJvmCompile::class.java).configure { task ->
            task.pluginClasspath.setFrom(compiler, task.pluginClasspath.from.toList())
        }
        MutationPlatform.MACOS_ARM64 -> tasks.named(compilation.compileKotlinTaskName, KotlinNativeCompile::class.java).configure { task ->
            task.compilerPluginClasspath = project.files(compiler, task.compilerPluginClasspath)
        }
    }
}

private fun ZipFile.extractRuntime(name: String, destination: File) {
    val entry = checkNotNull(getEntry("com/jsoizo/mutation/runtime/$name")) {
        "Missing mutation runtime source $name in ${this.name}"
    }
    destination.parentFile.mkdirs()
    getInputStream(entry).use { input -> destination.outputStream().use { input.copyTo(it) } }
}
