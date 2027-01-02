package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.ManifestEntry
import com.jsoizo.komutant.contract.Mutation
import com.jsoizo.komutant.contract.MutationManifest
import com.jsoizo.komutant.contract.SkippedMutation
import java.io.File
import kotlinx.serialization.json.Json
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageLocation
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.ir.IrFileEntry
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.name.FqName

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal class MutationIrExtension(
    private val manifest: File,
    sourceRoot: File,
    buildRoot: File,
    private val operators: List<MutantFinder>,
    private val messageCollector: MessageCollector,
    private val skipsRequiredCode: Boolean = true,
    excludedCalls: List<String> = emptyList(),
    private val sourceFilter: SourceFilter = SourceFilter(),
) : IrGenerationExtension {
    private val sourceRoot = sourceRoot.canonicalFile.toPath()
    private val buildRoot = buildRoot.canonicalFile.toPath()
    private val excludedCalls = excludedCalls.map { pattern ->
        pattern.split('*').joinToString(".*", transform = Regex::escape).toRegex()
    }

    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val builtIns = pluginContext.irBuiltIns
        fun runtimeSelector(name: String, vararg parameters: IrType): IrSimpleFunctionSymbol {
            val fqName = FqName("com.jsoizo.komutant.runtime.$name")
            return moduleFragment.files
                .asSequence()
                .flatMap { it.declarations }
                .filterIsInstance<IrSimpleFunction>()
                .singleOrNull { function ->
                    function.fqNameWhenAvailable == fqName &&
                        function.returnType == builtIns.booleanType &&
                        function.parameters.map { it.type } == parameters.asList()
                }
                ?.symbol ?: error("Komutant requires $fqName")
        }
        val select by lazy { runtimeSelector("select", builtIns.intType) }
        val selectBoundary by lazy { runtimeSelector("selectBoundary", builtIns.intType, builtIns.booleanType) }

        val skippedSources = sortedSetOf<String>()
        val files =
            moduleFragment.files
                .mapNotNull { file ->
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
                }
                .sortedBy { (path, _) -> path }

        val selectedFiles = files.filter { (path, _) -> sourceFilter.selects(path) }
        val foundByFile = selectedFiles.map { (path, file) ->
            val source = SourceText(file.normalizedSource())
            val suppressionComments = source.suppressionComments()
            val candidates = file.mutationCandidateExpressions()
            val context =
                MutationContext(
                    source,
                    builtIns,
                    candidates.parents,
                    // The replacement of the deprecated function does not exist in Kotlin 2.3.10
                    @Suppress("DEPRECATION") pluginContext::referenceFunctions,
                    skipsRequiredCode,
                    excludedCalls,
                )
            val suppressions = suppressionComments.filterIsInstance<Suppression>()
            val found = context.findMutants(candidates.expressions, operators, suppressions)
            val skipped = found.undecided.mapNotNull { it.describeSkipped(path, file.fileEntry) }
            FoundInFile(
                file,
                found.mutants.map { DescribedRewrite(context.describe(it, path, file.fileEntry), it.rewrite) },
                found.suppressed.map { context.describe(it, path, file.fileEntry) },
                skipped,
                suppressionComments.filterIsInstance<InvalidSuppression>(),
            )
        }
        val invalidSuppressions = foundByFile.flatMap { found ->
            found.invalidSuppressions.map { found.file.fileEntry to it }
        }
        invalidSuppressions.forEach { (entry, invalid) ->
            messageCollector.report(CompilerMessageSeverity.ERROR, invalid.problem, entry.locationOf(invalid.comment))
        }
        if (invalidSuppressions.isNotEmpty()) return

        val ids =
            foundByFile
                .flatMap { it.rewrites }
                .map { it.mutation }
                .distinct()
                .withIndex()
                .associate { (index, mutation) -> mutation to index + 1 }
        foundByFile
            .filter { it.rewrites.isNotEmpty() }
            .forEach { found ->
                val rewrites = found.rewrites.map { IdentifiedRewrite(ids.getValue(it.mutation), it.rewrite) }
                embedMutants(found.file, rewrites, select, { selectBoundary }, pluginContext)
            }

        manifest.parentFile.mkdirs()
        val mutations = ids.map { (mutation, id) -> ManifestEntry(id, mutation) }
        val unmatchedIncludes = sourceFilter.unmatchedIncludes(files.map { (path, _) -> path })
        val skippedMutations = foundByFile.flatMap { it.skipped }.distinct()
        val suppressedMutations = foundByFile.flatMap { it.suppressed }.distinct()
        val content =
            MutationManifest(
                mutations,
                skippedSources.toList(),
                unmatchedIncludes,
                skippedMutations,
                suppressedMutations,
            )
        manifest.writeText(Json.encodeToString(content) + "\n")
    }
}

private class DescribedRewrite(val mutation: Mutation, val rewrite: Rewrite)

private class FoundInFile(
    val file: IrFile,
    val rewrites: List<DescribedRewrite>,
    val suppressed: List<Mutation>,
    val skipped: List<SkippedMutation>,
    val invalidSuppressions: List<InvalidSuppression>,
)

private fun IrFileEntry.locationOf(range: SourceRange): CompilerMessageLocation? {
    val start = getLineAndColumnNumbers(range.start)
    return CompilerMessageLocation.create(name, start.line + 1, start.column + 1, null)
}

/** IR offsets count each line break as one character and leave out the byte order mark. */
private fun IrFile.normalizedSource(): String =
    File(fileEntry.name).readText().removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')

private fun MutationContext.describe(mutant: Mutant, path: String, entry: IrFileEntry): Mutation {
    val range = mutant.range
    val start = entry.getLineAndColumnNumbers(range.start)
    val end = entry.getLineAndColumnNumbers(range.end)
    return Mutation(
        path,
        start.line + 1,
        start.column + 1,
        end.line + 1,
        end.column + 1,
        mutant.mutatorName,
        source.textOf(range),
        mutant.replacement,
    )
}

private fun IrExpression.describeSkipped(path: String, entry: IrFileEntry): SkippedMutation? {
    // Code generated by another compiler plugin can have no source range, and such code gets no mutants
    if (startOffset !in 0..<endOffset) return null
    val start = entry.getLineAndColumnNumbers(startOffset)
    val end = entry.getLineAndColumnNumbers(endOffset)
    return SkippedMutation(path, start.line + 1, start.column + 1, end.line + 1)
}
