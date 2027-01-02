package com.jsoizo.komutant.configuration

internal data class KotlinMinorVersion(val major: Int, val minor: Int) : Comparable<KotlinMinorVersion> {
    val supportsWeb: Boolean
        get() = this >= KotlinMinorVersion(2, 5)

    override fun compareTo(other: KotlinMinorVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor })

    override fun toString(): String = "$major.$minor"

    companion object {
        private val stableRelease = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")

        fun ofStableRelease(version: String): KotlinMinorVersion? {
            val (major, minor) = stableRelease.matchEntire(version)?.destructured ?: return null
            return KotlinMinorVersion(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null)
        }
    }
}
