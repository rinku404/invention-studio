package com.inventionstudio.storage

import java.io.File
import java.nio.file.Files

internal actual fun createTempTestDir(prefix: String): String =
    Files.createTempDirectory(prefix).toAbsolutePath().toString()

internal actual fun deleteTempTestDir(path: String) {
    File(path).deleteRecursively()
}
