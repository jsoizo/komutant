package com.jsoizo.komutant

import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/** The `komutant` block of a build script. */
public interface MutationExtension {
    /**
     * Platforms for `testMutant` and `planMutant`. If empty, both tasks use every supported target runnable on the
     * host. The Gradle property `komutant.targets` overrides this selection with exact target names.
     */
    public val platforms: SetProperty<MutationPlatform>

    /**
     * Names of the test tasks to run, by Kotlin target name. A Kotlin/JVM module has the target `jvm`. A target without
     * an entry runs its default task, such as `test` in a Kotlin/JVM module and `<target>Test` for a multiplatform JVM
     * target. `testMutant` and `planMutant` fail if this module does not declare a target listed here, or if the task
     * of a selected target is missing, has the wrong type, or belongs to another target.
     */
    public val testTasks: MapProperty<String, String>

    /** Enable Android host tests in Android mutation workers only. Off by default. */
    public val enableAndroidHostTests: Property<Boolean>

    /**
     * Source files that get mutations. If empty, every file does. Uses the patterns of Gradle's `include`, such as
     * `src/commonMain/kotlin/domain/`, for paths relative to the module directory.
     */
    public val includedFiles: SetProperty<String>

    /** Source files that get no mutations, even if [includedFiles] matches them. Uses the same patterns. */
    public val excludedFiles: SetProperty<String>

    /**
     * Tests that `testMutant` and `planMutant` do not run, for example because they are slow. Other test tasks still
     * run them. Uses the patterns of Gradle's test filter, such as `com.example.SlowTest` or
     * `*.SlowTest.readsLargeFile`. Kotlin/Native does not match a class name without its package or `*.`.
     */
    public val excludedTests: SetProperty<String>

    /** Mutation operators to run. If empty, all mutation operators can run. [excludedOperators] still applies. */
    public val includedOperators: SetProperty<MutationOperator>

    /** Mutation operators to skip, even if they are in [includedOperators]. */
    public val excludedOperators: SetProperty<MutationOperator>

    /**
     * Functions whose calls [MutationOperator.CALL_REMOVAL] does not skip, for example because they only write logs.
     * Uses qualified names such as `com.example.Logger.debug`, where `*` matches any text. A name also matches the
     * functions that override it. Other mutation operators still change the arguments of these calls.
     */
    public val excludedCalls: SetProperty<String>

    /**
     * Stops the run for a mutant at the first failed test. The report then lists only the tests that failed until the
     * stop. The baseline always runs every test. Off by default. `-Pkomutant.failFast` overrides this value.
     */
    public val failFast: Property<Boolean>

    /**
     * Runs only test classes or specs that reached each mutant. Opt in for suites with independent classes or specs.
     * Off by default. `-Pkomutant.selectRelevantTests` overrides this value.
     */
    public val selectRelevantTests: Property<Boolean>

    /**
     * Fails `testMutant` after writing its reports if any mutant survives. Off by default. `-Pkomutant.failOnSurvivors`
     * overrides this value.
     */
    public val failOnSurvivors: Property<Boolean>

    /**
     * Time limit in seconds for each run without a mutation: the baseline at the start and the one at the end. The
     * default is 900. `-Pkomutant.baselineTimeoutSeconds` overrides this value.
     */
    public val baselineTimeoutSeconds: Property<Int>

    /** Adds [patterns] to [includedFiles]. */
    public fun include(vararg patterns: String): Unit = includedFiles.addAll(*patterns)

    /** Adds [patterns] to [excludedFiles]. */
    public fun exclude(vararg patterns: String): Unit = excludedFiles.addAll(*patterns)
}
