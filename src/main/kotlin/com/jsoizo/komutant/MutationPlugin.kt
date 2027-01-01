package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import java.io.File
import java.nio.file.Files
import java.util.Properties

private val compilerPublication by lazy {
    Properties().apply {
        checkNotNull(MutationPlugin::class.java.getResourceAsStream("compiler.properties")).use(::load)
    }
}

internal fun supportedKotlinVersion(version: String): KotlinMinorVersion =
    KotlinMinorVersion.ofStableRelease(version)?.takeIf { "$it" in compilerPublication.getProperty("kotlinLines").split(',') }
        ?: throw GradleException("Unsupported Kotlin version $version. Use a stable release from a supported Kotlin minor version.")

internal fun compilerCoordinates(version: String): String {
    val kotlin = supportedKotlinVersion(version)
    val group = compilerPublication.getProperty("group")
    val release = compilerPublication.getProperty("version")
    return "$group:komutant-compiler-$kotlin:$release"
}

internal fun compilerPlugin(project: Project): FileCollection {
    val dependency = project.dependencies.create(compilerCoordinates(project.getKotlinPluginVersion()))
    return project.configurations.detachedConfiguration(dependency).apply { isTransitive = false }
}

private fun resolveCompilerPluginBeforeWorkerBuild(project: Project) {
    compilerPlugin(project).files
}

internal const val BUILD_TASK = "buildMutationTests"

internal abstract class MutationRunSlot : BuildService<BuildServiceParameters.None>

public class MutationPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("komutant", MutationExtension::class.java)
        listOf(
            extension.platforms, extension.testTasks, extension.includedFiles, extension.excludedFiles, extension.excludedTests,
            extension.includedOperators, extension.excludedOperators, extension.excludedCalls,
        ).forEach { it.finalizeValueOnRead() }
        extension.enableAndroidHostTests.convention(false)
        extension.failFast.convention(false)
        extension.selectRelevantTests.convention(false)
        extension.failOnSurvivors.convention(true)
        extension.baselineTimeoutSeconds.convention(900)
        val worker = workerInvocation(project)
        if (worker != null && worker.mutates(project)) {
            val target = worker.configuration.settings.target
            if (target is MutationTarget.Android && target.createHostTest) configureAndroidHostTests(project)
        }
        for (kotlinPlugin in listOf(KOTLIN_MULTIPLATFORM_PLUGIN, "org.jetbrains.kotlin.jvm")) {
            project.pluginManager.withPlugin(kotlinPlugin) { registerTasks(project, extension, worker) }
        }
    }

    private fun registerTasks(project: Project, extension: MutationExtension, worker: WorkerInvocation?) {
        if (worker != null && worker.mutates(project)) project.afterEvaluate { configureWorker(project, worker) }
        val slot = project.gradle.sharedServices.registerIfAbsent("kotlinMutationRun", MutationRunSlot::class.java) {
            it.maxParallelUsages.set(1)
        }
        fun register(name: String, description: String, action: () -> Unit) = project.tasks.register(name) { task ->
            task.group = "verification"
            task.description = description
            task.notCompatibleWithConfigurationCache("Starts separate Gradle test builds")
            task.usesService(slot)
            task.enabled = worker == null
            task.doLast { action() }
        }
        register("testMutant", "Run mutation testing on the selected targets.") {
            runMutations(project, extension)
        }
        register("planMutant", "Show how many mutants testMutant would run in each file, and the slowest tests.") {
            planMutations(project, extension)
        }
    }

    private fun runMutations(project: Project, extension: MutationExtension) {
        val output = mutationOutput(project)
        MutationReport.delete(output)
        val options = runOptions(project, extension)
        val results = runTargets(
            project, extension, options, output, MutationRunner::run,
            describe = { target, result ->
                when (result) {
                    is TargetOutcome.ManifestUnavailable -> result.describe(target, output)
                    is TargetResult.ManifestLoaded -> result.describeBaseline(target, output) + result.mutants.map { (_, mutation, outcome) ->
                        "$target ${mutation.file}:${mutation.line}:${mutation.column} ${outcome.status}"
                    }
                }
            },
            save = { targets, requestedTargets, filters, diff ->
                MutationReport.write(output, project.projectDir, targets, requestedTargets, filters, diff)
            },
        )
        project.logger.lifecycle("Mutation report: ${output.resolve("report.html").toURI()}")
        if (results.any { it.failed }) throw GradleException("Mutation testing failed. See $output/report.json")
        if (options.failOnSurvivors && results.any { result ->
                result is TargetResult.ManifestLoaded && result.mutants.any { it.outcome is MutantOutcome.Survived }
            }
        ) {
            throw GradleException("Mutation testing found surviving mutants. See $output/report.json")
        }
    }

    private fun planMutations(project: Project, extension: MutationExtension) {
        val output = mutationOutput(project)
        val logs = output.resolve(MutationPlan.LOG_DIRECTORY)
        if (Files.isSymbolicLink(logs.toPath())) {
            throw GradleException("Cannot write plan logs through a symbolic link: $logs")
        }
        MutationPlan.delete(output)
        val plans = runTargets(
            project, extension, runOptions(project, extension), logs, MutationRunner::plan,
            describe = { target, plan ->
                when (plan) {
                    is TargetOutcome.ManifestUnavailable -> plan.describe(target, logs)
                    is TargetPlan.BaselineFailed -> plan.describeBaseline(target, logs)
                    is TargetPlan.Executable -> plan.describe(target)
                }
            },
            save = { targets, requestedTargets, _, diff ->
                MutationPlan.write(output, targets, requestedTargets, diff)
            },
        )
        if (plans.any { it.failed }) throw GradleException("Could not plan the mutation run. See the logs in $logs")
    }

    private fun mutationOutput(project: Project): File = project.layout.buildDirectory.dir(OUTPUT_DIRECTORY).get().asFile

    private fun TargetOutcome.ManifestUnavailable.describe(target: String, logs: File): List<String> =
        listOf(headline(target)) + buildErrors + "Build log: ${logs.resolve(log)}"

    private fun TargetOutcome.ManifestLoaded.describeBaseline(target: String, logs: File): List<String> {
        val baseline = baseline
        if (baseline is BaselineResult.Passed) return listOf(headline(target))
        val log = logs.resolve(baseline.log)
        val errors = when (baseline) {
            is BaselineResult.Timeout -> emptyList()
            is BaselineResult.Error -> when (baseline.reason) {
                is Reason.GradleFailed, Reason.TestTaskFailed -> buildErrors(log)
                is Reason.BaselineTestsFailed, Reason.HitsMissingFromManifest, Reason.MutantListChangedDuringBaseline,
                Reason.NoExecutedTests, is Reason.RunUnreadable -> emptyList()
            }
        }
        return listOf(headline(target)) + errors + "Baseline log: $log"
    }

    private fun <T : TargetOutcome> runTargets(
        project: Project,
        extension: MutationExtension,
        options: RunOptions,
        logs: File,
        evaluate: (MutationRunner) -> T,
        describe: (target: String, T) -> List<String>,
        save: (targets: Map<String, T>, requestedTargets: List<String>, MutationFilters, SourceDiff?) -> Unit,
    ): Collection<T> {
        val version = project.getKotlinPluginVersion()
        project.logger.lifecycle("Kotlin $version: using ${compilerCoordinates(version)}")
        val filters = extension.resolveFilters()
        if (options.skippedPlatforms.isNotEmpty()) {
            val hint = missingAndroidTests(project).takeIf { MutationPlatform.ANDROID in options.skippedPlatforms }
            project.logger.warn(
                "Skipping mutation platforms with no runnable target: ${options.skippedPlatforms.sorted()}" + hint?.let { ". $it" }.orEmpty(),
            )
        }
        val requestedTargets = options.targets.map { it.name }
        val diff = options.diffBase?.let { sourceDiff(project, it) }
        if (diff != null && diff.files.isEmpty()) {
            save(emptyMap(), requestedTargets, filters, diff)
            project.logger.lifecycle(diff.summary(emptyList()))
            return emptyList()
        }
        resolveCompilerPluginBeforeWorkerBuild(project)
        val daemon = with(project.providers) { systemProperty("org.gradle.daemon").orElse(gradleProperty("org.gradle.daemon")) }.orNull
        val output = mutationOutput(project)
        val invocation = GradleInvocation(
            gradleHome = checkNotNull(project.gradle.gradleHomeDir),
            project = project,
            output = output,
            filters = filters,
            selectRelevantTests = options.selectRelevantTests,
            daemonEnabled = daemon == null || daemon.toBoolean(),
        )
        val outcomes = options.targets.fold(emptyMap<String, T>()) { finished, mutationTarget ->
            val target = mutationTarget.name
            val runner = MutationRunner(
                target, output.resolve("work"), logs, invocation.commandFor(mutationTarget),
                project.absoluteProjectPath(BUILD_TASK), project.absoluteProjectPath(mutationTarget.testTask),
                options.baselineTimeoutSeconds, options.fixedMutantTimeoutSeconds, options.failFast,
                diff?.files,
            )
            val outcome = evaluate(runner)
            describe(target, outcome).forEach { project.logger.lifecycle(it) }
            outcome.warnings(target).forEach(project.logger::warn)
            val targets = finished + (target to outcome)
            save(targets, requestedTargets, filters, diff)
            targets
        }
        outcomes.values.unmatchedIncludesWarning()?.let(project.logger::warn)
        diff?.let { project.logger.lifecycle(it.summary(outcomes.values)) }
        return outcomes.values
    }
}
