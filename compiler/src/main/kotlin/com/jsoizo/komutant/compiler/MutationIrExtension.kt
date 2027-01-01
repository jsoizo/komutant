package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.ManifestEntry
import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.contract.MutationManifest
import com.jsoizo.komutant.contract.SkippedMutation
import java.io.File
import kotlinx.serialization.json.Json
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.IrFileEntry
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.name.FqName

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal class MutationIrExtension(
    private val manifest: File,
    sourceRoot: File,
    buildRoot: File,
    operators: List<MutantFinder>,
    private val skipsRequiredCode: Boolean = true,
    excludedCalls: List<String> = emptyList(),
    private val sourceFilter: SourceFilter = SourceFilter(),
) : IrGenerationExtension {
    private val operators = operators.sortedBy { it.wrapsOthers }
    private val sourceRoot = sourceRoot.canonicalFile.toPath()
    private val buildRoot = buildRoot.canonicalFile.toPath()
    private val excludedCalls = excludedCalls.map { pattern -> pattern.split('*').joinToString(".*", transform = Regex::escape).toRegex() }

    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val builtIns = pluginContext.irBuiltIns
        val select by lazy {
            val name = FqName("com.jsoizo.komutant.runtime.select")
            moduleFragment.files.asSequence()
                .flatMap { it.declarations }
                .filterIsInstance<IrSimpleFunction>()
                .singleOrNull { function ->
                    function.fqNameWhenAvailable == name && function.returnType == builtIns.booleanType &&
                        function.parameters.singleOrNull()?.type == builtIns.intType
                }?.symbol ?: error("Komutant requires a top-level com.jsoizo.komutant.runtime.select(Int): Boolean")
        }

        val skippedSources = sortedSetOf<String>()
        val files = moduleFragment.files.mapNotNull { file ->
            val source = File(file.fileEntry.name).canonicalFile
            val path = source.toPath()
            when {
                path.startsWith(buildRoot) || !source.isFile -> null
                !path.startsWith(sourceRoot) -> {
                    skippedSources += sourceRoot.relativize(path).toFile().invariantSeparatorsPath
                    null
                }
                else -> sourceRoot.relativize(path).toFile().invariantSeparatorsPath to file
            }
        }.sortedBy { (path, _) -> path }

        val foundByFile = files.filter { (path, _) -> sourceFilter.selects(path) }.map { (path, file) ->
            val candidates = file.mutationCandidateExpressions()
            val context = MutationContext(
                SourceText(file.normalizedSource()),
                builtIns,
                candidates.parents,
                // The replacement of the deprecated function does not exist in Kotlin 2.3.10
                @Suppress("DEPRECATION")
                pluginContext::referenceFunctions,
                skipsRequiredCode,
                excludedCalls,
            )
            val found = context.findMutants(candidates.expressions, operators)
            val skipped = found.undecided.mapNotNull { it.describeSkipped(path, file.fileEntry) }
            Triple(file, found.mutants.map { it to context.describe(it, path, file.fileEntry) }, skipped)
        }
        val mutantsByFile = foundByFile.map { (file, mutants, _) -> file to mutants }
        val ids = mutantsByFile.flatMap { (_, mutants) -> mutants.map { (_, mutation) -> mutation } }.distinct()
            .withIndex().associate { (index, mutation) -> mutation to index + 1 }
        mutantsByFile.filter { (_, mutants) -> mutants.isNotEmpty() }.forEach { (file, mutants) ->
            val mutantsByTarget = mutants.groupBy(
                { (found, _) -> found.target },
                { (found, mutation) -> IdentifiedMutant(ids.getValue(mutation), found.mutant) },
            )
            embedMutants(file, mutantsByTarget, select, pluginContext)
        }

        manifest.parentFile.mkdirs()
        val mutations = ids.map { (mutation, id) -> ManifestEntry(id, mutation) }
        val unmatchedIncludes = sourceFilter.unmatchedIncludes(files.map { (path, _) -> path })
        val skippedMutations = foundByFile.flatMap { (_, _, skipped) -> skipped }.distinct()
        val content = MutationManifest(mutations, skippedSources.toList(), unmatchedIncludes, skippedMutations)
        manifest.writeText(Json.encodeToString(content) + "\n")
    }
}

/** IR offsets count each line break as one character and leave out the byte order mark. */
private fun IrFile.normalizedSource(): String =
    File(fileEntry.name).readText().removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')

private fun MutationContext.describe(found: FoundMutant, path: String, entry: IrFileEntry): Mutation {
    val range = found.mutant.range
    val start = entry.getLineAndColumnNumbers(range.start)
    val end = entry.getLineAndColumnNumbers(range.end)
    return Mutation(
        path, start.line + 1, start.column + 1, end.line + 1, end.column + 1,
        found.mutant.mutatorName, source.textOf(range), found.mutant.replacement,
    )
}

private fun IrExpression.describeSkipped(path: String, entry: IrFileEntry): SkippedMutation? {
    // Code generated by another compiler plugin can have no source range, and such code gets no mutants
    if (startOffset !in 0..<endOffset) return null
    val start = entry.getLineAndColumnNumbers(startOffset)
    return SkippedMutation(path, start.line + 1, start.column + 1)
}
