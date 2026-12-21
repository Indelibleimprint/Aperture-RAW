package com.example.engine

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
        val checkedAtMillis: Long,
    ) : UpdateCheckResult

    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseNotes: String,
        val releaseUrl: String,
        val checkedAtMillis: Long,
    ) : UpdateCheckResult

    data class Error(
        val message: String,
    ) : UpdateCheckResult
}

/**
 * Checks a user-configured GitHub repository ("owner/repo") or HTTPS release JSON endpoint
 * and compares semantic versions against BuildConfig.VERSION_NAME.
 * Never downloads or executes code; when a newer version is found it provides a verified
 * HTTPS release page URL for the user to open in their browser.
 */
object UpdateChecker {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private val GITHUB_REPO_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    /**
     * Normalizes user input into a validated HTTPS URL, or null if invalid.
     * Supports:
     * - "owner/repo" -> GitHub Releases latest endpoint
     * - "https://github.com/owner/repo" -> GitHub Releases latest endpoint
     * - "https://example.com/version.json" -> direct HTTPS JSON manifest
     */
    fun resolveEndpointUrl(rawSource: String): String? {
        val trimmed = rawSource.trim()
        if (trimmed.isEmpty()) return null

        if (GITHUB_REPO_REGEX.matches(trimmed)) {
            return "https://api.github.com/repos/$trimmed/releases/latest"
        }

        val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return null
        if (!parsed.protocol.equals("https", ignoreCase = true)) return null

        if (parsed.host.equals("github.com", ignoreCase = true)) {
            val segments = parsed.path.trim('/').split('/').filter { it.isNotBlank() }
            if (segments.size >= 2) {
                return "https://api.github.com/repos/${segments[0]}/${segments[1]}/releases/latest"
            }
        }
        return trimmed
    }

    suspend fun checkForUpdate(
        rawSource: String,
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val endpoint = resolveEndpointUrl(rawSource)
            ?: return@withContext UpdateCheckResult.Error(
                "Enter a valid GitHub repo (owner/repo) or an https:// release JSON URL.",
            )

        var conn: HttpURLConnection? = null
        try {
            val isGitHubApi = endpoint.startsWith("https://api.github.com/")
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ApertureRAW/${BuildConfig.VERSION_NAME} (Android)")
                setRequestProperty(
                    "Accept",
                    if (isGitHubApi) "application/vnd.github+json" else "application/json",
                )
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.Error(
                    if (isGitHubApi) "No published releases found for this repository."
                    else "Update endpoint not found (HTTP 404).",
                )
            }
            if (code == 403 || code == 429) {
                return@withContext UpdateCheckResult.Error(
                    "Rate limited by the server (HTTP $code). Please try again shortly.",
                )
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("Server returned HTTP $code.")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (body.length > 512_000) {
                return@withContext UpdateCheckResult.Error("Response was unexpectedly large.")
            }

            val json = JSONObject(body)
            val rawVersion = listOf("tag_name", "versionName", "version", "latest_version", "name")
                .firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() } }
                ?: return@withContext UpdateCheckResult.Error(
                    "No version field found in the release response.",
                )

            val notes = listOf("body", "release_notes", "notes", "changelog")
                .firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() } }
                .orEmpty()
                .take(1_500)

            val releaseUrl = listOf("html_url", "url", "release_url", "download_url")
                .firstNotNullOfOrNull { key ->
                    json.optString(key).takeIf { it.startsWith("https://", ignoreCase = true) }
                }
                ?: endpoint.takeIf { !isGitHubApi }
                ?: rawSource.trim().let {
                    if (GITHUB_REPO_REGEX.matches(it)) "https://github.com/$it/releases"
                    else "https://github.com"
                }

            val now = System.currentTimeMillis()
            val cleanRemote = normalizeVersionLabel(rawVersion)
            val cleanCurrent = normalizeVersionLabel(currentVersion)

            if (isNewerVersion(cleanRemote, cleanCurrent)) {
                UpdateCheckResult.UpdateAvailable(
                    currentVersion = cleanCurrent,
                    latestVersion = cleanRemote,
                    releaseNotes = notes,
                    releaseUrl = releaseUrl,
                    checkedAtMillis = now,
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = cleanCurrent,
                    latestVersion = cleanRemote,
                    checkedAtMillis = now,
                )
            }
        } catch (_: java.net.UnknownHostException) {
            UpdateCheckResult.Error("No internet connection or host could not be reached.")
        } catch (_: java.net.SocketTimeoutException) {
            UpdateCheckResult.Error("Connection timed out while checking for updates.")
        } catch (_: org.json.JSONException) {
            UpdateCheckResult.Error("Update server did not return valid JSON.")
        } catch (e: Exception) {
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Unknown error"
            UpdateCheckResult.Error("Could not check for updates: $detail")
        } finally {
            conn?.disconnect()
        }
    }

    private fun normalizeVersionLabel(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    /**
     * Compares dotted numeric version strings (e.g. "1.2.0" vs "1.0").
     */
    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = extractVersionParts(remote)
        val cParts = extractVersionParts(current)
        if (rParts.isEmpty() || cParts.isEmpty()) {
            return remote.lowercase(Locale.ROOT) != current.lowercase(Locale.ROOT) &&
                remote.isNotBlank()
        }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun extractVersionParts(version: String): List<Int> {
        val core = normalizeVersionLabel(version)
            .substringBefore('-')
            .substringBefore('+')
        return core.split('.')
            .mapNotNull { it.trim().toIntOrNull() }
    }
}
