package com.jsoizo.komutant.report

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.gradle.api.GradleException

internal fun rejectSymbolicLink(path: Path, content: String) {
    if (Files.isSymbolicLink(path)) throw GradleException("Cannot write $content through a symbolic link: $path")
}

internal fun writeReportFile(output: File, text: String) {
    val file = output.toPath()
    val parent =
        requireNotNull(file.parent ?: file.toAbsolutePath().parent) {
            "Cannot write ${output.name} to root path: $file"
        }
    rejectSymbolicLink(parent, output.name)
    rejectSymbolicLink(file, output.name)
    val directory = Files.createDirectories(parent)
    // Files.createTempFile would make the report readable only by its owner
    val temporary = directory.resolve("${output.name}.tmp")
    Files.deleteIfExists(temporary)
    try {
        Files.write(temporary, text.toByteArray(), CREATE_NEW)
        try {
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, file, REPLACE_EXISTING)
        }
    } catch (error: FileAlreadyExistsException) {
        throw error
    } catch (error: Throwable) {
        try {
            Files.deleteIfExists(temporary)
        } catch (cleanup: IOException) {
            error.addSuppressed(cleanup)
        }
        throw error
    }
}
