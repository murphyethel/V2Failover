package com.example.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

enum class ProbeService(val label: String, val logTag: String) {
    ALL("YT + TG + Gemini", "scan"),
    YOUTUBE("YouTube", "youtube_scan"),
    TELEGRAM("Telegram", "telegram_scan"),
    GEMINI("Gemini", "gemini_scan")
}

data class ProbeConfig(
    val useSocksProxy: Boolean = true,
    val socksHost: String = "127.0.0.1",
    val socksPort: Int = 10808,
    val testVideoId: String = "jNQXAC9IVRw",
    val ytClientName: String = "AUTO",
    val ytClientVersion: String = "",
    val ytApiKey: String = "",
    val minStreamBytes: Int = 65536,
    val rangeBytes: Int = 131071,
    val tgDcEndpoints: List<Pair<String, Int>> = listOf(
        "149.154.167.51" to 443,
        "149.154.167.91" to 443
    ),
    val checkGemini: Boolean = true,
    val requireGemini: Boolean = false,
    val checkAdBlock: Boolean = true,
    val connectTimeoutSec: Long = 4,
    val readTimeoutSec: Long = 6
)

data class DcCheckDetail(
    val label: String,
    val host: String,
    val port: Int,
    val reachable: Boolean,
    val latencyMs: Long,
    val error: String? = null
)

data class YouTubeProbeResult(
    val ok: Boolean,
    val playabilityStatus: String?,
    val downloadedBytes: Int,
    val latencyMs: Long,
    val detail: String
)

data class TelegramProbeResult(
    val ok: Boolean,
    val apiHttpCode: Int?,
    val apiLatencyMs: Long,
    val dcResults: List<DcCheckDetail>,
    val detail: String
)

enum class YouTubeAdStatus(val code: String) {
    NO_ADS_GEO("NO_ADS_GEO"),
    ADBLOCK_DNS("ADBLOCK_DNS"),
    NO_ADS_BOTH("NO_ADS_BOTH"),
    ADS_LIKELY("ADS_LIKELY"),
    UNKNOWN("UNKNOWN");

    val isNoAdsOrBlocked: Boolean
        get() = this == NO_ADS_GEO || this == ADBLOCK_DNS || this == NO_ADS_BOTH

    companion object {
        fun fromCode(code: String?): YouTubeAdStatus? = entries.firstOrNull { it.code == code }
    }
}

data class AdCheckResult(
    val status: YouTubeAdStatus,
    val googleCountryCode: String?,
    val exitCountryCode: String?,
    val adDomainsBlocked: Boolean?,
    val blockedDomainsCount: Int,
    val totalDomainsCount: Int,
    val detail: String
)

data class GeminiProbeResult(
    val ok: Boolean,
    val httpCode: Int?,
    val regionBlocked: Boolean,
    val latencyMs: Long,
    val detail: String,
    val googleCountryCode: String? = null,
    val exitCountryCode: String? = null
)

data class ProbeResult(
    val youtube: YouTubeProbeResult,
    val telegram: TelegramProbeResult,
    val gemini: GeminiProbeResult? = null,
    val adCheck: AdCheckResult? = null,
    val requireGemini: Boolean = false,
    val usedSocks: Boolean,
    val proxyTarget: String,
    val totalLatencyMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val allOk: Boolean
        get() = youtube.ok && telegram.ok && (!requireGemini || gemini?.ok == true)
    val summaryReason: String
        get() = listOfNotNull(
            if (!youtube.ok) youtube.detail else null,
            if (!telegram.ok) telegram.detail else null,
            if (requireGemini && gemini?.ok == false) gemini.detail else null
        ).joinToString("; ")
}

private data class WatchPageContext(
    val apiKey: String?,
    val webClientVersion: String?,
    val visitorData: String?,
    val embeddedPlayerResponse: JSONObject?
)

private data class InnerTubeProfile(
    val clientName: String,
    val clientNameId: String,
    val clientVersion: String,
    val userAgent: String,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val osName: String? = null,
    val osVersion: String? = null,
    val androidSdkVersion: Int? = null,
    val extraOrigin: String? = null
)

class ServiceProbe {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val webUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

    private val apiKeyRegex = Regex(""""INNERTUBE_API_KEY"\s*:\s*"([^"]+)"""")
    private val webVersionRegex = Regex(""""INNERTUBE_CLIENT_VERSION"\s*:\s*"([^"]+)"""")
    private val visitorDataRegex = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""")

    fun hasDeviceInternet(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun checkProxyPortReachable(host: String, port: Int, timeoutMs: Int = 1200): Boolean =
        withContext(Dispatchers.IO) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                    socket.isConnected
                }
            } catch (_: Exception) {
                false
            }
        }

    private fun buildProxyAndClient(config: ProbeConfig, extraCallTimeoutSec: Long = 6): Pair<Proxy, OkHttpClient> {
        val proxy = if (config.useSocksProxy) {
            Proxy(Proxy.Type.SOCKS, InetSocketAddress(config.socksHost, config.socksPort))
        } else {
            Proxy.NO_PROXY
        }
        val client = OkHttpClient.Builder()
            .proxy(proxy)
            .connectTimeout(config.connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(config.connectTimeoutSec, TimeUnit.SECONDS)
            .callTimeout(config.connectTimeoutSec + config.readTimeoutSec + extraCallTimeoutSec, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
        return proxy to client
    }

    suspend fun runProbe(config: ProbeConfig): ProbeResult = coroutineScope {
        val started = System.currentTimeMillis()
        val (proxy, client) = buildProxyAndClient(config, extraCallTimeoutSec = 6)
        val proxyTarget = if (config.useSocksProxy) {
            "${config.socksHost}:${config.socksPort}"
        } else {
            "Прямое соединение"
        }

        val ytJob = async(Dispatchers.IO) { checkYouTubeVideo(client, config) }
        val tgJob = async(Dispatchers.IO) { checkTelegram(client, proxy, config) }
        val geminiJob = if (config.checkGemini) {
            async(Dispatchers.IO) { checkGemini(client) }
        } else {
            null
        }

        val yt = ytJob.await()
        val tg = tgJob.await()
        val gemini = geminiJob?.await()
        val serverReachable = yt.ok || tg.ok || gemini?.ok == true
        val adCheck = if (config.checkAdBlock && serverReachable) {
            checkAdBlocking(
                client = client,
                googleCountryCode = gemini?.googleCountryCode,
                exitCountryCode = gemini?.exitCountryCode,
                serverReachable = true
            )
        } else {
            null
        }
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)

        ProbeResult(
            youtube = yt,
            telegram = tg,
            gemini = gemini,
            adCheck = adCheck,
            requireGemini = config.requireGemini,
            usedSocks = config.useSocksProxy,
            proxyTarget = proxyTarget,
            totalLatencyMs = elapsed
        )
    }

    suspend fun runYouTubeProbe(config: ProbeConfig): YouTubeProbeResult = withContext(Dispatchers.IO) {
        val (_, client) = buildProxyAndClient(config, extraCallTimeoutSec = 6)
        checkYouTubeVideo(client, config)
    }

    suspend fun runTelegramProbe(config: ProbeConfig): TelegramProbeResult = withContext(Dispatchers.IO) {
        val (proxy, client) = buildProxyAndClient(config, extraCallTimeoutSec = 4)
        checkTelegram(client, proxy, config)
    }

    suspend fun runGeminiProbe(config: ProbeConfig): GeminiProbeResult = withContext(Dispatchers.IO) {
        val (_, client) = buildProxyAndClient(config, extraCallTimeoutSec = 4)
        checkGemini(client)
    }

    /** Returns (countryCode, exitIp) fetched via Cloudflare trace through the configured proxy. */
    suspend fun fetchExitInfo(config: ProbeConfig): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val (_, client) = buildProxyAndClient(config, extraCallTimeoutSec = 2)
        fetchExitCountry(client)
    }

    private val aiBlockedCountries = setOf(
        "RU", "BY", "CN", "HK", "MO", "IR", "KP", "SY", "CU"
    )

    // Regions where Google officially suspended YouTube ads / monetization.
    private val noAdsGeoCountries = setOf(
        "RU", "IR", "KP", "SY", "CU"
    )

    private val adProbeUrls = listOf(
        "https://googleads.g.doubleclick.net/pagead/id",
        "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
        "https://adservice.google.com/adsid/integrator.js"
    )

    private val googleGlRegex = Regex(""""INNERTUBE_CONTEXT_GL"\s*:\s*"([A-Z]{2})"""")
    private val googleCountryCodeRegex = Regex(""""countryCode"\s*:\s*"([A-Z]{2})"""")
    private val googleShortGlRegex = Regex(""""GL"\s*:\s*"([A-Z]{2})"""")
    private val googleUrlGlRegex = Regex("""[?&]gl=([A-Za-z]{2})\b""")
    private val googleCctldBlockedRegex = Regex("""^https?://[^/]*\.google\.(ru|by|cn|ir)(?:[:/]|$)""", RegexOption.IGNORE_CASE)
    private val metaRefreshUrlRegex = Regex(
        """<meta[^>]+http-equiv\s*=\s*["']?refresh["']?[^>]+content\s*=\s*["'][^"']*url\s*=\s*([^"'>\s;]+)""",
        RegexOption.IGNORE_CASE
    )
    private val jsRedirectUrlRegex = Regex(
        """(?:window\.location|location\.href|location\.replace|location\.assign)\s*(?:=|\()\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    internal fun checkGemini(client: OkHttpClient): GeminiProbeResult {
        val started = System.currentTimeMillis()
        return try {
            // 1. Real exit-IP country check via Cloudflare trace (tiny ~100 byte request)
            val exitInfo = fetchExitCountry(client)
            val exitCode = exitInfo.first
            if (exitCode != null && exitCode in aiBlockedCountries) {
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                return GeminiProbeResult(
                    ok = false,
                    httpCode = 200,
                    regionBlocked = true,
                    latencyMs = elapsed,
                    detail = "Геоблок AI: выход $exitCode (не поддерживается)",
                    googleCountryCode = null,
                    exitCountryCode = exitCode
                )
            }

            // 2. Google's OWN GeoIP verdict (Cloudflare often says NL/DE for VPN IPs Google reclassified as RU)
            val googleCc = fetchGoogleGeoCountry(client)
            if (googleCc != null && googleCc in aiBlockedCountries) {
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                val cfNote = if (exitCode != null && exitCode != googleCc) " (CF: $exitCode)" else ""
                return GeminiProbeResult(
                    ok = false,
                    httpCode = 200,
                    regionBlocked = true,
                    latencyMs = elapsed,
                    detail = "Геоблок AI: Google видит $googleCc$cfNote",
                    googleCountryCode = googleCc,
                    exitCountryCode = exitCode
                )
            }

            val geoTag = formatGeoTag(googleCc, exitCode)
            val locNote = if (geoTag.isNotEmpty()) " $geoTag" else ""

            val studioBlockMarkers = listOf(
                "available-regions",
                "available_regions",
                "docs/avail",
                "ai.google.dev/gemini-api/docs/available",
                "support.google.com/aistudio",
                "support.google.com/gemini",
                "google.com/sorry"
            )

            // 3. Check Google AI Studio workspace endpoint (triggers /docs/available-regions redirect)
            val studioCheck = checkWebEndpointGeo(
                client = client,
                startUrl = "https://aistudio.google.com/prompts/new_chat",
                serviceName = "AI Studio",
                blockUrlMarkers = studioBlockMarkers,
                allowedHosts = listOf("aistudio.google.com", "accounts.google.com", "consent.google.com")
            )
            if (!studioCheck.ok) {
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                return GeminiProbeResult(
                    ok = false,
                    httpCode = studioCheck.httpCode,
                    regionBlocked = studioCheck.regionBlocked,
                    latencyMs = elapsed,
                    detail = studioCheck.detail + locNote,
                    googleCountryCode = googleCc,
                    exitCountryCode = exitCode
                )
            }

            // 4. Check Gemini exact landing URL (catches "isn’t currently supported in your country" with curly apostrophe!)
            val geminiWebCheck = checkWebEndpointGeo(
                client = client,
                startUrl = "https://gemini.google.com/?hl=en",
                serviceName = "Gemini",
                blockUrlMarkers = listOf(
                    "gemini.google.com/faq",
                    "support.google.com/gemini",
                    "google.com/sorry"
                ),
                allowedHosts = listOf("gemini.google.com", "accounts.google.com", "consent.google.com")
            )
            if (!geminiWebCheck.ok) {
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                return GeminiProbeResult(
                    ok = false,
                    httpCode = geminiWebCheck.httpCode,
                    regionBlocked = geminiWebCheck.regionBlocked,
                    latencyMs = elapsed,
                    detail = geminiWebCheck.detail + locNote,
                    googleCountryCode = googleCc,
                    exitCountryCode = exitCode
                )
            }

            // 5. Secondary API edge geo-check (only treat explicit location-not-supported or 451 as block)
            val apiGeo = checkGoogleAiApiRegion(client)
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            if (apiGeo.regionBlocked) {
                return GeminiProbeResult(
                    ok = false,
                    httpCode = apiGeo.httpCode,
                    regionBlocked = true,
                    latencyMs = elapsed,
                    detail = apiGeo.detail + locNote,
                    googleCountryCode = googleCc,
                    exitCountryCode = exitCode
                )
            }

            GeminiProbeResult(
                ok = true,
                httpCode = geminiWebCheck.httpCode ?: studioCheck.httpCode,
                regionBlocked = false,
                latencyMs = elapsed,
                detail = "OK: Gemini + AI Studio$locNote (${elapsed} мс)",
                googleCountryCode = googleCc,
                exitCountryCode = exitCode
            )
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            GeminiProbeResult(
                ok = false,
                httpCode = null,
                regionBlocked = false,
                latencyMs = elapsed,
                detail = "Gemini/AI Studio err: ${e.javaClass.simpleName}"
            )
        }
    }

    internal suspend fun checkAdBlocking(
        client: OkHttpClient,
        googleCountryCode: String?,
        exitCountryCode: String?,
        serverReachable: Boolean
    ): AdCheckResult = coroutineScope {
        if (!serverReachable) {
            return@coroutineScope classifyAdStatus(
                googleCc = googleCountryCode,
                exitCc = exitCountryCode,
                blockedCount = 0,
                totalCount = 0,
                serverReachable = false
            )
        }
        val adClient = client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        val blockedResults = adProbeUrls.map { url ->
            async(Dispatchers.IO) { isAdDomainBlocked(adClient, url) }
        }.map { it.await() }

        val blockedCount = blockedResults.count { it }
        classifyAdStatus(
            googleCc = googleCountryCode,
            exitCc = exitCountryCode,
            blockedCount = blockedCount,
            totalCount = blockedResults.size,
            serverReachable = true
        )
    }

    private fun isAdDomainBlocked(client: OkHttpClient, url: String): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", webUserAgent)
                .head()
                .build()
            client.newCall(req).execute().use { resp ->
                resp.code == 451
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            true
        }
    }

    internal fun classifyAdStatus(
        googleCc: String?,
        exitCc: String?,
        blockedCount: Int,
        totalCount: Int,
        serverReachable: Boolean
    ): AdCheckResult {
        if (!serverReachable) {
            return AdCheckResult(
                status = YouTubeAdStatus.UNKNOWN,
                googleCountryCode = googleCc,
                exitCountryCode = exitCc,
                adDomainsBlocked = null,
                blockedDomainsCount = 0,
                totalDomainsCount = 0,
                detail = "Сервер недоступен"
            )
        }
        val effectiveCc = googleCc?.uppercase() ?: exitCc?.uppercase()
        val isGeoNoAds = effectiveCc != null && effectiveCc in noAdsGeoCountries
        val dnsBlocked = totalCount > 0 && blockedCount >= 2
        val geoTag = formatGeoTag(googleCc?.uppercase(), exitCc?.uppercase())
        val geoSuffix = if (geoTag.isNotEmpty()) " $geoTag" else ""

        return when {
            isGeoNoAds && dnsBlocked -> AdCheckResult(
                status = YouTubeAdStatus.NO_ADS_BOTH,
                googleCountryCode = googleCc?.uppercase(),
                exitCountryCode = exitCc?.uppercase(),
                adDomainsBlocked = true,
                blockedDomainsCount = blockedCount,
                totalDomainsCount = totalCount,
                detail = "Без рекл. + AdBlock: Google видит $effectiveCc, заблок. $blockedCount/$totalCount дом."
            )
            isGeoNoAds -> {
                val cfNote = if (googleCc != null && exitCc != null && !googleCc.equals(exitCc, ignoreCase = true)) {
                    " (CF: ${exitCc.uppercase()})"
                } else ""
                AdCheckResult(
                    status = YouTubeAdStatus.NO_ADS_GEO,
                    googleCountryCode = googleCc?.uppercase(),
                    exitCountryCode = exitCc?.uppercase(),
                    adDomainsBlocked = false,
                    blockedDomainsCount = blockedCount,
                    totalDomainsCount = totalCount,
                    detail = "Без рекл.: Google видит $effectiveCc$cfNote"
                )
            }
            dnsBlocked -> AdCheckResult(
                status = YouTubeAdStatus.ADBLOCK_DNS,
                googleCountryCode = googleCc?.uppercase(),
                exitCountryCode = exitCc?.uppercase(),
                adDomainsBlocked = true,
                blockedDomainsCount = blockedCount,
                totalDomainsCount = totalCount,
                detail = "AdBlock: заблок. $blockedCount/$totalCount дом.$geoSuffix"
            )
            totalCount > 0 -> AdCheckResult(
                status = YouTubeAdStatus.ADS_LIKELY,
                googleCountryCode = googleCc?.uppercase(),
                exitCountryCode = exitCc?.uppercase(),
                adDomainsBlocked = false,
                blockedDomainsCount = blockedCount,
                totalDomainsCount = totalCount,
                detail = if (blockedCount > 0) {
                    "Реклама возможна ($blockedCount/$totalCount дом. заблок.)$geoSuffix"
                } else {
                    "Реклама возможна$geoSuffix"
                }
            )
            else -> AdCheckResult(
                status = YouTubeAdStatus.UNKNOWN,
                googleCountryCode = googleCc?.uppercase(),
                exitCountryCode = exitCc?.uppercase(),
                adDomainsBlocked = null,
                blockedDomainsCount = blockedCount,
                totalDomainsCount = totalCount,
                detail = "Не определено$geoSuffix"
            )
        }
    }

    private fun formatGeoTag(googleCc: String?, exitCode: String?): String = when {
        googleCc != null && exitCode != null && googleCc != exitCode -> "[$googleCc, CF:$exitCode]"
        googleCc != null -> "[$googleCc]"
        exitCode != null -> "[$exitCode]"
        else -> ""
    }

    /**
     * Reads Google's own GeoIP country code from YouTube HTML (no `gl=` query param!) via
     * `INNERTUBE_CONTEXT_GL` / `GL` / `countryCode`. Stops streaming as soon as a match is found.
     */
    internal fun fetchGoogleGeoCountry(client: OkHttpClient): String? {
        val urls = listOf(
            "https://www.youtube.com/?hl=en",
            "https://www.youtube.com/premium?hl=en"
        )
        val noRedirectClient = client.newBuilder().followRedirects(false).build()
        for (startUrl in urls) {
            val found = fetchGoogleGeoFromUrl(noRedirectClient, startUrl)
            if (found != null) return found
        }
        return null
    }

    private fun fetchGoogleGeoFromUrl(noRedirectClient: OkHttpClient, startUrl: String): String? {
        return try {
            var currentUrl = startUrl
            for (hop in 0..3) {
                extractGoogleGeoFromUrlString(currentUrl)?.let { return it }
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", webUserAgent)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Upgrade-Insecure-Requests", "1")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "none")
                    .header("Cookie", "CONSENT=YES+cb.20240101-01-p0.en+FX+999")
                    .get()
                    .build()

                val step = noRedirectClient.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val location = resp.header("Location")?.trim().orEmpty()
                        if (location.isNotEmpty()) {
                            val resolved = resp.request.url.resolve(location)?.toString() ?: location
                            extractGoogleGeoFromUrlString(resolved)?.let { return@use EitherGeo.Found(it) }
                            return@use EitherGeo.Next(resolved)
                        }
                    }
                    if (!resp.isSuccessful) return@use EitherGeo.None
                    val stream = resp.body?.byteStream() ?: return@use EitherGeo.None
                    val buf = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    val maxBytes = 393_216 // 384 KB cap; ytcfg usually appears within first 64 KB
                    while (total < maxBytes) {
                        val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (read == -1) break
                        out.write(buf, 0, read)
                        total += read
                        val found = extractGoogleGeoFromHtml(out.toString(Charsets.UTF_8.name()))
                        if (found != null) return@use EitherGeo.Found(found)
                    }
                    EitherGeo.None
                }

                when (step) {
                    is EitherGeo.Found -> return step.countryCode
                    is EitherGeo.Next -> currentUrl = step.url
                    is EitherGeo.None -> return null
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractGoogleGeoFromHtml(html: String): String? {
        val raw = googleGlRegex.find(html)?.groupValues?.getOrNull(1)
            ?: googleCountryCodeRegex.find(html)?.groupValues?.getOrNull(1)
            ?: googleShortGlRegex.find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val cc = raw.uppercase()
        return if (cc == "ZZ" || cc == "XX") null else cc
    }

    internal fun extractGoogleGeoFromUrlString(url: String): String? {
        googleUrlGlRegex.find(url)?.groupValues?.getOrNull(1)?.uppercase()?.let { cc ->
            if (cc != "ZZ" && cc != "XX") return cc
        }
        googleCctldBlockedRegex.find(url)?.groupValues?.getOrNull(1)?.uppercase()?.let { return it }
        return null
    }

    private sealed interface EitherGeo {
        data class Found(val countryCode: String) : EitherGeo
        data class Next(val url: String) : EitherGeo
        data object None : EitherGeo
    }

    private fun fetchExitCountry(client: OkHttpClient): Pair<String?, String?> {
        return try {
            val req = Request.Builder()
                .url("https://www.cloudflare.com/cdn-cgi/trace")
                .header("User-Agent", webUserAgent)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null to null
                val text = readTextUpTo(resp.body?.byteStream(), maxBytes = 4096)
                var loc: String? = null
                var ip: String? = null
                for (line in text.lineSequence()) {
                    when {
                        line.startsWith("loc=") -> loc = line.removePrefix("loc=").trim().uppercase().ifBlank { null }
                        line.startsWith("ip=") -> ip = line.removePrefix("ip=").trim().ifBlank { null }
                    }
                }
                loc to ip
            }
        } catch (_: Exception) {
            null to null
        }
    }

    internal fun checkGoogleAiApiRegion(client: OkHttpClient): GeminiProbeResult {
        val started = System.currentTimeMillis()
        return try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models")
                .header("User-Agent", webUserAgent)
                .header("Accept", "application/json")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                val code = resp.code
                val bodyLower = normalizeForGeoMatch(readTextUpTo(resp.body?.byteStream(), maxBytes = 16_384))

                if (bodyLower.contains("location is not supported") ||
                    bodyLower.contains("region is not supported") ||
                    bodyLower.contains("unsupported location") ||
                    (bodyLower.contains("failed_precondition") && bodyLower.contains("location")) ||
                    code == 451
                ) {
                    return GeminiProbeResult(
                        ok = false,
                        httpCode = code,
                        regionBlocked = true,
                        latencyMs = elapsed,
                        detail = "Геоблок AI Studio / API (регион не поддерживается)"
                    )
                }

                GeminiProbeResult(
                    ok = code in listOf(200, 400, 401, 403),
                    httpCode = code,
                    regionBlocked = false,
                    latencyMs = elapsed,
                    detail = "API HTTP $code"
                )
            }
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            GeminiProbeResult(
                ok = false,
                httpCode = null,
                regionBlocked = false,
                latencyMs = elapsed,
                detail = "AI API err: ${e.javaClass.simpleName}"
            )
        }
    }

    /**
     * Follows HTTP redirects manually (up to 6 hops) so EVERY Location header is inspected for
     * geo-block URLs like `aistudio.google.com/docs/available-regions`, then reads up to 1 MB
     * of the final HTML with curly-apostrophe & HTML-entity normalization.
     */
    internal fun checkWebEndpointGeo(
        client: OkHttpClient,
        startUrl: String,
        serviceName: String,
        blockUrlMarkers: List<String>,
        allowedHosts: List<String>
    ): GeminiProbeResult {
        val started = System.currentTimeMillis()
        val noRedirectClient = client.newBuilder().followRedirects(false).build()
        return try {
            var currentUrl = startUrl
            for (hop in 0..6) {
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", webUserAgent)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Upgrade-Insecure-Requests", "1")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "none")
                    .header("Sec-Fetch-User", "?1")
                    .header("Cookie", "CONSENT=YES+cb.20240101-01-p0.en+FX+999")
                    .get()
                    .build()

                val stepResult = noRedirectClient.newCall(req).execute().use { resp ->
                    val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                    val code = resp.code
                    val reqUrlStr = resp.request.url.toString()
                    val reqUrlLower = decodeUrlSafeLower(reqUrlStr)

                    if (blockUrlMarkers.any { reqUrlLower.contains(it) }) {
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = true,
                                latencyMs = elapsed,
                                detail = formatUrlBlockReason(serviceName, reqUrlLower)
                            )
                        )
                    }

                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val location = resp.header("Location")?.trim().orEmpty()
                        if (location.isNotEmpty()) {
                            val resolved = resp.request.url.resolve(location)?.toString() ?: location
                            val resolvedLower = decodeUrlSafeLower(resolved)
                            if (blockUrlMarkers.any { resolvedLower.contains(it) }) {
                                return@use Either.Done(
                                    GeminiProbeResult(
                                        ok = false,
                                        httpCode = code,
                                        regionBlocked = true,
                                        latencyMs = elapsed,
                                        detail = formatUrlBlockReason(serviceName, resolvedLower)
                                    )
                                )
                            }
                            extractGoogleGeoFromUrlString(resolved)?.takeIf { it in aiBlockedCountries }?.let { cc ->
                                return@use Either.Done(
                                    GeminiProbeResult(
                                        ok = false,
                                        httpCode = code,
                                        regionBlocked = true,
                                        latencyMs = elapsed,
                                        detail = "$serviceName: геоблок (Google видит $cc)"
                                    )
                                )
                            }
                            return@use Either.Next(resolved)
                        }
                    }

                    if (code == 403 || code == 451) {
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = true,
                                latencyMs = elapsed,
                                detail = "$serviceName: блокировка HTTP $code"
                            )
                        )
                    }

                    if (code !in 200..399) {
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = false,
                                latencyMs = elapsed,
                                detail = "$serviceName HTTP $code"
                            )
                        )
                    }

                    // Read up to 1 MB so landing text near the bottom of Gemini/AI Studio HTML is always scanned
                    val rawBody = readTextUpTo(resp.body?.byteStream(), maxBytes = 1_048_576)

                    // Catch client-side <meta http-equiv="refresh"> and JS location redirects to blocked URLs
                    findBlockedClientRedirect(rawBody, blockUrlMarkers)?.let { targetLower ->
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = true,
                                latencyMs = elapsed,
                                detail = formatUrlBlockReason(serviceName, targetLower)
                            )
                        )
                    }

                    val normalizedBody = normalizeForGeoMatch(rawBody)

                    val blockedMarkers = listOf(
                        "isn't currently supported in your country",
                        "not currently supported in your country",
                        "isn't currently supported",
                        "not currently available in your country",
                        "not available in your country",
                        "not available in your region",
                        "not available in this region",
                        "isn't available in your country",
                        "isn't available in your region",
                        "available regions for google ai studio",
                        "your region may not be supported",
                        "unsupported region",
                        "location_not_supported",
                        "unsupported_location",
                        "не поддерживается в вашей стране",
                        "недоступен в вашей стране",
                        "недоступно в вашем регионе",
                        "не доступно в вашем регионе",
                        "регион не поддерживается"
                    )
                    if (blockedMarkers.any { normalizedBody.contains(it) }) {
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = true,
                                latencyMs = elapsed,
                                detail = "$serviceName: недоступно в регионе сервера"
                            )
                        )
                    }

                    if (allowedHosts.none { reqUrlLower.contains(it) }) {
                        return@use Either.Done(
                            GeminiProbeResult(
                                ok = false,
                                httpCode = code,
                                regionBlocked = true,
                                latencyMs = elapsed,
                                detail = "$serviceName: неожиданный редирект"
                            )
                        )
                    }

                    Either.Done(
                        GeminiProbeResult(
                            ok = true,
                            httpCode = code,
                            regionBlocked = false,
                            latencyMs = elapsed,
                            detail = "$serviceName OK"
                        )
                    )
                }

                when (stepResult) {
                    is Either.Done -> return stepResult.value
                    is Either.Next -> currentUrl = stepResult.url
                }
            }

            GeminiProbeResult(
                ok = false,
                httpCode = null,
                regionBlocked = false,
                latencyMs = System.currentTimeMillis() - started,
                detail = "$serviceName: слишком много редиректов"
            )
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            GeminiProbeResult(
                ok = false,
                httpCode = null,
                regionBlocked = false,
                latencyMs = elapsed,
                detail = "$serviceName err: ${e.javaClass.simpleName}"
            )
        }
    }

    private sealed interface Either {
        data class Done(val value: GeminiProbeResult) : Either
        data class Next(val url: String) : Either
    }

    private fun formatUrlBlockReason(serviceName: String, urlLower: String): String = when {
        urlLower.contains("/sorry") -> "$serviceName: captcha Google (/sorry)"
        urlLower.contains("avail") -> "$serviceName: геоблок (available-regions)"
        else -> "$serviceName: геоблок (FAQ)"
    }

    private fun decodeUrlSafeLower(url: String): String {
        val decoded = runCatching { java.net.URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
        return decoded.lowercase()
    }

    internal fun findBlockedClientRedirect(html: String, blockUrlMarkers: List<String>): String? {
        metaRefreshUrlRegex.findAll(html).forEach { m ->
            val targetLower = decodeUrlSafeLower(m.groupValues[1])
            if (blockUrlMarkers.any { targetLower.contains(it) }) return targetLower
        }
        jsRedirectUrlRegex.findAll(html).forEach { m ->
            val targetLower = decodeUrlSafeLower(m.groupValues[1])
            if (blockUrlMarkers.any { targetLower.contains(it) }) return targetLower
        }
        return null
    }

    internal fun normalizeForGeoMatch(raw: String): String {
        return raw
            .replace("\\u2019", "'")
            .replace("\\u2018", "'")
            .replace("\\u0027", "'")
            .replace("&rsquo;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&#8217;", "'")
            .replace("\u2019", "'")
            .replace("\u2018", "'")
            .replace("\u00a0", " ")
            .lowercase()
    }

    private fun readTextUpTo(stream: java.io.InputStream?, maxBytes: Int): String {
        if (stream == null) return ""
        val buf = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read == -1) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun checkYouTubeVideo(client: OkHttpClient, config: ProbeConfig): YouTubeProbeResult {
        val started = System.currentTimeMillis()
        val videoId = config.testVideoId.trim().ifBlank { "jNQXAC9IVRw" }

        // 1. Fetch live YouTube watch page to grab current clientVersion, apiKey, visitorData,
        //    and embedded ytInitialPlayerResponse (eliminates stale clientVersion HTTP 400 errors).
        val watchCtx = try {
            fetchWatchPageContext(client, videoId)
        } catch (e: GoogleCaptchaException) {
            val elapsed = System.currentTimeMillis() - started
            return YouTubeProbeResult(
                ok = false,
                playabilityStatus = "CAPTCHA",
                downloadedBytes = 0,
                latencyMs = elapsed,
                detail = e.message ?: "captcha Google (/sorry)"
            )
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            return YouTubeProbeResult(
                ok = false,
                playabilityStatus = null,
                downloadedBytes = 0,
                latencyMs = elapsed,
                detail = "watch err: ${e.javaClass.simpleName}"
            )
        }

        // First try verifying streamingData directly from the watch page if available
        watchCtx.embeddedPlayerResponse?.let { playerJson ->
            verifyStreamingFromPlayerResponse(
                client = client,
                playerJson = playerJson,
                userAgent = webUserAgent,
                config = config,
                startedMs = started,
                sourceLabel = "WEB"
            )?.let { return it }
        }

        // 2. Fallback through multiple InnerTube player clients with matching headers
        val effectiveApiKey = config.ytApiKey.trim().ifBlank { watchCtx.apiKey.orEmpty() }
        val profiles = buildClientProfiles(config, watchCtx.webClientVersion)
        val errors = mutableListOf<String>()
        var loginRequiredCount = 0
        var botCheckCount = 0

        for (profile in profiles) {
            val outcome = queryInnerTubePlayer(
                client = client,
                videoId = videoId,
                profile = profile,
                apiKey = effectiveApiKey,
                visitorData = watchCtx.visitorData
            )
            val playerJson = outcome.first
            if (playerJson == null) {
                errors.add("${profile.clientName}=${outcome.second ?: "err"}")
                continue
            }

            val verified = verifyStreamingFromPlayerResponse(
                client = client,
                playerJson = playerJson,
                userAgent = profile.userAgent,
                config = config,
                startedMs = started,
                sourceLabel = profile.clientName
            )
            if (verified != null) return verified

            val playability = playerJson.optJSONObject("playabilityStatus")
            val st = playability?.optString("status")?.ifBlank { null }
            val reasonLower = playability?.optString("reason").orEmpty().lowercase()
            if (st == "LOGIN_REQUIRED") {
                loginRequiredCount++
                if (reasonLower.contains("not a bot") || reasonLower.contains("confirm you") || reasonLower.contains("робот") || reasonLower.contains("bot")) {
                    botCheckCount++
                }
            }
            errors.add("${profile.clientName}:${st ?: "no_stream"}")
        }

        val elapsed = System.currentTimeMillis() - started
        val isAllLoginRequired = loginRequiredCount > 0 && loginRequiredCount == profiles.size
        val summary = formatYouTubeFailure(errors, botCheckCount, isAllLoginRequired)
        val statusOut = if (loginRequiredCount > 0) "LOGIN_REQUIRED" else null
        return YouTubeProbeResult(
            ok = false,
            playabilityStatus = statusOut,
            downloadedBytes = 0,
            latencyMs = elapsed,
            detail = summary
        )
    }

    internal fun formatYouTubeFailure(
        errors: List<String>,
        botCheckCount: Int,
        allLoginRequired: Boolean
    ): String {
        val clientsSummary = errors.take(3).joinToString(", ").ifBlank { "нет ответа" }
        return when {
            botCheckCount > 0 -> "антибот Google (IP требует «не робот»): $clientsSummary"
            allLoginRequired -> "Google требует вход (LOGIN_REQUIRED, грязный IP)"
            else -> clientsSummary
        }
    }

    private class GoogleCaptchaException(message: String) : IllegalStateException(message)

    private fun fetchWatchPageContext(client: OkHttpClient, videoId: String): WatchPageContext {
        val req = Request.Builder()
            .url("https://www.youtube.com/watch?v=$videoId&hl=en&gl=US&bpctr=9999999999&has_verified=1")
            .header("User-Agent", webUserAgent)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Cookie", "CONSENT=YES+cb.20240101-01-p0.en+FX+999")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            val finalUrlLower = resp.request.url.toString().lowercase()
            if (finalUrlLower.contains("/sorry")) {
                throw GoogleCaptchaException("captcha Google (/sorry)")
            }
            if (resp.code == 429) {
                throw GoogleCaptchaException("лимит запросов Google (HTTP 429 / captcha)")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val html = resp.body?.string().orEmpty()
            val apiKey = apiKeyRegex.find(html)?.groupValues?.getOrNull(1)
            val webVersion = webVersionRegex.find(html)?.groupValues?.getOrNull(1)
            val visitorData = visitorDataRegex.find(html)?.groupValues?.getOrNull(1)
            val playerJson = extractInitialPlayerResponse(html)
            WatchPageContext(
                apiKey = apiKey,
                webClientVersion = webVersion,
                visitorData = visitorData,
                embeddedPlayerResponse = playerJson
            )
        }
    }

    internal fun extractInitialPlayerResponse(html: String): JSONObject? {
        val markers = listOf(
            "var ytInitialPlayerResponse = ",
            "ytInitialPlayerResponse = ",
            "window[\"ytInitialPlayerResponse\"] = "
        )
        for (marker in markers) {
            val idx = html.indexOf(marker)
            if (idx == -1) continue
            val jsonStart = html.indexOf('{', idx + marker.length)
            if (jsonStart == -1) continue
            val raw = sliceBalancedJsonObject(html, jsonStart) ?: continue
            try {
                return JSONObject(raw)
            } catch (_: Exception) {
                // try next marker
            }
        }
        return null
    }

    private fun sliceBalancedJsonObject(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        val limit = minOf(text.length, start + 600_000)
        for (i in start until limit) {
            val c = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun buildClientProfiles(
        config: ProbeConfig,
        scrapedWebVersion: String?
    ): List<InnerTubeProfile> {
        val list = mutableListOf<InnerTubeProfile>()
        val freshWeb = scrapedWebVersion?.takeIf { it.startsWith("2.") } ?: "2.20261201.01.00"

        // Custom user profile (skip deprecated IOS 19.45.4 that triggers HTTP 400)
        val userName = config.ytClientName.trim().uppercase()
        val userVersion = config.ytClientVersion.trim()
        val isLegacyBadIos = userName == "IOS" && userVersion == "19.45.4"
        if (userName.isNotBlank() && userName != "AUTO" && userVersion.isNotBlank() && !isLegacyBadIos) {
            val id = when (userName) {
                "WEB" -> "1"
                "MWEB" -> "2"
                "ANDROID" -> "3"
                "IOS" -> "5"
                "ANDROID_VR" -> "28"
                "WEB_EMBEDDED_PLAYER" -> "56"
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> "85"
                else -> "1"
            }
            val ua = if (userName == "IOS") "com.google.ios.youtube/$userVersion (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)" else webUserAgent
            list.add(InnerTubeProfile(userName, id, userVersion, ua))
        }

        // Dynamic WEB client matching freshly scraped version
        list.add(
            InnerTubeProfile(
                clientName = "WEB",
                clientNameId = "1",
                clientVersion = freshWeb,
                userAgent = webUserAgent,
                extraOrigin = "https://www.youtube.com"
            )
        )

        // ANDROID_VR often returns direct unencrypted progressive/adaptive googlevideo.com URLs
        list.add(
            InnerTubeProfile(
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.62.27",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32
            )
        )

        // Modern iOS profile
        list.add(
            InnerTubeProfile(
                clientName = "IOS",
                clientNameId = "5",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            )
        )

        // Embedded TV player fallback
        list.add(
            InnerTubeProfile(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientNameId = "85",
                clientVersion = "2.0",
                userAgent = webUserAgent,
                extraOrigin = "https://www.youtube.com"
            )
        )

        return list.distinctBy { "${it.clientName}:${it.clientVersion}" }
    }

    private fun queryInnerTubePlayer(
        client: OkHttpClient,
        videoId: String,
        profile: InnerTubeProfile,
        apiKey: String,
        visitorData: String?
    ): Pair<JSONObject?, String?> {
        return try {
            val query = buildString {
                append("?prettyPrint=false")
                if (apiKey.isNotBlank()) append("&key=").append(apiKey)
            }
            val clientObj = JSONObject().apply {
                put("clientName", profile.clientName)
                put("clientVersion", profile.clientVersion)
                put("hl", "en")
                put("gl", "US")
                profile.deviceMake?.let { put("deviceMake", it) }
                profile.deviceModel?.let { put("deviceModel", it) }
                profile.osName?.let { put("osName", it) }
                profile.osVersion?.let { put("osVersion", it) }
                profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                visitorData?.let { put("visitorData", it) }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().put("client", clientObj))
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }.toString()

            val builder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player$query")
                .header("User-Agent", profile.userAgent)
                .header("X-YouTube-Client-Name", profile.clientNameId)
                .header("X-YouTube-Client-Version", profile.clientVersion)
                .header("Accept", "application/json")
                .post(payload.toRequestBody(jsonMedia))
            visitorData?.let { builder.header("X-Goog-Visitor-Id", it) }
            profile.extraOrigin?.let {
                builder.header("Origin", it)
                builder.header("Referer", "$it/watch?v=$videoId")
            }

            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return null to "HTTP ${resp.code}"
                }
                val body = resp.body?.string().orEmpty()
                JSONObject(body) to null
            }
        } catch (e: Exception) {
            null to e.javaClass.simpleName
        }
    }

    private fun verifyStreamingFromPlayerResponse(
        client: OkHttpClient,
        playerJson: JSONObject,
        userAgent: String,
        config: ProbeConfig,
        startedMs: Long,
        sourceLabel: String
    ): YouTubeProbeResult? {
        val status = playerJson.optJSONObject("playabilityStatus")?.optString("status")
        if (status != "OK") return null
        val streamingData = playerJson.optJSONObject("streamingData") ?: return null

        // Mode A: Direct unencrypted googlevideo.com stream URL (range download ≥ minStreamBytes)
        val directUrl = extractDirectStreamUrl(streamingData)
        if (!directUrl.isNullOrBlank()) {
            val result = tryDownloadStreamChunk(client, directUrl, userAgent, config, startedMs, sourceLabel)
            if (result != null && result.ok) return result
        }

        // Mode B: HLS manifest on manifest.googlevideo.com -> real segment download
        val hlsUrl = streamingData.optString("hlsManifestUrl").ifBlank { null }
        if (hlsUrl != null) {
            val hlsResult = tryVerifyHlsManifest(client, hlsUrl, userAgent, config, startedMs, sourceLabel)
            if (hlsResult != null && hlsResult.ok) return hlsResult
        }

        // Mode C: When YouTube returns OK + streamingData using signatureCipher / SABR only,
        //         verify real TLS/HTTP reachability to the exact googlevideo.com edge host.
        val cdnOrigin = extractGoogleVideoOrigin(streamingData)
        if (cdnOrigin != null) {
            val cdnOk = tryCheckGoogleVideoHost(client, cdnOrigin, userAgent)
            val elapsed = System.currentTimeMillis() - startedMs
            if (cdnOk) {
                return YouTubeProbeResult(
                    ok = true,
                    playabilityStatus = status,
                    downloadedBytes = 0,
                    latencyMs = elapsed,
                    detail = "OK ($sourceLabel + CDN за ${elapsed} мс)"
                )
            }
        }

        return null
    }

    private fun tryDownloadStreamChunk(
        client: OkHttpClient,
        streamUrl: String,
        userAgent: String,
        config: ProbeConfig,
        startedMs: Long,
        sourceLabel: String
    ): YouTubeProbeResult? {
        return try {
            val rangeReq = Request.Builder()
                .url(streamUrl)
                .header("Range", "bytes=0-${config.rangeBytes}")
                .header("User-Agent", userAgent)
                .get()
                .build()
            client.newCall(rangeReq).execute().use { resp ->
                if (resp.code != 200 && resp.code != 206) return null
                val stream = resp.body?.byteStream() ?: return null
                val buf = ByteArray(8192)
                var total = 0
                while (total < config.minStreamBytes) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    total += read
                }
                val elapsed = System.currentTimeMillis() - startedMs
                if (total >= config.minStreamBytes) {
                    YouTubeProbeResult(
                        ok = true,
                        playabilityStatus = "OK",
                        downloadedBytes = total,
                        latencyMs = elapsed,
                        detail = "OK ($sourceLabel: ${total / 1024} КБ за ${elapsed} мс)"
                    )
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryVerifyHlsManifest(
        client: OkHttpClient,
        manifestUrl: String,
        userAgent: String,
        config: ProbeConfig,
        startedMs: Long,
        sourceLabel: String
    ): YouTubeProbeResult? {
        return try {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", userAgent)
                .get()
                .build()
            val firstMediaUrl = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body?.string().orEmpty()
                text.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("https://") }
            } ?: return null

            val segTarget = if (firstMediaUrl.contains(".m3u8")) {
                val subReq = Request.Builder()
                    .url(firstMediaUrl)
                    .header("User-Agent", userAgent)
                    .get()
                    .build()
                client.newCall(subReq).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    resp.body?.string().orEmpty()
                        .lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.startsWith("https://") }
                } ?: return null
            } else {
                firstMediaUrl
            }

            val segReq = Request.Builder()
                .url(segTarget)
                .header("User-Agent", userAgent)
                .get()
                .build()
            client.newCall(segReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ins = resp.body?.byteStream() ?: return null
                val buf = ByteArray(8192)
                var total = 0
                while (total < config.minStreamBytes) {
                    val read = ins.read(buf)
                    if (read == -1) break
                    total += read
                }
                val elapsed = System.currentTimeMillis() - startedMs
                if (total >= 8192) {
                    YouTubeProbeResult(
                        ok = true,
                        playabilityStatus = "OK",
                        downloadedBytes = total,
                        latencyMs = elapsed,
                        detail = "OK ($sourceLabel HLS: ${total / 1024} КБ за ${elapsed} мс)"
                    )
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryCheckGoogleVideoHost(
        client: OkHttpClient,
        cdnOriginUrl: String,
        userAgent: String
    ): Boolean {
        return try {
            val req = Request.Builder()
                .url(cdnOriginUrl)
                .header("User-Agent", userAgent)
                .head()
                .build()
            client.newCall(req).execute().use { resp ->
                resp.code in 200..499
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun extractDirectStreamUrl(streamingData: JSONObject): String? {
        for (arrName in listOf("formats", "adaptiveFormats")) {
            val arr = streamingData.optJSONArray(arrName) ?: continue
            for (i in 0 until arr.length()) {
                val url = arr.optJSONObject(i)?.optString("url")
                if (!url.isNullOrBlank()) return url
            }
        }
        return null
    }

    internal fun extractGoogleVideoOrigin(streamingData: JSONObject): String? {
        val abr = streamingData.optString("serverAbrStreamingUrl").ifBlank { null }
        if (abr != null) {
            extractOrigin(abr)?.let { return it }
        }
        for (arrName in listOf("formats", "adaptiveFormats")) {
            val arr = streamingData.optJSONArray(arrName) ?: continue
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val plainUrl = obj.optString("url").ifBlank { null }
                if (plainUrl != null) extractOrigin(plainUrl)?.let { return it }
                val cipher = obj.optString("signatureCipher")
                    .ifBlank { obj.optString("cipher") }
                    .ifBlank { null }
                if (cipher != null) {
                    val encodedUrl = cipher.split("&")
                        .firstOrNull { it.startsWith("url=") }
                        ?.removePrefix("url=")
                    if (!encodedUrl.isNullOrBlank()) {
                        val decoded = runCatching { URLDecoder.decode(encodedUrl, "UTF-8") }.getOrNull()
                        if (decoded != null) extractOrigin(decoded)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    private fun extractOrigin(fullUrl: String): String? {
        val match = Regex("""^(https://[^/]+\.googlevideo\.com)""").find(fullUrl)
        return match?.groupValues?.getOrNull(1)
    }

    private fun checkTelegram(
        client: OkHttpClient,
        proxy: Proxy,
        config: ProbeConfig
    ): TelegramProbeResult {
        val apiStart = System.currentTimeMillis()
        var apiCode: Int? = null
        var apiErr: String? = null
        val apiOk = try {
            val req = Request.Builder()
                .url("https://api.telegram.org/")
                .head()
                .build()
            client.newCall(req).execute().use { resp ->
                apiCode = resp.code
                resp.code in 200..499
            }
        } catch (e: Exception) {
            apiErr = e.javaClass.simpleName
            false
        }
        val apiLatency = System.currentTimeMillis() - apiStart

        val dcLabels = listOf("DC2 AMS", "DC4 AMS", "DC3 MIA", "DC5 SGP")
        val dcDetails = config.tgDcEndpoints.mapIndexed { idx, (ip, port) ->
            val label = dcLabels.getOrElse(idx) { "DC ${idx + 1}" }
            val start = System.currentTimeMillis()
            try {
                Socket(proxy).use { socket ->
                    val timeoutMs = (config.connectTimeoutSec * 1000L).toInt().coerceIn(2000, 5000)
                    socket.soTimeout = timeoutMs
                    socket.connect(InetSocketAddress(ip, port), timeoutMs)
                    val ok = socket.isConnected
                    DcCheckDetail(
                        label = label,
                        host = ip,
                        port = port,
                        reachable = ok,
                        latencyMs = System.currentTimeMillis() - start
                    )
                }
            } catch (e: Exception) {
                DcCheckDetail(
                    label = label,
                    host = ip,
                    port = port,
                    reachable = false,
                    latencyMs = System.currentTimeMillis() - start,
                    error = e.javaClass.simpleName
                )
            }
        }

        val anyDcOk = dcDetails.any { it.reachable }
        val overallOk = apiOk && anyDcOk
        val detail = when {
            overallOk -> {
                val okCount = dcDetails.count { it.reachable }
                "API $apiCode, DC $okCount/${dcDetails.size} OK (${apiLatency} мс)"
            }
            !apiOk && !anyDcOk -> "TG api (${apiErr ?: apiCode}) и DC недоступны"
            !apiOk -> "TG api недоступен (${apiErr ?: "HTTP $apiCode"})"
            else -> "TG api OK, но DC недоступны"
        }

        return TelegramProbeResult(
            ok = overallOk,
            apiHttpCode = apiCode,
            apiLatencyMs = apiLatency,
            dcResults = dcDetails,
            detail = detail
        )
    }
}
