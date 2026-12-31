package com.jsoizo.komutant.contract

const val COMPILER_PLUGIN_ID = "com.jsoizo.komutant"

/** The options that the Gradle plugin passes to the compiler plugin. */
enum class CompilerOption(
    val optionName: String,
    val valueDescription: String,
    val description: String,
    val required: Boolean = false,
    val repeatable: Boolean = false,
) {
    MANIFEST("manifest", "<absolute path>", "Output path for the mutation manifest"),
    SOURCE_ROOT("sourceRoot", "<absolute path>", "Project directory used to compute relative source paths"),
    BUILD_ROOT("buildRoot", "<absolute path>", "Build directory, whose generated sources get no mutations"),
    OPERATOR("operator", "<id>", "Mutation operator to use instead of the default ones", repeatable = true),
    EXCLUDED_OPERATOR("excludedOperator", "<id>", "Mutation operator to leave out", repeatable = true),
    EXCLUDED_CALL("excludedCall", "<pattern>", "Qualified name of functions whose calls are not removed", repeatable = true),
    INCLUDED_FILE("includedFile", "<pattern>", "Relative path of source files to mutate instead of all files", repeatable = true),
    EXCLUDED_FILE("excludedFile", "<pattern>", "Relative path of source files that get no mutations", repeatable = true),
    TEST_SCOPE(
        "testScope", "true",
        "Instrument a test compilation to record which test reaches each mutant, instead of embedding mutants",
    );

    fun arguments(value: String): List<String> = listOf("-P", "plugin:$COMPILER_PLUGIN_ID:$optionName=${escape(value)}")

    companion object {
        // The Kotlin compiler splits the value of -P at commas
        private fun escape(value: String): String = value.replace("%", "%25").replace(",", "%2C")

        fun unescape(value: String): String = value.replace("%2C", ",").replace("%25", "%")
    }
}
