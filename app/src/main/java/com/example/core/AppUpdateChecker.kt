package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GitHubRepoRef(
    val owner: String,
    val repo: String
) {
    val apiLatestReleaseUrl: String
        get() = "https://api.github.com/repos/$owner/$repo/releases/latest"

    val releasesListUrl: String
        get() = "https://github.com/$owner/$repo/releases"
}

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long?,
    val notes: String,
    val publishedAt: String?
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(
        val currentVersion: String,
        val latestTag: String,
        val releaseUrl: String,
        val checkedAtMs: Long
    ) : AppUpdateState
    data class UpdateAvailable(
        val release: GitHubReleaseInfo,
        val currentVersion: String,
        val checkedAtMs: Long
    ) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

object AppUpdateChecker {
    private val validSegmentRegex = Regex("^[A-Za-z0-9._-]+$")
    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun parseGitHubRepo(customRepoUrl: String, buildConfigUrl: String): GitHubRepoRef? {
        return extractRepoFromUrl(customRepoUrl) ?: extractRepoFromUrl(buildConfigUrl)
    }

    private fun extractRepoFromUrl(raw: String): GitHubRepoRef? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            trimmed.contains("://") || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(trimmed) -> return null
            else -> trimmed
        }

        val hostAndPath = withoutScheme.substringBefore('?').substringBefore('#')
        val host = hostAndPath.substringBefore('/').lowercase()
        if (host != "github.com" && host != "www.github.com") return null

        val path = hostAndPath.substringAfter('/', missingDelimiterValue = "")
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return null

        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (!validSegmentRegex.matches(owner) || !validSegmentRegex.matches(repo)) return null

        return GitHubRepoRef(owner = owner, repo = repo)
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    fun isNewerVersion(candidate: String, current: String): Boolean {
        val candNorm = normalizeVersion(candidate)
        val currNorm = normalizeVersion(current)
        if (candNorm.isEmpty() || currNorm.isEmpty()) return false

        val candCore = candNorm.substringBefore('-').substringBefore('+')
        val currCore = currNorm.substringBefore('-').substringBefore('+')
        val candParts = candCore.split('.').map { it.toIntOrNull() ?: 0 }
        val currParts = currCore.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(candParts.size, currParts.size)
        for (i in 0 until maxLen) {
            val c = candParts.getOrElse(i) { 0 }
            val cur = currParts.getOrElse(i) { 0 }
            if (c != cur) return c > cur
        }
        val candPre = candNorm.substringBefore('+').contains('-')
        val currPre = currNorm.substringBefore('+').contains('-')
        return !candPre && currPre
    }

    fun parseLatestReleaseJson(
        rawJson: String,
        currentVersion: String,
        fallbackReleaseUrl: String,
        checkedAtMs: Long = System.currentTimeMillis()
    ): AppUpdateState {
        return try {
            val obj = JSONObject(rawJson)
            val tagName = obj.optString("tag_name").trim()
            if (tagName.isEmpty()) {
                return AppUpdateState.Error("Ответ GitHub не содержит номера версии (tag_name)")
            }
            val htmlUrl = obj.optString("html_url").trim()
                .takeIf { isSafeHttpUrl(it) } ?: fallbackReleaseUrl
            val body = if (obj.isNull("body")) "" else obj.optString("body").trim()
            val publishedAt = if (obj.isNull("published_at")) null else obj.optString("published_at").trim().ifEmpty { null }

            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize: Long? = null
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").trim()
                    val dl = asset.optString("browser_download_url").trim()
                    if (name.endsWith(".apk", ignoreCase = true) && isSafeHttpUrl(dl)) {
                        apkUrl = dl
                        apkName = name
                        apkSize = if (asset.has("size") && !asset.isNull("size")) asset.optLong("size") else null
                        break
                    }
                }
            }

            val versionName = normalizeVersion(tagName)
            if (isNewerVersion(versionName, currentVersion)) {
                AppUpdateState.UpdateAvailable(
                    release = GitHubReleaseInfo(
                        tagName = tagName,
                        versionName = versionName,
                        releaseUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkName,
                        apkSizeBytes = apkSize,
                        notes = body,
                        publishedAt = publishedAt
                    ),
                    currentVersion = currentVersion,
                    checkedAtMs = checkedAtMs
                )
            } else {
                AppUpdateState.UpToDate(
                    currentVersion = currentVersion,
                    latestTag = tagName,
                    releaseUrl = htmlUrl,
                    checkedAtMs = checkedAtMs
                )
            }
        } catch (e: Exception) {
            AppUpdateState.Error("Не удалось разобрать ответ GitHub: ${e.message ?: "некорректный JSON"}")
        }
    }

    suspend fun checkLatestRelease(
        repoRef: GitHubRepoRef,
        currentVersion: String,
        httpClient: OkHttpClient = defaultClient
    ): AppUpdateState = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(repoRef.apiLatestReleaseUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "V2Failover/$currentVersion")
            .get()
            .build()

        try {
            httpClient.newCall(req).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> parseLatestReleaseJson(
                        rawJson = bodyStr,
                        currentVersion = currentVersion,
                        fallbackReleaseUrl = repoRef.releasesListUrl
                    )
                    response.code == 404 ->
                        AppUpdateState.Error("Релизы не найдены (проверьте URL репозитория ${repoRef.owner}/${repoRef.repo})")
                    response.code == 403 || response.code == 429 ->
                        AppUpdateState.Error("Лимит запросов GitHub API временно исчерпан. Попробуйте позже.")
                    else ->
                        AppUpdateState.Error("Ошибка GitHub API (HTTP ${response.code})")
                }
            }
        } catch (e: Exception) {
            AppUpdateState.Error("Не удалось подключиться к GitHub: ${e.message ?: "нет связи"}")
        }
    }

    fun isSafeHttpUrl(url: String): Boolean {
        return url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
    }

    fun formatBytesMb(bytes: Long?): String? {
        if (bytes == null || bytes <= 0L) return null
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.getDefault(), "%.1f МБ", mb)
    }
}
