package integration.server

fun isSmall(bytes: Int): Boolean = bytes < 1000

fun isFast(millis: Int): Boolean = millis < 200

fun isRecent(days: Int): Boolean = days < 7
