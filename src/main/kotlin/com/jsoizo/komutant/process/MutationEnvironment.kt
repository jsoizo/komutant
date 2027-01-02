package com.jsoizo.komutant.process

import java.nio.file.Path

internal const val ACTIVE_ID_ENV = "KOMUTANT_ID"
internal const val HITS_ENV = "KOMUTANT_HITS"
internal const val TEST_HITS_ENV = "KOMUTANT_TEST_HITS"

internal val mutationEnvironmentKeys = setOf(ACTIVE_ID_ENV, HITS_ENV, TEST_HITS_ENV)

internal class MutationEnvironment(val activeId: Int, val hits: Path, val testHits: Path?) {
    val host =
        mapOf(ACTIVE_ID_ENV to activeId.toString(), HITS_ENV to hits.toString()) +
            testHits?.let { mapOf(TEST_HITS_ENV to it.toString()) }.orEmpty()
}
