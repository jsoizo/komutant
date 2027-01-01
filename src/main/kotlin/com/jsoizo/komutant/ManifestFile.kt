package com.jsoizo.komutant

import com.jsoizo.komutant.contract.MutationManifest
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException

internal sealed interface ManifestFile {
    data class Valid(val manifest: MutationManifest) : ManifestFile
    data class Invalid(val summary: String, val cause: String) : ManifestFile
}

internal fun MutationManifest.skippedMutationsWarning(name: String, changedFiles: Set<String>?): String? {
    val skipped = skippedMutations.filter { changedFiles == null || it.file in changedFiles }
    if (skipped.isEmpty()) return null
    val places = skipped.take(10).joinToString(", ") { "${it.file}:${it.line}:${it.column}" }
    val more = if (skipped.size > 10) ", and ${skipped.size - 10} more" else ""
    return "$name skipped some mutations, because Komutant does not recognize how `?.`, `?:`, `&&`, or `||` was compiled there " +
        "and cannot check that they are safe: $places$more"
}

internal fun readManifest(file: File): ManifestFile = try {
    ManifestFile.Valid(Json.decodeFromString(Files.readString(file.toPath())))
} catch (error: NoSuchFileException) {
    ManifestFile.Invalid("The mutation manifest file is missing.", error.reportMessage())
} catch (error: IOException) {
    ManifestFile.Invalid("The mutation manifest file could not be read.", error.reportMessage())
} catch (error: IllegalArgumentException) {
    ManifestFile.Invalid("The mutation manifest file is invalid.", error.reportMessage())
}
