package com.jsoizo.komutant.report

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal fun readSource(projectDir: File, file: String): List<String> {
    return try {
        val root = projectDir.toPath().toRealPath()
        val relative = Path.of(file)
        val source = root.resolve(relative).normalize()
        if (relative.isAbsolute || !source.startsWith(root)) {
            return emptyList()
        }
        val realSource = source.toRealPath()
        if (realSource.startsWith(root) && Files.isRegularFile(realSource)) {
            Files.readAllLines(realSource)
        } else {
            emptyList()
        }
    } catch (_: IOException) {
        emptyList()
    } catch (_: InvalidPathException) {
        emptyList()
    }
}
