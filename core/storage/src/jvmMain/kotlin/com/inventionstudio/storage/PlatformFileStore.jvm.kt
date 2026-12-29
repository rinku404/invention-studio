package com.inventionstudio.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

actual fun createPlatformFileStore(rootDirPath: String): PlatformFileStore =
    JvmPlatformFileStore(rootDirPath)

internal class JvmPlatformFileStore(
    rootDirPath: String,
) : PlatformFileStore {

    private val rootDir = File(rootDirPath)

    override suspend fun ensureDirectory(relativeDir: String) {
        withContext(Dispatchers.IO) {
            val dir = resolveDir(relativeDir)
            if (!dir.exists()) {
                dir.mkdirs()
            }
        }
    }

    override suspend fun listFileNames(relativeDir: String, suffix: String): List<String> =
        withContext(Dispatchers.IO) {
            val dir = resolveDir(relativeDir)
            if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
            dir.listFiles()
                ?.asSequence()
                ?.filter { it.isFile && it.name.endsWith(suffix) }
                ?.map { it.name }
                ?.sorted()
                ?.toList()
                ?: emptyList()
        }

    override suspend fun readText(relativeDir: String, fileName: String): String? =
        withContext(Dispatchers.IO) {
            val target = resolveFile(relativeDir, fileName)
            if (!target.exists() || !target.isFile) null else target.readText(Charsets.UTF_8)
        }

    override suspend fun writeText(relativeDir: String, fileName: String, content: String) {
        withContext(Dispatchers.IO) {
            val dir = resolveDir(relativeDir)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            val target = resolveFile(relativeDir, fileName)
            val tmp = File(dir, "$fileName.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (target.exists() && !target.delete()) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            } else if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    override suspend fun deleteFile(relativeDir: String, fileName: String): Boolean =
        withContext(Dispatchers.IO) {
            val target = resolveFile(relativeDir, fileName)
            target.exists() && target.delete()
        }

    override suspend fun exists(relativeDir: String, fileName: String): Boolean =
        withContext(Dispatchers.IO) {
            resolveFile(relativeDir, fileName).exists()
        }

    private fun resolveDir(relativeDir: String): File {
        val dir = File(rootDir, relativeDir)
        require(dir.canonicalPath.startsWith(rootDir.canonicalPath)) {
            "Invalid relative directory: $relativeDir"
        }
        return dir
    }

    private fun resolveFile(relativeDir: String, fileName: String): File {
        val dir = resolveDir(relativeDir)
        val file = File(dir, fileName)
        require(file.canonicalPath.startsWith(dir.canonicalPath)) {
            "Invalid file path: $fileName"
        }
        return file
    }
}
