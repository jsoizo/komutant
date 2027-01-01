package com.jsoizo.komutant

internal data class KotlinMinorVersion(val major: Int, val minor: Int) : Comparable<KotlinMinorVersion> {
    val supportsWeb: Boolean get() = this >= KotlinMinorVersion(2, 5)

    override fun compareTo(other: KotlinMinorVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor })

    override fun toString(): String = "$major.$minor"

    companion object {
        private val stableRelease = Regex("""(\d+)\.(\d+)\.\d+""")

        fun ofStableRelease(version: String): KotlinMinorVersion? = stableRelease.matchEntire(version)?.destructured?.let { (major, minor) ->
            KotlinMinorVersion(major.toInt(), minor.toInt())
        }
    }
}
