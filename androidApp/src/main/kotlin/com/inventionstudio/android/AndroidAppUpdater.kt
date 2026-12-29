package com.inventionstudio.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.inventionstudio.compose.AppUpdater
import com.inventionstudio.compose.GitHubReleaseParser
import com.inventionstudio.compose.UpdateReleaseInfo
import com.inventionstudio.compose.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class AndroidAppUpdater(
    private val context: Context,
    override val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    override val currentVersionName: String = BuildConfig.VERSION_NAME,
    override val repoSlug: String = "rinku404/invention-studio",
) : AppUpdater {

    override val supportsAutoInstall: Boolean = true

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var lastDownloadedFile: File? = null

    override suspend fun checkForUpdates(silent: Boolean) {
        if (!silent) {
            _state.value = UpdateState.Checking
        }
        withContext(Dispatchers.IO) {
            try {
                val url = URL("https://api.github.com/repos/$repoSlug/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "InventionStudio-Android/$currentVersionName")
                }
                val code = conn.responseCode
                val body = try {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                } finally {
                    conn.disconnect()
                }

                if (code == 404) {
                    if (!silent) {
                        _state.value = UpdateState.UpToDate(currentVersionName, latest = null)
                    }
                    return@withContext
                }
                if (code !in 200..299) {
                    if (!silent) {
                        _state.value = UpdateState.Error("GitHub returned HTTP $code while checking releases.")
                    }
                    return@withContext
                }

                val release = GitHubReleaseParser.parseLatestRelease(body)
                if (release == null) {
                    if (!silent) {
                        _state.value = UpdateState.Error("Latest GitHub Release has no .apk asset yet.")
                    }
                    return@withContext
                }

                if (release.versionCode > currentVersionCode) {
                    _state.value = UpdateState.Available(currentVersionName, release)
                } else {
                    if (!silent) {
                        _state.value = UpdateState.UpToDate(currentVersionName, release)
                    }
                }
            } catch (t: Throwable) {
                if (!silent) {
                    _state.value = UpdateState.Error("Update check failed: ${t.message ?: "No network"}")
                }
            }
        }
    }

    override suspend fun downloadAndInstall(release: UpdateReleaseInfo) {
        withContext(Dispatchers.IO) {
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "invention-studio-update.apk")
                if (apkFile.exists()) apkFile.delete()

                _state.value = UpdateState.Downloading(
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes,
                    latest = release,
                )

                val conn = openFollowingRedirects(release.apkDownloadUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        _state.value = UpdateState.Error("APK download failed (HTTP $code).")
                        return@withContext
                    }
                    val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    val buf = ByteArray(16 * 1024)
                    conn.inputStream.use { input ->
                        FileOutputStream(apkFile).use { output ->
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                _state.value = UpdateState.Downloading(
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    latest = release,
                                )
                            }
                            output.flush()
                        }
                    }
                } finally {
                    conn.disconnect()
                }

                lastDownloadedFile = apkFile

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                    _state.value = UpdateState.NeedsInstallPermission(release)
                    return@withContext
                }

                _state.value = UpdateState.ReadyToInstall(release)
                withContext(Dispatchers.Main) {
                    launchPackageInstaller(apkFile)
                }
            } catch (t: Throwable) {
                _state.value = UpdateState.Error("Download error: ${t.message ?: "Unknown error"}")
            }
        }
    }

    override fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun retryInstallIfPermitted() {
        val file = lastDownloadedFile ?: return
        if (!file.exists()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            launchPackageInstaller(file)
        }
    }

    private fun launchPackageInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "InventionStudio-Android/$currentVersionName")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) return conn
                currentUrl = location
            } else {
                return conn
            }
        }
        return (URL(currentUrl).openConnection() as HttpURLConnection)
    }
}
