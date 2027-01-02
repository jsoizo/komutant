package com.jsoizo.komutant

/** The rules that create mutations. `docs/mutations.md` describes each one under its [id]. */
public enum class MutationOperator {
    /** `a < b` becomes `a <= b`. */
    BOUNDARY,

    /** The condition of an `if` or a `when` branch becomes `false` or `true`. */
    CONDITION,

    /** `a && b` and `a || b` become `a` or `b`. */
    LOGICAL_OPERAND,

    /** `a == b` becomes `a != b`, and `!a` becomes `a`. */
    NEGATION,

    /** `a ?: b` becomes `b`. */
    ELVIS,

    /** `a?.b` becomes `null`. */
    SAFE_CALL,

    /** `a as? T` becomes `null`. */
    SAFE_CAST,

    /** A call whose value is unused, such as `list.add(1)`, is skipped. */
    CALL_REMOVAL,

    /** `true` becomes `false`. */
    BOOLEAN_LITERAL,

    /** `a + b` becomes `a - b`. */
    ARITHMETIC,

    /** `a++` becomes `a--`, and `a += b` becomes `a -= b`. */
    INCREMENT,

    /** `a..b` becomes `a..<b`. */
    RANGE,

    /** `break` becomes `continue`. */
    LOOP_JUMP,

    /** `user.copy(name = n)` becomes `user.copy()`. */
    COPY_ARGUMENT,

    /** A computed non-null `Boolean` function result becomes `true` or `false`. */
    BOOLEAN_RETURN;

    /** The operator ID used in compiler options, report filter fields, and `docs/mutations.md`. */
    public val id: String
        get() = name.lowercase().replace('_', '-')

    public companion object {
        /** Returns the mutation operator with this [MutationOperator.id], or null if there is none. */
        public fun fromId(id: String): MutationOperator? = entries.find { it.id == id }
    }
}
