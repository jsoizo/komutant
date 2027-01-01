package com.jsoizo.komutant

internal fun Throwable.reportMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName.ifEmpty { javaClass.name }
