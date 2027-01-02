package com.jsoizo.komutant.runtime

private const val BASELINE = 0
private const val NOT_RUNNING = -1

private val activeId = environment("KOMUTANT_ID")?.toInt() ?: NOT_RUNNING
private val hitDirectory = environment("KOMUTANT_HITS")
private val testHitDirectory = environment("KOMUTANT_TEST_HITS")
private val recordTestHit = testHitDirectory?.takeIf { activeId == BASELINE }?.let(::testHitRecorder)

private const val EVALUATED: Byte = 1
private const val ELIGIBLE: Byte = 2
private var recorded = ByteArray(65_536)

internal fun select(id: Int): Boolean {
    val selected = id == activeId
    recordTestHit?.invoke(id)
    if (selected || activeId == BASELINE) recordOnce(id, ELIGIBLE)
    return selected
}

internal fun selectBoundary(id: Int, operandsEqual: Boolean): Boolean {
    if (operandsEqual || activeId != BASELINE) return select(id)
    recordOnce(id, EVALUATED)
    return false
}

private fun recordOnce(id: Int, state: Byte) {
    val snapshot = recorded
    if (id < snapshot.size && snapshot[id] >= state) return
    recordHit(requireNotNull(hitDirectory), if (state == ELIGIBLE) id else -id)
    if (id < snapshot.size) {
        snapshot[id] = state
    } else {
        recorded = snapshot.copyOf(maxOf(id + 1, snapshot.size * 2)).also { it[id] = state }
    }
}
