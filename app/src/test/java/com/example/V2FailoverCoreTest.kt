package com.example

import android.util.Base64
import com.example.core.CountryExtractor
import com.example.core.CustomConfigPatcher
import com.example.core.FailoverEngine
import com.example.core.GeminiProbeResult
import com.example.core.MultiOutboundBuilder
import com.example.core.ProbeResult
import com.example.core.SampleConfigProvider
import com.example.core.ServerArchiveManager
import com.example.core.ServiceProbe
import com.example.core.ShareLinkConverter
import com.example.core.SubscriptionParser
import com.example.core.TelegramProbeResult
import com.example.core.XrayCoreEngine
import com.example.core.YouTubeAdStatus
import com.example.core.YouTubeProbeResult
import com.example.data.db.CustomServerEntity
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V2FailoverCoreTest {

    // --- 1. ShareLinkConverter & SubscriptionParser ---

    @Test
    fun `parses sample custom Xray JSON with BOM and inspects metadata`() {
        val withBom = "\uFEFF\u200B" + SampleConfigProvider.userExampleJson
        val parsed = SubscriptionParser.parse(withBom)
        assertEquals(1, parsed.size)
        val server = parsed.first()
        assertEquals("US", server.meta.countryCode)
        assertEquals("vless", server.inspection.protocol)
        assertEquals("xhttp", server.inspection.network)
        assertEquals("packet-up", server.inspection.networkMode)
        assertTrue(server.inspection.hasFragment)
        assertEquals(10808, server.inspection.socksEndpoint.port)
        assertEquals(2, server.inspection.emptyIpEntriesCount)
    }

    @Test
    fun `parses wrapper JSON object with configs array and ignores broken item`() {
        val broken = JSONObject().put("foo", "bar")
        val valid = JSONObject(SampleConfigProvider.userExampleJson)
        val wrapper = JSONObject().put("configs", JSONArray().put(broken).put(valid))
        val parsed = SubscriptionParser.parse(wrapper.toString())
        assertEquals(1, parsed.size)
        assertEquals("US", parsed.first().meta.countryCode)
    }

    @Test
    fun `parses concatenated multi-line JSON objects`() {
        val s1 = JSONObject(SampleConfigProvider.userExampleJson).put("remarks", "🇩🇪 Germany #1")
        val s2 = JSONObject(SampleConfigProvider.userExampleJson).put("remarks", "🇳🇱 Netherlands #2")
        val combined = "${s1.toString(2)}\n\n${s2.toString(2)}"
        val parsed = SubscriptionParser.parse(combined)
        assertEquals(2, parsed.size)
        assertEquals("DE", parsed[0].meta.countryCode)
        assertEquals("NL", parsed[1].meta.countryCode)
    }

    @Test
    fun `converts vless vmess trojan and shadowsocks share links`() {
        val vless = "vless://11111111-1111-1111-1111-111111111111@edge.example.com:443?type=ws&security=tls&sni=edge.example.com&path=%2Fws#%F0%9F%87%B3%F0%9F%87%B1%20NL-WS"
        val vmessPayload = JSONObject().apply {
            put("v", "2")
            put("ps", "DE-VMess")
            put("add", "de.example.com")
            put("port", "8443")
            put("id", "22222222-2222-2222-2222-222222222222")
            put("aid", "0")
            put("net", "grpc")
            put("tls", "tls")
            put("path", "grpcSvc")
        }.toString()
        val vmessB64 = Base64.encodeToString(vmessPayload.toByteArray(), Base64.NO_WRAP or Base64.NO_PADDING)
        val vmess = "vmess://$vmessB64"
        val trojan = "trojan://secretpass@fi.example.com:443?security=reality&pbk=PUBKEY&sid=abcd#Finland"
        val ssUser = Base64.encodeToString("aes-256-gcm:pw123".toByteArray(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val ss = "ss://$ssUser@se.example.com:8388#Sweden"

        val multiText = listOf(vless, vmess, trojan, ss).joinToString("\n")
        val doubleB64 = Base64.encodeToString(
            Base64.encodeToString(multiText.toByteArray(), Base64.NO_WRAP).toByteArray(),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )

        val parsed = SubscriptionParser.parse(doubleB64, fallbackSocksPort = 10818)
        assertEquals(4, parsed.size)
        assertEquals("vless", parsed[0].inspection.protocol)
        assertEquals("ws", parsed[0].inspection.network)
        assertEquals("NL", parsed[0].meta.countryCode)
        assertEquals("vmess", parsed[1].inspection.protocol)
        assertEquals("grpc", parsed[1].inspection.network)
        assertEquals("DE", parsed[1].meta.countryCode)
        assertEquals("trojan", parsed[2].inspection.protocol)
        assertEquals("reality", parsed[2].inspection.security)
        assertEquals("FI", parsed[2].meta.countryCode)
        assertEquals("shadowsocks", parsed[3].inspection.protocol)
        assertEquals("SE", parsed[3].meta.countryCode)
        assertEquals(10818, parsed[3].inspection.socksEndpoint.port)
    }

    @Test
    fun `describeUnrecognized gives accurate Russian diagnostics`() {
        assertTrue(SubscriptionParser.describeUnrecognized("<!doctype html><html><body>403</body></html>").contains("HTML"))
        assertTrue(SubscriptionParser.describeUnrecognized("proxies:\n  - name: test\n    server: 1.1.1.1\n    port: 443").contains("Clash"))
        assertTrue(SubscriptionParser.describeUnrecognized("hysteria2://pw@host:443#h2").contains("hysteria2"))
        assertTrue(SubscriptionParser.describeUnrecognized("https://example.com/sub").contains("URL"))
        assertTrue(SubscriptionParser.describeUnrecognized("").contains("пустой"))
        assertTrue(ShareLinkConverter.decodeBase64Flexible("abc") == null)
    }

    // --- 2. CustomConfigPatcher & MultiOutboundBuilder ---

    @Test
    fun `patchForProbeWithReport removes RU lists empty IPs and service sections`() {
        val raw = JSONObject(SampleConfigProvider.userExampleJson)
            .put("api", JSONObject().put("tag", "api"))
            .put("stats", JSONObject())
            .put("policy", JSONObject())
            .toString()

        val report = CustomConfigPatcher.patchForProbeWithReport(raw, localSocksPort = 18999, slimRuLists = true)
        assertEquals(18999, report.probePort)
        assertEquals(1, report.removedDnsBlocks)
        assertEquals(2, report.cleanedEmptyIps)
        assertTrue(report.removedRoutingRules >= 2)
        assertTrue(report.removedServiceSections.containsAll(listOf("api", "stats", "policy")))
        assertTrue(report.keptOutbounds.containsAll(listOf("proxy", "fragment")))
        assertTrue(report.savedBytes > 0)
    }

    @Test
    fun `parseJsonSafely repairs anonymized missing port typo`() {
        val broken = """{"remarks":"Test","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"a.b","port": ,"users":[]}]}}]}"""
        val (obj, warning) = CustomConfigPatcher.parseJsonSafely(broken)
        assertNotNull(warning)
        assertEquals(443, obj.getJSONArray("outbounds").getJSONObject(0).getJSONObject("settings").getJSONArray("vnext").getJSONObject(0).getInt("port"))
    }

    @Test
    fun `buildBatchProbeConfig isolates ports tags and rewrites dialerProxy`() {
        val cfgWithDialer = JSONObject(SampleConfigProvider.userExampleJson).apply {
            getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
                .put("sockopt", JSONObject().put("dialerProxy", "fragment"))
        }.toString()

        val s1 = fakeServer(id = 1, cc = "NL", rawJson = cfgWithDialer)
        val s2 = fakeServer(id = 2, cc = "NL", rawJson = cfgWithDialer)
        val s3 = fakeServer(id = 3, cc = "DE", rawJson = cfgWithDialer)

        val multi = MultiOutboundBuilder.buildBatchProbeConfig(listOf(s1, s2, s3))
        assertEquals(3, multi.slots.size)
        assertEquals(3, multi.slots.map { it.socksPort }.toSet().size)
        assertEquals(3, multi.slots.map { it.inboundTag }.toSet().size)
        assertEquals(3, multi.slots.map { it.outboundTag }.toSet().size)

        val root = JSONObject(multi.configJson)
        val outbounds = root.getJSONArray("outbounds")
        val allOutTags = (0 until outbounds.length()).map { outbounds.getJSONObject(it).getString("tag") }
        assertEquals(allOutTags.size, allOutTags.toSet().size)

        // Ensure dialerProxy points to the renamed auxiliary fragment outbound, not raw "fragment"
        val firstProxy = outbounds.getJSONObject(0)
        val dp = firstProxy.getJSONObject("streamSettings").getJSONObject("sockopt").getString("dialerProxy")
        assertTrue(dp.startsWith("aux_1_0_"))
        assertTrue(allOutTags.contains(dp))
    }

    @Test
    fun `buildVpnConfig injects TUN deduplicates inbounds strips api and cleans empty IPs`() {
        val raw = JSONObject(SampleConfigProvider.userExampleJson).apply {
            put("api", JSONObject())
            put("stats", JSONObject())
            getJSONArray("inbounds").put(
                JSONObject().put("tag", "socks2").put("protocol", "socks").put("port", 10808)
            )
            getJSONArray("inbounds").put(
                JSONObject().put("tag", "http2").put("protocol", "http").put("port", 10808)
            )
        }.toString()

        val vpnJson = MultiOutboundBuilder.buildVpnConfig(raw, socksPortOverride = 10808, tunMtu = 1500)
        val root = JSONObject(vpnJson)
        assertFalse(root.has("api"))
        assertFalse(root.has("stats"))

        val inbounds = root.getJSONArray("inbounds")
        val protos = (0 until inbounds.length()).map { inbounds.getJSONObject(it).getString("protocol") }
        assertEquals(1, protos.count { it == "tun" })
        assertEquals(1, protos.count { it == "socks" })
        assertEquals(1, protos.count { it == "http" })

        val httpPort = (0 until inbounds.length())
            .map { inbounds.getJSONObject(it) }
            .first { it.getString("protocol") == "http" }
            .getInt("port")
        assertTrue("HTTP port must not collide with SOCKS 10808", httpPort != 10808)
    }

    // --- 3. CountryExtractor & FailoverEngine ---

    @Test
    fun `CountryExtractor handles flag emoji Russian and English names`() {
        assertEquals("NL", CountryExtractor.extractCountryCode("🇳🇱 Амстердам #1"))
        assertEquals("DE", CountryExtractor.extractCountryCode("Frankfurt Reality"))
        assertEquals("FI", CountryExtractor.extractCountryCode("Финляндия · резерв #2"))
        assertEquals("US", CountryExtractor.extractCountryCode("New York xhttp"))
        assertNull(CountryExtractor.extractCountryCode("CustomNode #99"))
        assertEquals("Нидерланды", CountryExtractor.displayNameForIso("NL"))
    }

    @Test
    fun `FailoverEngine prioritizes same country then latency and honors requireGemini`() {
        val now = 100_000L
        val active = fakeServer(id = 1, cc = "NL", remarks = "NL-1", isActive = true)
        val nlSlow = fakeServer(id = 2, cc = "NL", remarks = "NL-Slow", ytOk = true, tgOk = true, gmOk = true, latency = 900)
        val nlNoGm = fakeServer(id = 3, cc = "NL", remarks = "NL-NoGm", ytOk = true, tgOk = true, gmOk = false, latency = 120)
        val nlBanned = fakeServer(id = 4, cc = "NL", remarks = "NL-Banned", ytOk = true, tgOk = true, gmOk = true, latency = 50, bannedUntil = now + 60_000)
        val deFastGm = fakeServer(id = 5, cc = "DE", remarks = "DE-FastGm", ytOk = true, tgOk = true, gmOk = true, latency = 100)

        // Among same-country YT+TG OK servers, FailoverEngine intentionally prefers Gemini-available server as a tie-breaker
        val qDefault = FailoverEngine.buildQueue(active, listOf(active, nlSlow, nlNoGm, nlBanned, deFastGm), now, requireGemini = false)
        assertEquals("NL-Slow", qDefault.nextRecommended?.remarks)
        assertEquals(1, qDefault.banned.size)
        assertEquals(1, qDefault.otherCountries.size)

        val qGemini = FailoverEngine.buildQueue(active, listOf(active, nlSlow, nlNoGm, nlBanned, deFastGm), now, requireGemini = true)
        assertEquals("NL-Slow", qGemini.nextRecommended?.remarks)
        assertEquals("NL-NoGm", qGemini.sameCountry.last().remarks)

        val nlFastGm = fakeServer(id = 6, cc = "NL", remarks = "NL-FastGm", ytOk = true, tgOk = true, gmOk = true, latency = 110)
        val qLatency = FailoverEngine.buildQueue(active, listOf(active, nlSlow, nlFastGm), now, requireGemini = false)
        assertEquals("NL-FastGm", qLatency.nextRecommended?.remarks)
    }

    // --- 4. ServiceProbe (Gemini curly apostrophe, redirects, YouTube parsing, ProbeResult gating) ---

    @Test
    fun `ServiceProbe normalizes curly apostrophes and HTML entities for geo matching`() {
        val probe = ServiceProbe()
        assertTrue(probe.normalizeForGeoMatch("Gemini isn\u2019t currently supported in your country.").contains("isn't currently supported in your country"))
        assertTrue(probe.normalizeForGeoMatch("Gemini isn&rsquo;t currently supported").contains("isn't currently supported"))
        assertTrue(probe.normalizeForGeoMatch("Gemini isn\\u2019t currently supported").contains("isn't currently supported"))
        assertTrue(probe.normalizeForGeoMatch("Available regions for Google AI Studio").contains("available regions for google ai studio"))
    }

    @Test
    fun `ServiceProbe checkGemini catches AI Studio redirect to docs available-regions`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=1.2.3.4\nloc=NL\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"NL"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(url, 302, "", headers = mapOf("Location" to "https://aistudio.google.com/docs/available-regions"))
                else ->
                    mockResp(url, 200, "<html>OK</html>")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
        assertTrue(res.detail.contains("available-regions"))
        assertTrue(res.detail.contains("[NL]"))
    }

    @Test
    fun `ServiceProbe checkGemini catches Google GeoIP RU even when Cloudflare says NL`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=5.129.219.48\nloc=NL\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"RU","HL":"en"});</script>""")
                else ->
                    mockResp(url, 200, "<html><title>Google AI Studio</title></html>")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
        assertTrue(res.detail.contains("RU"))
        assertTrue(res.detail.contains("CF: NL"))
    }

    @Test
    fun `ServiceProbe checkGemini catches meta refresh and JS redirect to available-regions`() {
        val probe = ServiceProbe()
        val metaClient = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=1.2.3.4\nloc=NL\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"NL"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(url, 200, """<html><head><meta http-equiv="refresh" content="0;url=https://aistudio.google.com/docs/available-regions"></head></html>""")
                else -> mockResp(url, 200, "<html>OK</html>")
            }
        }
        val metaRes = probe.checkGemini(metaClient)
        assertFalse(metaRes.ok)
        assertTrue(metaRes.regionBlocked)
        assertTrue(metaRes.detail.contains("available-regions"))

        val jsClient = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=1.2.3.4\nloc=NL\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"NL"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(url, 200, """<html><script>location.replace("https://aistudio.google.com/docs/available-regions");</script></html>""")
                else -> mockResp(url, 200, "<html>OK</html>")
            }
        }
        val jsRes = probe.checkGemini(jsClient)
        assertFalse(jsRes.ok)
        assertTrue(jsRes.regionBlocked)
        assertTrue(jsRes.detail.contains("available-regions"))
    }

    @Test
    fun `ServiceProbe checkGemini catches URL-encoded redirect marker`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=1.2.3.4\nloc=DE\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"DE"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(
                        url,
                        302,
                        "",
                        headers = mapOf("Location" to "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Faistudio.google.com%2Fdocs%2Favailable-regions")
                    )
                else -> mockResp(url, 200, "<html>OK</html>")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
        assertTrue(res.detail.contains("available-regions"))
    }

    @Test
    fun `ServiceProbe checkGemini catches curly apostrophe past 200KB on gemini landing page`() {
        val probe = ServiceProbe()
        val padding = "<div>ok</div>".repeat(20_000) // ~260 KB > old 192 KB limit
        val geminiHtml = "<html><body>$padding<p>Gemini isn\u2019t currently supported in your country. Stay tuned!</p></body></html>"
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=5.6.7.8\nloc=NL\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"NL"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(url, 200, "<html><body>Google AI Studio Welcome</body></html>")
                url.startsWith("https://gemini.google.com") ->
                    mockResp(url, 200, geminiHtml)
                else ->
                    mockResp(url, 403, "{}")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
        assertTrue(res.detail.contains("недоступно в регионе"))
    }

    @Test
    fun `ServiceProbe checkGemini rejects blocked exit country immediately`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            if (url.contains("cloudflare.com/cdn-cgi/trace")) {
                mockResp(url, 200, "ip=9.9.9.9\nloc=RU\n")
            } else {
                throw AssertionError("Should not request $url when exit country is RU")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
        assertTrue(res.detail.contains("RU"))
    }

    @Test
    fun `ServiceProbe checkGemini succeeds for supported region with clean pages`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") ->
                    mockResp(url, 200, "ip=8.8.4.4\nloc=DE\n")
                url.startsWith("https://www.youtube.com") ->
                    mockResp(url, 200, """<script>ytcfg.set({"INNERTUBE_CONTEXT_GL":"DE"});</script>""")
                url == "https://aistudio.google.com/prompts/new_chat" ->
                    mockResp(url, 200, "<html><title>Google AI Studio</title></html>")
                url.startsWith("https://gemini.google.com") ->
                    mockResp(url, 200, "<html><title>Gemini</title><body>Start chatting</body></html>")
                url.contains("generativelanguage.googleapis.com") ->
                    mockResp(url, 403, """{"error":{"message":"Method doesn't allow unregistered callers"}}""")
                else -> mockResp(url, 200, "")
            }
        }
        val res = probe.checkGemini(client)
        assertTrue(res.ok)
        assertFalse(res.regionBlocked)
        assertTrue(res.detail.contains("[DE]"))
    }

    @Test
    fun `ServiceProbe checkGoogleAiApiRegion detects location not supported`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            mockResp(url, 400, """{"error":{"status":"FAILED_PRECONDITION","message":"User location is not supported for the API use."}}""")
        }
        val res = probe.checkGoogleAiApiRegion(client)
        assertFalse(res.ok)
        assertTrue(res.regionBlocked)
    }

    @Test
    fun `ServiceProbe extracts YouTube initial player response and googlevideo origin`() {
        val probe = ServiceProbe()
        val html = """<script>var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"},"streamingData":{"serverAbrStreamingUrl":"https://rr1---sn-test.googlevideo.com/videoplayback?id=1","adaptiveFormats":[{"signatureCipher":"s=abc&url=https%3A%2F%2Frr2---sn-test.googlevideo.com%2Fvideoplayback"}]}};</script>"""
        val player = probe.extractInitialPlayerResponse(html)
        assertNotNull(player)
        val sd = player!!.getJSONObject("streamingData")
        assertNull(probe.extractDirectStreamUrl(sd))
        assertEquals("https://rr1---sn-test.googlevideo.com", probe.extractGoogleVideoOrigin(sd))
    }

    @Test
    fun `ServiceProbe formats YouTube bot check and LOGIN_REQUIRED cleanly`() {
        val probe = ServiceProbe()
        val botMsg = probe.formatYouTubeFailure(
            errors = listOf("WEB:LOGIN_REQUIRED", "ANDROID_VR:LOGIN_REQUIRED", "IOS:LOGIN_REQUIRED"),
            botCheckCount = 2,
            allLoginRequired = true
        )
        assertTrue(botMsg.contains("антибот Google"))
        assertFalse(botMsg.startsWith("YT "))

        val loginMsg = probe.formatYouTubeFailure(
            errors = listOf("WEB:LOGIN_REQUIRED", "ANDROID_VR:LOGIN_REQUIRED", "IOS:LOGIN_REQUIRED"),
            botCheckCount = 0,
            allLoginRequired = true
        )
        assertTrue(loginMsg.contains("LOGIN_REQUIRED"))
        assertTrue(loginMsg.contains("грязный IP"))
    }

    @Test
    fun `ProbeResult allOk respects requireGemini flag`() {
        val ytOk = YouTubeProbeResult(true, "OK", 65536, 300, "OK")
        val tgOk = TelegramProbeResult(true, 200, 150, emptyList(), "OK")
        val gmFail = GeminiProbeResult(false, 200, true, 500, "Геоблок Gemini")

        val optional = ProbeResult(ytOk, tgOk, gmFail, requireGemini = false, usedSocks = true, proxyTarget = "127.0.0.1:10808", totalLatencyMs = 500)
        assertTrue(optional.allOk)

        val required = optional.copy(requireGemini = true)
        assertFalse(required.allOk)
        assertTrue(required.summaryReason.contains("Геоблок"))
    }

    @Test
    fun `ServerArchiveManager computes identical fingerprint across renamed servers and distinguishes endpoints`() {
        val vlessA = """{"remarks":"NL #1","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"nl1.example.com","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]},"streamSettings":{"network":"ws","security":"tls","wsSettings":{"path":"/ws"},"tlsSettings":{"serverName":"nl1.example.com"}}}]}"""
        val vlessARenamed = vlessA.replace("NL #1", "Нидерланды TURBO #8")
        val vlessB = vlessA.replace("nl1.example.com", "de1.example.com")

        val fpA = ServerArchiveManager.computeEndpointFingerprint(vlessA, "NL #1")
        val fpARenamed = ServerArchiveManager.computeEndpointFingerprint(vlessARenamed, "Нидерланды TURBO #8")
        val fpB = ServerArchiveManager.computeEndpointFingerprint(vlessB, "DE #1")

        assertEquals(fpA, fpARenamed)
        assertTrue(fpA != fpB)
    }

    @Test
    fun `ServerArchiveManager archives working or favorite servers and deletes only when days and fails both pass`() {
        val now = 1_750_000_000_000L
        val base = fakeServer(id = 1, cc = "NL", remarks = "NL-1", ytOk = null, tgOk = null, latency = null)
        assertFalse(ServerArchiveManager.shouldArchiveOnRemoval(base))
        assertTrue(ServerArchiveManager.shouldArchiveOnRemoval(base.copy(lastYoutubeOk = true, lastTelegramOk = true)))
        assertTrue(ServerArchiveManager.shouldArchiveOnRemoval(base.copy(isFavorite = true)))
        assertTrue(ServerArchiveManager.shouldArchiveOnRemoval(base.copy(isActive = true)))

        val oldArchived = base.copy(
            isArchived = true,
            archivedAtMs = now - 6 * ServerArchiveManager.DAY_MS,
            lastOkMs = now - 6 * ServerArchiveManager.DAY_MS,
            consecutiveArchiveFails = 4
        )
        assertTrue(ServerArchiveManager.shouldDeleteFromArchive(oldArchived, now, deleteAfterDays = 5, deleteAfterFails = 4))
        // Not enough days
        assertFalse(
            ServerArchiveManager.shouldDeleteFromArchive(
                oldArchived.copy(lastOkMs = now - 2 * ServerArchiveManager.DAY_MS),
                now,
                deleteAfterDays = 5,
                deleteAfterFails = 4
            )
        )
        // Not enough consecutive fails
        assertFalse(
            ServerArchiveManager.shouldDeleteFromArchive(
                oldArchived.copy(consecutiveArchiveFails = 3),
                now,
                deleteAfterDays = 5,
                deleteAfterFails = 4
            )
        )
        // Pinned or active must never be auto-deleted
        assertFalse(ServerArchiveManager.shouldDeleteFromArchive(oldArchived.copy(isPinnedInArchive = true), now, 5, 4))
        assertFalse(ServerArchiveManager.shouldDeleteFromArchive(oldArchived.copy(isActive = true), now, 5, 4))
    }

    @Test
    fun `MultiOutboundBuilder isolates archive slots alongside standby slots`() {
        val s1 = fakeServer(id = 10, cc = "DE", remarks = "Standby-1", ytOk = true, tgOk = true, latency = 150)
        val a1 = fakeServer(id = 20, cc = "NL", remarks = "Archive-1", ytOk = true, tgOk = true, latency = 200).copy(isArchived = true)
        val a2 = fakeServer(id = 21, cc = "FI", remarks = "Archive-2", ytOk = true, tgOk = true, latency = 250).copy(isArchived = true)
        val built = MultiOutboundBuilder.buildVpnConfigWithStandby(
            rawJson = SampleConfigProvider.userExampleJson,
            socksPortOverride = 10808,
            standbyCandidates = listOf(s1),
            archiveCandidates = listOf(a1, a2)
        )
        assertEquals(1, built.standbySlots.size)
        assertEquals(2, built.archiveSlots.size)
        val allPorts = (built.standbySlots + built.archiveSlots).map { it.socksPort } + 10808
        assertEquals(allPorts.size, allPorts.toSet().size)
        val allTags = (built.standbySlots + built.archiveSlots).map { it.inboundTag }
        assertEquals(allTags.size, allTags.toSet().size)
        assertTrue(built.archiveSlots.all { it.inboundTag.startsWith("in_archive_") })
    }

    // --- 5. XrayCoreEngine safety ---

    @Test
    fun `XrayCoreEngine handles lazy state decodeResponse and injectTunEnv safely`() {
        assertFalse(XrayCoreEngine.isRunning())
        assertTrue(XrayCoreEngine.version().isNotBlank())

        val b64 = Base64.encodeToString("""{"success":true,"data":"26.6.27","error":""}""".toByteArray(), Base64.NO_WRAP)
        val ok = XrayCoreEngine.decodeResponse(b64)
        assertTrue(ok.success)
        assertEquals("26.6.27", ok.data)

        val empty = XrayCoreEngine.decodeResponse("")
        assertFalse(empty.success)

        val withTun = XrayCoreEngine.injectTunEnv("""{"log":{}}""", 42)
        assertEquals("42", JSONObject(withTun).getJSONObject("env").getString("xray.tun.fd"))

        // Safe when clearing protector with null
        XrayCoreEngine.registerSocketProtector(null)
    }

    // --- Helpers ---

    private fun fakeServer(
        id: Long,
        cc: String,
        remarks: String = "$cc-$id",
        rawJson: String = SampleConfigProvider.userExampleJson,
        isActive: Boolean = false,
        ytOk: Boolean? = null,
        tgOk: Boolean? = null,
        gmOk: Boolean? = null,
        latency: Long? = null,
        bannedUntil: Long = 0L
    ) = CustomServerEntity(
        id = id,
        subscriptionId = 1,
        remarks = remarks,
        countryCode = cc,
        countryFlag = CountryExtractor.flagFromIso(cc),
        routeGroup = null,
        protocol = "vless",
        network = "xhttp",
        networkMode = "packet-up",
        security = "tls",
        hasFragment = true,
        socksHost = "127.0.0.1",
        socksPort = 10808,
        ruDomainsCount = 0,
        emptyIpEntriesCount = 0,
        rawJson = rawJson,
        isActive = isActive,
        lastYoutubeOk = ytOk,
        lastTelegramOk = tgOk,
        lastGeminiOk = gmOk,
        lastTotalLatencyMs = latency,
        bannedUntilMs = bannedUntil
    )

    private fun mockHttpClient(handler: (String) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request().url.toString()) })
            .build()
    }

    private fun mockResp(
        url: String,
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(okhttp3.Request.Builder().url(url).build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "RESP")
            .body(body.toResponseBody("text/html; charset=utf-8".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    @Test
    fun `classifyAdStatus distinguishes geo no-ads, server adblock, both, likely ads, and unreachable`() {
        val probe = ServiceProbe()

        val geoOnly = probe.classifyAdStatus(googleCc = "RU", exitCc = "NL", blockedCount = 0, totalCount = 3, serverReachable = true)
        assertEquals(YouTubeAdStatus.NO_ADS_GEO, geoOnly.status)
        assertTrue(geoOnly.detail.contains("RU"))
        assertTrue(geoOnly.detail.contains("CF: NL"))

        val dnsOnly = probe.classifyAdStatus(googleCc = "NL", exitCc = "NL", blockedCount = 2, totalCount = 3, serverReachable = true)
        assertEquals(YouTubeAdStatus.ADBLOCK_DNS, dnsOnly.status)
        assertTrue(dnsOnly.adDomainsBlocked == true)
        assertTrue(dnsOnly.detail.contains("2/3"))

        val both = probe.classifyAdStatus(googleCc = "RU", exitCc = "RU", blockedCount = 3, totalCount = 3, serverReachable = true)
        assertEquals(YouTubeAdStatus.NO_ADS_BOTH, both.status)

        val likelyAds = probe.classifyAdStatus(googleCc = "DE", exitCc = "DE", blockedCount = 1, totalCount = 3, serverReachable = true)
        assertEquals(YouTubeAdStatus.ADS_LIKELY, likelyAds.status)
        assertFalse(likelyAds.status.isNoAdsOrBlocked)

        val dead = probe.classifyAdStatus(googleCc = "RU", exitCc = "RU", blockedCount = 3, totalCount = 3, serverReachable = false)
        assertEquals(YouTubeAdStatus.UNKNOWN, dead.status)
    }

    @Test
    fun `checkAdBlocking detects blocked ad domains via OkHttp without false positives on unreachable server`() = runBlocking {
        val probe = ServiceProbe()

        val blockingClient = mockHttpClient { _ ->
            throw java.io.IOException("connection reset by blackhole")
        }
        val blocked = probe.checkAdBlocking(blockingClient, googleCountryCode = "NL", exitCountryCode = "NL", serverReachable = true)
        assertEquals(YouTubeAdStatus.ADBLOCK_DNS, blocked.status)
        assertEquals(3, blocked.blockedDomainsCount)
        assertEquals(3, blocked.totalDomainsCount)

        val openClient = mockHttpClient { url -> mockResp(url, 200, "") }
        val open = probe.checkAdBlocking(openClient, googleCountryCode = "NL", exitCountryCode = "NL", serverReachable = true)
        assertEquals(YouTubeAdStatus.ADS_LIKELY, open.status)
        assertEquals(0, open.blockedDomainsCount)

        val skipDead = probe.checkAdBlocking(blockingClient, googleCountryCode = "NL", exitCountryCode = "NL", serverReachable = false)
        assertEquals(YouTubeAdStatus.UNKNOWN, skipDead.status)
    }

    @Test
    fun `checkGemini exposes Google GeoIP country code even when region blocked`() {
        val probe = ServiceProbe()
        val client = mockHttpClient { url ->
            when {
                url.contains("cloudflare.com/cdn-cgi/trace") -> mockResp(url, 200, "ip=1.2.3.4\nloc=NL\n")
                url.contains("youtube.com") -> mockResp(url, 200, """{"INNERTUBE_CONTEXT_GL":"RU"}""")
                else -> mockResp(url, 200, "<html>OK</html>")
            }
        }
        val res = probe.checkGemini(client)
        assertFalse(res.ok)
        assertEquals("RU", res.googleCountryCode)
        assertEquals("NL", res.exitCountryCode)
    }
}
