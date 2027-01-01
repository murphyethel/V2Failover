package com.example.core

import java.net.URLDecoder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class SubscriptionMetadata(
    val profileTitle: String? = null,
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    val expireAtSec: Long? = null,
    val announce: String? = null,
    val announceUrl: String? = null,
    val supportUrl: String? = null,
    val webPageUrl: String? = null,
    val updateIntervalHours: Int? = null
) {
    val hasAnyInfo: Boolean
        get() = uploadBytes != null ||
            downloadBytes != null ||
            totalBytes != null ||
            expireAtSec != null ||
            !announce.isNullOrBlank() ||
            !announceUrl.isNullOrBlank() ||
            !supportUrl.isNullOrBlank() ||
            !webPageUrl.isNullOrBlank()
}

/**
 * Parses standard VPN subscription metadata from HTTP headers (v2rayNG, Happ, Hiddify, Marzban,
 * Remnawave, 3x-ui) and optional `#key: value` metadata comment lines at the top of the body.
 */
object SubscriptionMetadataParser {

    private val russianMonthsGenitive = arrayOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря"
    )

    private val percentEncodedRegex = Regex("%[0-9A-Fa-f]{2}")

    fun parse(
        headers: Map<String, String?>,
        rawBody: String? = null
    ): SubscriptionMetadata {
        val normalizedHeaders = headers.entries.associate { (k, v) ->
            k.lowercase(Locale.US).trim() to v?.trim()?.takeIf { it.isNotEmpty() }
        }
        val bodyComments = parseBodyComments(rawBody)

        fun pick(vararg keys: String): String? {
            for (k in keys) {
                normalizedHeaders[k]?.let { return it }
            }
            for (k in keys) {
                bodyComments[k]?.let { return it }
            }
            return null
        }

        val profileTitle = decodeHeaderText(pick("profile-title"))
        val userInfo = parseUserInfo(pick("subscription-userinfo"))
        val announce = decodeHeaderText(pick("announce"))
            ?.replace("\r\n", "\n")
            ?.replace('\r', '\n')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val announceUrl = sanitizeActionUrl(pick("announce-url"))
        val supportUrl = sanitizeActionUrl(pick("support-url"))
        val webPageUrl = sanitizeActionUrl(pick("profile-web-page-url"))
        val updateIntervalHours = pick("profile-update-interval")
            ?.toIntOrNull()
            ?.takeIf { it > 0 }

        return SubscriptionMetadata(
            profileTitle = profileTitle,
            uploadBytes = userInfo?.uploadBytes,
            downloadBytes = userInfo?.downloadBytes,
            totalBytes = userInfo?.totalBytes,
            expireAtSec = userInfo?.expireAtSec,
            announce = announce,
            announceUrl = announceUrl,
            supportUrl = supportUrl,
            webPageUrl = webPageUrl,
            updateIntervalHours = updateIntervalHours
        )
    }

    private data class UserInfo(
        val uploadBytes: Long?,
        val downloadBytes: Long?,
        val totalBytes: Long?,
        val expireAtSec: Long?
    )

    private fun parseUserInfo(raw: String?): UserInfo? {
        if (raw.isNullOrBlank()) return null
        var upload: Long? = null
        var download: Long? = null
        var total: Long? = null
        var expire: Long? = null

        for (part in raw.split(';', ',')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq).trim().lowercase(Locale.US)
            val value = part.substring(eq + 1).trim().toLongOrNull() ?: continue
            when (key) {
                "upload" -> upload = value.coerceAtLeast(0L)
                "download" -> download = value.coerceAtLeast(0L)
                "total" -> total = value.coerceAtLeast(0L)
                "expire" -> if (value > 0L) expire = value
            }
        }
        if (upload == null && download == null && total == null && expire == null) return null
        return UserInfo(upload, download, total, expire)
    }

    private fun parseBodyComments(rawBody: String?): Map<String, String> {
        if (rawBody.isNullOrBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        val candidate = if (rawBody.trimStart().startsWith("{") || rawBody.trimStart().startsWith("[")) {
            return emptyMap()
        } else {
            val direct = rawBody
            if (direct.lineSequence().take(10).any { it.trimStart().startsWith("#") }) {
                direct
            } else {
                ShareLinkConverter.decodeBase64Flexible(rawBody) ?: direct
            }
        }

        for (line in candidate.lineSequence().take(30)) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("#")) {
                if (trimmed.isNotEmpty() && !trimmed.startsWith("//")) break
                continue
            }
            val body = trimmed.removePrefix("#").trim()
            val colon = body.indexOf(':')
            if (colon <= 0) continue
            val key = body.substring(0, colon).trim().lowercase(Locale.US)
            val value = body.substring(colon + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty() && !result.containsKey(key)) {
                result[key] = value
            }
        }
        return result
    }

    fun decodeHeaderText(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val decoded = when {
            trimmed.startsWith("base64:", ignoreCase = true) -> {
                val b64 = trimmed.substringAfter(":").trim()
                ShareLinkConverter.decodeBase64Flexible(b64)?.trim() ?: trimmed
            }
            percentEncodedRegex.containsMatchIn(trimmed) -> {
                runCatching {
                    URLDecoder.decode(trimmed.replace("+", "%2B"), Charsets.UTF_8.name())
                }.getOrDefault(trimmed)
            }
            else -> trimmed
        }
        return decoded.takeIf { it.isNotBlank() }
    }

    fun sanitizeActionUrl(raw: String?): String? {
        val decoded = decodeHeaderText(raw)?.trim() ?: return null
        val lower = decoded.lowercase(Locale.US)
        return if (
            lower.startsWith("https://") ||
            lower.startsWith("http://") ||
            lower.startsWith("tg://")
        ) {
            decoded
        } else {
            null
        }
    }

    fun formatBytesCompact(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L).toDouble()
        val symbols = DecimalFormatSymbols(Locale("ru")).apply { decimalSeparator = ',' }
        val df1 = DecimalFormat("0.#", symbols)
        return when {
            safe >= 1024.0 * 1024.0 * 1024.0 * 1024.0 -> "${df1.format(safe / (1024.0 * 1024.0 * 1024.0 * 1024.0))} TB"
            safe >= 1024.0 * 1024.0 * 1024.0 -> "${df1.format(safe / (1024.0 * 1024.0 * 1024.0))} GB"
            safe >= 1024.0 * 1024.0 -> "${df1.format(safe / (1024.0 * 1024.0))} MB"
            safe >= 1024.0 -> "${df1.format(safe / 1024.0)} KB"
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }

    fun formatTrafficLabel(uploadBytes: Long?, downloadBytes: Long?, totalBytes: Long?): String? {
        if (uploadBytes == null && downloadBytes == null && totalBytes == null) return null
        val used = (uploadBytes ?: 0L) + (downloadBytes ?: 0L)
        val usedStr = formatBytesCompact(used)
        return if (totalBytes == null || totalBytes <= 0L) {
            "$usedStr/∞"
        } else {
            "$usedStr / ${formatBytesCompact(totalBytes)}"
        }
    }

    fun formatExpiryDateRu(
        expireAtSec: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = expireAtSec * 1000L
        }
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = russianMonthsGenitive[cal.get(Calendar.MONTH).coerceIn(0, 11)]
        val year = cal.get(Calendar.YEAR)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        return "%d %s %d %02d:%02d".format(Locale.US, day, month, year, hour, min)
    }

    fun formatRemainingShort(expireAtSec: Long, nowMs: Long = System.currentTimeMillis()): String? {
        val diffSec = expireAtSec - (nowMs / 1000L)
        if (diffSec <= 0L) return null
        val days = diffSec / 86_400L
        return if (days >= 1L) "${days} дн." else "${(diffSec / 3_600L).coerceAtLeast(1L)} ч."
    }
}
