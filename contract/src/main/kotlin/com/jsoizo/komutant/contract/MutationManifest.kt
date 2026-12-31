package com.jsoizo.komutant.contract

import kotlinx.serialization.Serializable

/** The list of mutants that the compiler plugin writes for the Gradle plugin. */
@Serializable
data class MutationManifest(
    val mutations: List<ManifestEntry>,
    val skippedSources: List<String>,
    val unmatchedIncludes: List<String> = emptyList(),
) {
    init {
        val ids = mutableSetOf<Int>()
        for ((id, mutation) in mutations) {
            require(ids.add(id)) { "duplicate mutant id: $id" }
            require(id > 0) { "non-positive mutant id: $id" }
            require(mutation.line > 0 && mutation.column > 0 && mutation.endLine > 0 && mutation.endColumn > 0) {
                "mutant $id has a non-positive source position"
            }
            require(mutation.file.isNotEmpty() && mutation.original.isNotEmpty()) { "mutant $id has an empty field" }
        }
    }
}

@Serializable
data class ManifestEntry(val id: Int, val mutation: Mutation)

@Serializable
data class Mutation(
    val file: String,
    val line: Int,
    val column: Int,
    val endLine: Int,
    val endColumn: Int,
    val mutatorName: MutatorName,
    val original: String,
    val replacement: String,
)

/**
 * Mutation operator categories in reports. A mutation operator can use several categories,
 * and several mutation operators can share one.
 */
enum class MutatorName {
    ArithmeticOperator,
    AssignmentOperator,
    BooleanLiteral,
    BooleanReturn,
    CallRemoval,
    ConditionalExpression,
    CopyArgument,
    EqualityOperator,
    LogicalOperator,
    LoopJump,
    OptionalChaining,
    RangeOperator,
    SafeCast,
    UpdateOperator,
}
