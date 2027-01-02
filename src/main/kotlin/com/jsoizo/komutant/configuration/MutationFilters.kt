package com.jsoizo.komutant.configuration

import com.jsoizo.komutant.MutationExtension
import com.jsoizo.komutant.MutationOperator
import kotlinx.serialization.Serializable

@Serializable
internal data class MutationFilters(
    val includedFiles: List<String> = emptyList(),
    val excludedFiles: List<String> = emptyList(),
    val includedOperators: List<MutationOperator> = emptyList(),
    val excludedOperators: List<MutationOperator> = emptyList(),
    val excludedCalls: List<String> = emptyList(),
    val excludedTests: List<String> = emptyList(),
)

internal fun MutationExtension.resolveFilters(): MutationFilters =
    MutationFilters(
        includedFiles = includedFiles.get().sorted(),
        excludedFiles = excludedFiles.get().sorted(),
        includedOperators = includedOperators.get().sorted(),
        excludedOperators = excludedOperators.get().sorted(),
        excludedCalls = excludedCalls.get().sorted(),
        excludedTests = excludedTests.get().sorted(),
    )
