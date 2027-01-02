package com.jsoizo.komutant.runtime

private const val BASELINE = 0
private const val NOT_RUNNING = -1

private val activeId = environment("KOMUTANT_ID")?.toInt() ?: NOT_RUNNING
private val hitDirectory = environment("KOMUTANT_HITS")
private val testHitDirectory = environment("KOMUTANT_TEST_HITS")
private val recordTestHit = testHitDirectory?.takeIf { activeId == BASELINE }?.let(::testHitRecorder)

// Read this once per call. Threads grow it without a lock, so another thread can replace it with a smaller copy.
private var recorded = BooleanArray(65_536)

internal fun select(id: Int): Boolean {
    val selected = id == activeId
    recordTestHit?.invoke(id)
    if (selected || activeId == BASELINE) recordOnce(id)
    return selected
}

private fun recordOnce(id: Int) {
    val known = recorded
    if (id < known.size && known[id]) return
    recordHit(requireNotNull(hitDirectory), id)
    if (id < known.size) {
        known[id] = true
    } else {
        recorded = known.copyOf(maxOf(id + 1, known.size * 2)).also { it[id] = true }
    }
}
