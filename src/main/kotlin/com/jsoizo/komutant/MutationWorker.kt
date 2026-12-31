package com.jsoizo.komutant

import com.jsoizo.komutant.contract.CompilerOption
import kotlinx.serialization.json.Json
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.testing.AbstractTestTask
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.targets.js.ir.DefaultIncrementalSyncTask
import org.jetbrains.kotlin.gradle.targets.js.npm.LockStoreTask
import org.jetbrains.kotlin.gradle.tasks.BaseKotlinCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.io.path.writeText

internal fun configureWorker(project: Project) {
    val buildRoot = project.layout.buildDirectory.get().asFile
    val work = buildRoot.resolve(OUTPUT_DIRECTORY).resolve("work")
    project.layout.buildDirectory.set(work)
    redirectDependentModules(project, work)
    // An Android plugin applied after this one creates its test task in a later afterEvaluate action
    project.afterEvaluate { configureMutationTasks(project, buildRoot, work) }
}

private fun configureMutationTasks(project: Project, buildRoot: File, work: File) {
    val targetName = project.property(TARGET_PROPERTY)
    val filters = Json.decodeFromString<MutationFilters>(project.providers.gradleProperty(FILTERS_PROPERTY).get())
    val (defaultTarget, kotlinTarget) = kotlinTargets(project).entries.single { it.key.name == targetName }
    val mutationTarget = defaultTarget.withTestTask(project.providers.gradleProperty(TEST_TASK_PROPERTY).get())
    if (mutationTarget is MutationTarget.Web && mutationTarget.runner.host == WebHost.NODE) {
        project.isolateNodeOutputs(work)
    }
    val files = MutationFiles(work, mutationTarget.name)
    val invocation = InvocationFiles(File(project.providers.gradleProperty(INVOCATION_DIR_PROPERTY).get()))
    daemonPidFile(invocation.hits).writeText(ProcessHandle.current().pid().toString())

    project.configureMutationCompilation(mutationTarget, kotlinTarget, buildRoot, work, files, compilerPlugin(project), filters)
    val testTask = project.tasks.named(mutationTarget.testTask, AbstractTestTask::class.java)
    testTask.configure { task ->
        task.configureMutationTest(invocation, filters.excludedTests, mutationTarget)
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
    work: File,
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
    when (mutationTarget.platform.backend) {
        Backend.JVM, Backend.JS -> tasks.named(compilation.compileKotlinTaskName, BaseKotlinCompile::class.java).configure { task ->
            task.pluginClasspath.setFrom(compiler, task.pluginClasspath.from.toList())
        }
        Backend.NATIVE -> tasks.named(compilation.compileKotlinTaskName, KotlinNativeCompile::class.java).configure { task ->
            task.compilerPluginClasspath = project.files(compiler, task.compilerPluginClasspath)
        }
    }
    if (project.providers.gradleProperty(SELECT_RELEVANT_TESTS_PROPERTY).orNull.toBoolean()) {
        // The main compilation can depend on another one, which is compiled without the runtime.
        for (testCompilation in kotlinTarget.compilations.filter { compilation in it.associatedCompilations }) {
            testCompilation.compileTaskProvider.configure { task ->
                task.dependsOn(prepare)
                task.inputs.file(compiler)
                task.compilerOptions.freeCompilerArgs.addAll(CompilerOption.TEST_SCOPE.arguments(true.toString()))
            }
            when (mutationTarget.platform.backend) {
                Backend.JVM, Backend.JS -> tasks.named(testCompilation.compileKotlinTaskName, BaseKotlinCompile::class.java).configure { task ->
                    task.pluginClasspath.setFrom(compiler, task.pluginClasspath.from.toList())
                }
                Backend.NATIVE -> tasks.named(testCompilation.compileKotlinTaskName, KotlinNativeCompile::class.java).configure { task ->
                    task.compilerPluginClasspath = project.files(task.compilerPluginClasspath, compiler)
                }
            }
        }
    }
    checkMutatedCodeStaysIn(work, compilation.compileTaskProvider)
}

private fun Project.isolateNodeOutputs(work: File) {
    if (this != rootProject) rootProject.layout.buildDirectory.set(work.resolve("root"))
    rootProject.tasks.withType(LockStoreTask::class.java).configureEach { task ->
        val originalLock = task.outputDirectory.file(task.fileName).get().asFile
        val lockDirectory = work.resolve("node-locks/${task.name}")
        task.outputDirectory.set(lockDirectory)
        task.inputs.files(originalLock)
        task.doFirst {
            val workerLock = lockDirectory.resolve(task.fileName.get())
            if (originalLock.isFile) {
                originalLock.copyTo(workerLock, overwrite = true)
            } else {
                Files.deleteIfExists(workerLock.toPath())
            }
        }
    }
}

/** Modules that depend on [project] compile against mutated code, so their output must not reach their normal build directory. */
private fun redirectDependentModules(project: Project, work: File) {
    project.gradle.projectsEvaluated {
        val dependencies = project.rootProject.allprojects.associateWith { module ->
            module.configurations.flatMap { it.dependencies.withType(ProjectDependency::class.java) }.map { it.path }.toSet()
        }
        val dependents = generateSequence(setOf(project)) { found ->
            dependencies.filterValues { paths -> found.any { it.path in paths } }.keys.let { (found + it).takeIf { all -> all != found } }
        }.last() - project
        for (module in dependents) {
            module.layout.buildDirectory.set(work.resolve("modules/${module.path.removePrefix(":").replace(':', '/')}"))
        }
    }
}

private fun Project.checkMutatedCodeStaysIn(work: File, compileTask: TaskProvider<out Task>) {
    gradle.taskGraph.whenReady { graph ->
        val mutated = graph.allTasks.fold(setOf(compileTask.get())) { found, task ->
            if (graph.getDependencies(task).any(found::contains)) found + task else found
        }
        val outside = mutated.filter { task -> task.codeOutput()?.startsWith(work) == false }
        if (outside.isNotEmpty()) {
            throw GradleException(
                outside.joinToString(" ") { "${it.path} would write mutated code to ${it.codeOutput()}." } +
                    " Set the output inside layout.buildDirectory with a provider, so that mutation testing can redirect it.",
            )
        }
    }
}

private fun Task.codeOutput(): File? = when (this) {
    is BaseKotlinCompile -> destinationDirectory.get().asFile
    is KotlinNativeCompile -> outputFile.get()
    is DefaultIncrementalSyncTask -> destinationDirectory.get()
    is AbstractArchiveTask -> archiveFile.get().asFile
    else -> null
}

private fun ZipFile.extractRuntime(name: String, destination: File) {
    val entry = checkNotNull(getEntry("com/jsoizo/komutant/runtime/$name")) {
        "Missing mutation runtime source $name in ${this.name}"
    }
    destination.parentFile.mkdirs()
    getInputStream(entry).use { input -> destination.outputStream().use { input.copyTo(it) } }
}
