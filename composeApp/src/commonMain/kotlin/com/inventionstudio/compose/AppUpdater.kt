package com.inventionstudio.compose

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class UpdateReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val versionName: String,
    val apkDownloadUrl: String,
    val releaseNotes: String,
    val apkSizeBytes: Long,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String, val latest: UpdateReleaseInfo?) : UpdateState
    data class Available(val currentVersion: String, val latest: UpdateReleaseInfo) : UpdateState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val latest: UpdateReleaseInfo,
    ) : UpdateState

    data class ReadyToInstall(val latest: UpdateReleaseInfo) : UpdateState
    data class NeedsInstallPermission(val latest: UpdateReleaseInfo) : UpdateState
    data class Error(val message: String) : UpdateState
}

interface AppUpdater {
    val currentVersionCode: Int
    val currentVersionName: String
    val repoSlug: String
    val supportsAutoInstall: Boolean
    val state: StateFlow<UpdateState>

    suspend fun checkForUpdates(silent: Boolean = false)
    suspend fun downloadAndInstall(release: UpdateReleaseInfo)
    fun openUnknownSourcesSettings()
}

object GitHubReleaseParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val versionCodeRegex = Regex("""versionCode\s*[:=]\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val trailingDigitsRegex = Regex("""(\d+)$""")

    fun parseLatestRelease(responseBody: String): UpdateReleaseInfo? {
        val root = runCatching { json.parseToJsonElement(responseBody).jsonObject }.getOrNull() ?: return null
        val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        val body = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val assets = root["assets"]?.jsonArray ?: return null

        val apkAsset = assets
            .mapNotNull { runCatching { it.jsonObject }.getOrNull() }
            .firstOrNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith(".apk", ignoreCase = true)
            } ?: return null

        val downloadUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
        val sizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L
        val versionName = tagName.removePrefix("v").ifBlank { tagName }
        val versionCode = extractVersionCode(tagName, body)

        return UpdateReleaseInfo(
            tagName = tagName,
            versionCode = versionCode,
            versionName = versionName,
            apkDownloadUrl = downloadUrl,
            releaseNotes = body.ifBlank { "New GitHub Actions build ($tagName)." },
            apkSizeBytes = sizeBytes,
        )
    }

    fun extractVersionCode(tagName: String, body: String): Int {
        versionCodeRegex.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        trailingDigitsRegex.find(tagName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return 1
    }
}

class NoOpAppUpdater(
    override val currentVersionCode: Int = 1,
    override val currentVersionName: String = "0.1.0-desktop",
    override val repoSlug: String = "rinku404/invention-studio",
) : AppUpdater {
    override val supportsAutoInstall: Boolean = false
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override suspend fun checkForUpdates(silent: Boolean) {
        if (!silent) {
            _state.value = UpdateState.UpToDate(currentVersionName, latest = null)
        }
    }

    override suspend fun downloadAndInstall(release: UpdateReleaseInfo) {
        _state.value = UpdateState.Error("In-app APK updates are available on Android devices.")
    }

    override fun openUnknownSourcesSettings() = Unit
}
