package com.jsoizo.komutant.runtime

private const val BASELINE = 0
private const val NOT_RUNNING = -1

private val activeId = environment("KOMUTANT_ID")?.toInt() ?: NOT_RUNNING
private val hitDirectory = environment("KOMUTANT_HITS")
private val testHitDirectory = environment("KOMUTANT_TEST_HITS")
private val recordTestHit = testHitDirectory?.takeIf { activeId == BASELINE }?.let(::testHitRecorder)

private val recorded = BooleanArray(65_536)

internal fun select(id: Int): Boolean {
    val selected = id == activeId
    recordTestHit?.invoke(id)
    if (selected || activeId == BASELINE) recordOnce(id)
    return selected
}

private fun recordOnce(id: Int) {
    if (id < recorded.size && recorded[id]) return
    recordHit(requireNotNull(hitDirectory), id)
    if (id < recorded.size) recorded[id] = true
}
