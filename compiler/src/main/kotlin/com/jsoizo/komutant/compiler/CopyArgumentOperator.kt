package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.renderer.render

internal val copyArgumentOperator =
    MutantFinder(
        find = { expression -> (expression as? IrCall)?.let(::copyArgumentMutants).orEmpty() },
    )

private class WrittenArgument(val index: Int, val name: String, val range: SourceRange, val isNamed: Boolean)

private fun MutationContext.copyArgumentMutants(call: IrCall): List<Mutant> {
    if (!call.copiesDataClass() || call.arguments.any { it?.type?.isNothing() == true }) return emptyList()
    if (isValueUnused(call)) return emptyList()
    val range = source.rangeOf(call) ?: return emptyList()
    val list = argumentListOf(call, range) ?: return emptyList()
    val arguments = writtenArguments(call, list) ?: return emptyList()

    return arguments.map { omitted ->
        val kept =
            arguments
                .filter { it !== omitted }
                .map { argument ->
                    val text = source.textOf(argument.range)
                    if (argument.isNamed || argument.range.start < omitted.range.start) text
                    else " ${argument.name} = ${text.trimStart()}"
                }
        val written = if (omitted === arguments.first()) kept.joinToString(",").trimStart() else kept.joinToString(",")
        val replacement = source.textOf(range.copy(end = list.start)) + written + ")"
        Mutant(
            MutatorName.CopyArgument,
            range,
            replacement,
            Rewrite.ChangeCall(call, call.symbol, omittedParameterIndex = omitted.index),
        )
    }
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrCall.copiesDataClass(): Boolean {
    val function = symbol.owner
    val copied = (function.parent as? IrClass)?.takeIf { it.isData } ?: return false
    return function.name.asString() == "copy" &&
        copied.functions.count { it.name == function.name } == 1 &&
        // A private `copy` of a library is missing in the class, so the only one can still be another function
        function.parameters.drop(1).all { it.defaultValue != null }
}

private fun MutationContext.argumentListOf(call: IrCall, range: SourceRange): SourceRange? {
    if (!source.textOf(range).endsWith(')')) return null
    // The range of an implicit receiver can be the whole call
    val receiverEnd = call.arguments[0]?.let(source::rangeOf)?.end?.takeIf { it in range.start..<range.end }
    val name = source.findToken(SourceRange(receiverEnd ?: range.start, range.end), "copy") ?: return null
    val open = source.findToken(SourceRange(name.end, range.end), "(") ?: return null
    return SourceRange(open.end, range.end - 1)
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.writtenArguments(call: IrCall, list: SourceRange): List<WrittenArgument>? {
    val values =
        call.arguments
            .withIndex()
            .drop(1)
            .mapNotNull { (index, argument) -> argument?.let { index to it } }
            .map { (index, argument) -> index to (source.rangeOf(argument) ?: return null) }
            .sortedBy { (_, value) -> value.start }
    val commas = values.zipWithNext { (_, value), (_, next) ->
        source.findToken(SourceRange(value.end, next.start), ",") ?: return null
    }
    return values.mapIndexed { position, (index, value) ->
        val start = commas.getOrNull(position - 1)?.end ?: list.start
        val end = commas.getOrNull(position)?.start ?: list.end
        val name = call.symbol.owner.parameters[index].name
        val isNamed = source.textAfterToken(SourceRange(start, value.start), name.asString())?.startsWith("=") == true
        // The replacement of Name.render does not exist in Kotlin 2.3
        @Suppress("DEPRECATION") WrittenArgument(index, name.render(), SourceRange(start, end), isNamed)
    }
}
