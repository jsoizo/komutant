package com.jsoizo.komutant.runtime

private const val BASELINE = 0
private const val NOT_RUNNING = -1

private val activeId = environment("KOMUTANT_ID")?.toInt() ?: NOT_RUNNING
private val hitDirectory = environment("KOMUTANT_HITS")
private val testHitDirectory = environment("KOMUTANT_TEST_HITS")
private val recordTestHit = testHitDirectory?.takeIf { activeId == BASELINE }?.let(::testHitRecorder)

private var recorded = BooleanArray(65_536)

internal fun select(id: Int): Boolean {
    val selected = id == activeId
    recordTestHit?.invoke(id)
    if (selected || activeId == BASELINE) recordOnce(id)
    return selected
}

private fun recordOnce(id: Int) {
    val snapshot = recorded
    if (id < snapshot.size && snapshot[id]) return
    recordHit(requireNotNull(hitDirectory), id)
    if (id < snapshot.size) {
        snapshot[id] = true
    } else {
        recorded = snapshot.copyOf(maxOf(id + 1, snapshot.size * 2)).also { it[id] = true }
    }
}
