package com.jsoizo.komutant.configuration

import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.targets.js.testing.mocha.KotlinMocha

internal fun KotlinJsTest.requireWebTestFramework(target: MutationTarget.Web): KotlinJsTestFramework {
    val runner = target.runner
    val description = "$path (target '${target.name}')"
    val framework = testFramework ?: throw GradleException("Missing Kotlin test framework for $runner on $description.")
    val supported =
        when (runner) {
            WebRunner.MOCHA -> framework is KotlinMocha
            WebRunner.WASM_NODE ->
                framework.javaClass.name == "org.jetbrains.kotlin.gradle.targets.js.testing.KotlinWasmNode"
            WebRunner.WASMTIME ->
                framework.javaClass.name == "org.jetbrains.kotlin.gradle.targets.wasm.testing.KotlinWasmtime"
        }
    if (!supported)
        throw GradleException("Unsupported test framework for $runner on $description: ${framework.javaClass.name}.")
    return framework
}
