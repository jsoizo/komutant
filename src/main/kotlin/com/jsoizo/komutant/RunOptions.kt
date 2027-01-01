package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

private const val TARGETS_PROPERTY = "komutant.targets"
private const val BASELINE_TIMEOUT_PROPERTY = "komutant.baselineTimeoutSeconds"
private const val TIMEOUT_PROPERTY = "komutant.timeoutSeconds"
private const val FAIL_FAST_PROPERTY = "komutant.failFast"
private const val FAIL_ON_SURVIVORS_PROPERTY = "komutant.failOnSurvivors"
private const val SELECT_RELEVANT_TESTS_PROPERTY = "komutant.selectRelevantTests"
internal const val DIFF_BASE_PROPERTY = "komutant.diffBase"
private const val POSITIVE_SECONDS = "Use a positive number of seconds."

internal data class RunOptions(
    val targets: List<MutationTarget>,
    val skippedPlatforms: Set<MutationPlatform>,
    val baselineTimeoutSeconds: Int,
    val fixedMutantTimeoutSeconds: Int?,
    val failFast: Boolean,
    val failOnSurvivors: Boolean,
    val selectRelevantTests: Boolean,
    val diffBase: String?,
)

internal fun runOptions(project: Project, extension: MutationExtension): RunOptions {
    val kotlinVersion = supportedKotlinVersion(project.getKotlinPluginVersion())
    val testTasks = extension.testTasks.get()
    project.validateTestTaskTargets(testTasks)
    val available = mutationTargets(project, kotlinVersion)
    val options = runOptions(
        available, missingAndroidTests(project), extension.platforms::get,
        project.gradle.startParameter.projectProperties.keys, extension.baselineTimeoutSeconds.get(), extension.failFast.get(),
        extension.failOnSurvivors.get(), extension.selectRelevantTests.get(),
    ) { project.providers.gradleProperty(it).orNull }
    if (testTasks.isEmpty()) return options
    val defaultTaskOwners = available.filterNot { it is MutationTarget.Android && it.createHostTest }
        .associate { it.testTask to it.name }
    return options.copy(targets = options.targets.map { target ->
        testTasks[target.name]?.let { target.selectTestTask(project, it, defaultTaskOwners[it]) } ?: target
    })
}

/** [property] also returns values from `gradle.properties`, while [commandLineNames] are only the names after `-P`. */
internal fun runOptions(
    available: List<MutationTarget>,
    missingAndroidHint: String?,
    configuredPlatforms: () -> Set<MutationPlatform>,
    commandLineNames: Set<String>,
    baselineTimeoutByDefault: Int,
    failFastByDefault: Boolean,
    failOnSurvivorsByDefault: Boolean,
    selectRelevantTestsByDefault: Boolean,
    property: (String) -> String?,
): RunOptions {
    fun invalid(name: String, expected: String): Nothing =
        throw GradleException("Invalid value for -P$name: ${property(name)}. $expected")

    fun withAndroidHint(message: String, androidRequested: Boolean): String =
        listOfNotNull(message, missingAndroidHint.takeIf { androidRequested }).joinToString(" ")

    fun seconds(name: String): Int? = property(name)?.let { value ->
        value.toIntOrNull()?.takeIf { it > 0 } ?: invalid(name, POSITIVE_SECONDS)
    }

    fun boolean(name: String, default: Boolean): Boolean = property(name)?.let {
        it.toBooleanStrictOrNull() ?: invalid(name, "Use true or false.")
    } ?: default

    val known = setOf(
        TARGETS_PROPERTY, BASELINE_TIMEOUT_PROPERTY, TIMEOUT_PROPERTY, FAIL_FAST_PROPERTY, FAIL_ON_SURVIVORS_PROPERTY, DIFF_BASE_PROPERTY,
        SELECT_RELEVANT_TESTS_PROPERTY,
    )
    val unknown = commandLineNames.filter { it.startsWith("komutant.") } - known
    if (unknown.isNotEmpty()) throw GradleException("Unknown options: $unknown. Available options: $known")

    val selection = property(TARGETS_PROPERTY)?.split(',')?.map(String::trim)
    val platforms = if (selection == null) configuredPlatforms() else emptySet()
    if (available.isEmpty() && platforms.isEmpty()) {
        throw GradleException(withAndroidHint("No supported mutation target can run on this host.", androidRequested = true))
    }
    val targets = when {
        selection != null -> {
            val names = available.map { it.name }
            if (!names.containsAll(selection)) {
                invalid(TARGETS_PROPERTY, withAndroidHint("Available targets: $names.", androidRequested = ANDROID_TARGET in selection))
            }
            available.filter { it.name in selection }
        }
        platforms.isEmpty() -> available
        else -> available.filter { it.platform in platforms }.ifEmpty {
            val availableTargets = available.map { "${it.name} (${it.platform})" }
            throw GradleException(
                withAndroidHint(
                    "No runnable mutation targets match komutant.platforms ${platforms.sorted()}. Available targets: $availableTargets.",
                    androidRequested = MutationPlatform.ANDROID in platforms,
                ),
            )
        }
    }

    return RunOptions(
        targets = targets,
        skippedPlatforms = platforms - targets.map { it.platform }.toSet(),
        baselineTimeoutSeconds = seconds(BASELINE_TIMEOUT_PROPERTY)
            ?: baselineTimeoutByDefault.takeIf { it > 0 }
            ?: throw GradleException(
                "Invalid value for baselineTimeoutSeconds in the komutant block: $baselineTimeoutByDefault. $POSITIVE_SECONDS",
            ),
        fixedMutantTimeoutSeconds = seconds(TIMEOUT_PROPERTY),
        failFast = boolean(FAIL_FAST_PROPERTY, failFastByDefault),
        failOnSurvivors = boolean(FAIL_ON_SURVIVORS_PROPERTY, failOnSurvivorsByDefault),
        selectRelevantTests = boolean(SELECT_RELEVANT_TESTS_PROPERTY, selectRelevantTestsByDefault),
        diffBase = property(DIFF_BASE_PROPERTY),
    )
}
