package com.jsoizo.komutant.contract

public const val COMPILER_PLUGIN_ID: String = "com.jsoizo.komutant"

/** The options that the Gradle plugin passes to the compiler plugin. */
public enum class CompilerOption(
    public val optionName: String,
    public val valueDescription: String,
    public val description: String,
    public val required: Boolean = false,
    public val repeatable: Boolean = false,
) {
    MANIFEST("manifest", "<absolute path>", "Output path for the mutation manifest"),
    SOURCE_ROOT("sourceRoot", "<absolute path>", "Project directory used to compute relative source paths"),
    BUILD_ROOT("buildRoot", "<absolute path>", "Build directory, whose generated sources get no mutations"),
    OPERATOR("operator", "<id>", "Mutation operator to use instead of all operators", repeatable = true),
    EXCLUDED_OPERATOR("excludedOperator", "<id>", "Mutation operator to leave out", repeatable = true),
    EXCLUDED_CALL(
        "excludedCall",
        "<pattern>",
        "Qualified name of functions whose calls are not removed",
        repeatable = true,
    ),
    INCLUDED_FILE(
        "includedFile",
        "<pattern>",
        "Relative path of source files to mutate instead of all files",
        repeatable = true,
    ),
    EXCLUDED_FILE(
        "excludedFile",
        "<pattern>",
        "Relative path of source files that get no mutations",
        repeatable = true,
    ),
    TEST_SCOPE(
        "testScope",
        "true",
        "Instrument a test compilation to record which test reaches each mutant, instead of embedding mutants",
    );

    public fun arguments(value: String): List<String> =
        listOf("-P", "plugin:$COMPILER_PLUGIN_ID:$optionName=${escape(value)}")

    public companion object {
        // The Kotlin compiler splits the value of -P at commas
        private fun escape(value: String): String = value.replace("%", "%25").replace(",", "%2C")

        public fun unescape(value: String): String = value.replace("%2C", ",").replace("%25", "%")
    }
}
