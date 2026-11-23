package io.github.daanishsuhood.morphplayer.net

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.daanishsuhood.morphplayer.BuildConfig
import io.github.daanishsuhood.morphplayer.data.AppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Asks GitHub for MorphPlayerMobile's latest release and installs it when asked: the APK is downloaded, checked
 * against the SHA-256 in the release's SHA256SUMS.txt, and handed to Android's package installer.
 *
 * Android only installs an update signed with the same key as the installed app, so every release must be
 * signed with the one release key (see keystore.properties in the README).
 */
object Updates {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/DaanishSuhood/MorphPlayerMobile/releases/latest"
    private const val CHECKSUM_FILE = "SHA256SUMS.txt"
    private const val CHECK_EVERY_MS = 24L * 60 * 60 * 1000

    data class Release(val version: String, val apkName: String, val apkUrl: String, val checksumUrl: String?)

    sealed interface Status {
        data object Idle : Status
        data object Checking : Status
        data object UpToDate : Status
        data object CheckFailed : Status
        data class Downloading(val percent: Int) : Status
        data class Failed(val message: String) : Status
        /** Android needs this app allowed to install apps first. */
        data class NeedsInstallPermission(val manual: Boolean) : Status
    }

    val currentVersion: String = BuildConfig.VERSION_NAME

    private val _available = MutableStateFlow<Release?>(null)

    /** A newer release than this one, once a check has found it. */
    val available: StateFlow<Release?> = _available.asStateFlow()

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()

    fun checkIfDue(scope: CoroutineScope, state: AppState) {
        val last = state.updateCheckedMs
        val now = System.currentTimeMillis()
        if (state.checkForUpdates && (now - last >= CHECK_EVERY_MS || last > now)) scope.launch { check(state) }
    }

    /** Asks GitHub now. False if it couldn't be reached. */
    suspend fun check(state: AppState): Boolean {
        _status.value = Status.Checking
        val release = withContext(Dispatchers.IO) {
            try {
                val json = JSONObject(Http.getText(LATEST_RELEASE_API, accept = "application/vnd.github+json"))
                val version = json.getString("tag_name").trim().trimStart('v', 'V')
                val assets = json.getJSONArray("assets")
                var apk: Pair<String, String>? = null
                var checksums: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    val url = asset.getString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && apk == null) apk = name to url
                    if (name.equals(CHECKSUM_FILE, ignoreCase = true)) checksums = url
                }
                Result.success(apk?.let { Release(version, it.first, it.second, checksums) } to version)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val (found, version) = release.getOrElse {
            _status.value = Status.CheckFailed
            return false
        }
        state.updateCheckedMs = System.currentTimeMillis()
        state.latestVersion = version
        state.save()
        _available.value = found?.takeIf { isNewer(it.version, currentVersion) }
        _status.value = if (_available.value == null) Status.UpToDate else Status.Idle
        return true
    }

    fun downloadAndInstall(context: Context, scope: CoroutineScope) {
        val release = _available.value ?: return
        if (_status.value is Status.Downloading) return
        val app = context.applicationContext
        if (!canInstall(app)) {
            askForInstallPermission(app)
            return
        }
        scope.launch {
            _status.value = Status.Downloading(0)
            try {
                val apk = withContext(Dispatchers.IO) { download(app, release) { _status.value = Status.Downloading(it) } }
                _status.value = Status.Idle
                install(app, apk)
            } catch (e: Exception) {
                _status.value = Status.Failed(e.message ?: "The download failed")
            }
        }
    }

    private fun canInstall(context: Context) =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    private fun askForInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            _status.value = Status.NeedsInstallPermission(manual = false)
        } catch (_: ActivityNotFoundException) {
            // Some builds leave the screen out; the setting is then under Security or Apps.
            _status.value = Status.NeedsInstallPermission(manual = true)
        }
    }

    private fun download(context: Context, release: Release, progress: (Int) -> Unit): File {
        val checksumUrl = release.checksumUrl ?: throw IOException("The release has no $CHECKSUM_FILE to check the download against")
        val expected = expectedHash(Http.getText(checksumUrl, maxBytes = 64 * 1024), release.apkName)
            ?: throw IOException("$CHECKSUM_FILE has no checksum for ${release.apkName}")

        val folder = File(context.cacheDir, "updates")
        folder.mkdirs()
        folder.listFiles()?.forEach { it.delete() }
        val partial = File(folder, "${release.apkName}.partial")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = Http.open(release.apkUrl)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code while downloading the update")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPercent = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastPercent) progress(percent).also { lastPercent = percent }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expected, ignoreCase = true)) {
            partial.delete()
            throw IOException("The download doesn't match its published checksum")
        }
        val apk = File(folder, release.apkName)
        if (!partial.renameTo(apk)) throw IOException("Couldn't save the update")
        return apk
    }

    private fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            _status.value = Status.Failed("This device has no package installer")
        }
    }

    /** The hash for [fileName] in a sha256sum-style file, or the only hash in it. */
    private fun expectedHash(text: String, fileName: String): String? {
        val sha = Regex("^[0-9a-fA-F]{64}$")
        for (line in text.lines()) {
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && parts[1].trimStart('*') == fileName && sha.matches(parts[0])) return parts[0]
        }
        val all = Regex("\\b[0-9a-fA-F]{64}\\b").findAll(text).toList()
        return all.singleOrNull()?.value
    }

    /** Whether version [a] ("1.2.0") is newer than [b]. */
    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
