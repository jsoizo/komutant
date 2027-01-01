package com.jsoizo.komutant

internal enum class HostOs {
    LINUX,
    WINDOWS,
    OTHER,
    ;

    companion object {
        val current: HostOs = System.getProperty("os.name").let { name ->
            when {
                name == "Linux" -> LINUX
                name.startsWith("Windows") -> WINDOWS
                else -> OTHER
            }
        }
    }
}
