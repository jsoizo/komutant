package com.jsoizo.mutation

import kotlinx.serialization.Serializable

@Serializable
internal data class MutationFilters(
    val includedFiles: List<String> = emptyList(),
    val excludedFiles: List<String> = emptyList(),
    val includedOperators: List<String> = emptyList(),
    val excludedOperators: List<String> = emptyList(),
    val excludedCalls: List<String> = emptyList(),
    val excludedTests: List<String> = emptyList(),
)

internal fun MutationExtension.resolveFilters(): MutationFilters = MutationFilters(
    includedFiles = includedFiles.get().sorted(),
    excludedFiles = excludedFiles.get().sorted(),
    includedOperators = includedOperators.get().sorted().map { it.id },
    excludedOperators = excludedOperators.get().sorted().map { it.id },
    excludedCalls = excludedCalls.get().sorted(),
    excludedTests = excludedTests.get().sorted(),
)
