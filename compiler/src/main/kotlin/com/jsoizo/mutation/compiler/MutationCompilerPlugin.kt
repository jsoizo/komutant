@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package com.jsoizo.mutation.compiler

import com.jsoizo.mutation.MutationOperator
import com.jsoizo.mutation.contract.COMPILER_PLUGIN_ID
import com.jsoizo.mutation.contract.CompilerOption
import java.io.File
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CliOptionProcessingException
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

internal val manifestPath = CompilerConfigurationKey.create<File>("Kotlin Mutation manifest path")
internal val sourceRootPath = CompilerConfigurationKey.create<File>("Kotlin Mutation source root")
internal val buildRootPath = CompilerConfigurationKey.create<File>("Kotlin Mutation build root")
internal val selectedOperators = CompilerConfigurationKey.create<List<MutationOperator>>("Kotlin Mutation operators")
internal val excludedOperators = CompilerConfigurationKey.create<List<MutationOperator>>("Kotlin Mutation excluded operators")
internal val excludedCallPatterns = CompilerConfigurationKey.create<List<String>>("Kotlin Mutation excluded calls")
internal val includedFilePatterns = CompilerConfigurationKey.create<List<String>>("Kotlin Mutation included files")
internal val excludedFilePatterns = CompilerConfigurationKey.create<List<String>>("Kotlin Mutation excluded files")

class MutationCommandLineProcessor : CommandLineProcessor {
    private val options = CompilerOption.entries.associateBy {
        CliOption(it.optionName, it.valueDescription, it.description, it.required, it.repeatable)
    }
    override val pluginId = COMPILER_PLUGIN_ID
    override val pluginOptions = options.keys

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) =
        process(options.getValue(option as CliOption), CompilerOption.unescape(value), configuration)

    private fun process(option: CompilerOption, value: String, configuration: CompilerConfiguration) {
        fun path(): File = File(value).also {
            if (!it.isAbsolute) throw CliOptionProcessingException("Kotlin Mutation ${option.optionName} path must be absolute: $value")
        }

        fun operator(): MutationOperator = MutationOperator.entries.find { it.id == value }
            ?: throw CliOptionProcessingException("Unknown Kotlin Mutation operator: $value")

        when (option) {
            CompilerOption.MANIFEST -> configuration.put(manifestPath, path())
            CompilerOption.SOURCE_ROOT -> configuration.put(sourceRootPath, path())
            CompilerOption.BUILD_ROOT -> configuration.put(buildRootPath, path())
            CompilerOption.OPERATOR -> configuration.add(selectedOperators, operator())
            CompilerOption.EXCLUDED_OPERATOR -> configuration.add(excludedOperators, operator())
            CompilerOption.EXCLUDED_CALL -> configuration.add(excludedCallPatterns, value)
            CompilerOption.INCLUDED_FILE -> configuration.add(includedFilePatterns, value)
            CompilerOption.EXCLUDED_FILE -> configuration.add(excludedFilePatterns, value)
        }
    }
}

class MutationCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val pluginId = COMPILER_PLUGIN_ID
    override val supportsK2 = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val operators = configuration.get(selectedOperators) ?: MutationOperator.entries.filter { it.finder.enabledByDefault }
        val extension = MutationIrExtension(
            configuration.getNotNull(manifestPath),
            configuration.getNotNull(sourceRootPath),
            configuration.getNotNull(buildRootPath),
            (operators - configuration.getList(excludedOperators).toSet()).map { it.finder },
            excludedCalls = configuration.getList(excludedCallPatterns),
            sourceFilter = SourceFilter(configuration.getList(includedFilePatterns), configuration.getList(excludedFilePatterns)),
        )
        IrGenerationExtension.registerExtension(extension)
    }
}
