package sample

actual fun isFastConnection(latency: Int): Boolean = latency < 100

fun isStrongSignal(bars: Int): Boolean = bars > 2
