package com.example.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket

data class SocksEndpoint(
    val host: String,
    val port: Int
)

data class ConfigInspection(
    val remarks: String,
    val socksEndpoint: SocksEndpoint,
    val protocol: String,
    val network: String,
    val networkMode: String?,
    val security: String,
    val fingerprint: String?,
    val hasFragment: Boolean,
    val hasNoises: Boolean,
    val dnsServersCount: Int,
    val ruDnsBlockCount: Int,
    val ruDomainsCount: Int,
    val routingRulesCount: Int,
    val emptyIpEntriesCount: Int,
    val rawSizeBytes: Int,
    val syntaxFixedWarning: String? = null
)

data class PatchReport(
    val patchedJson: String,
    val probePort: Int,
    val originalBytes: Int,
    val patchedBytes: Int,
    val removedDnsBlocks: Int,
    val removedRoutingRules: Int,
    val cleanedEmptyIps: Int,
    val keptOutbounds: List<String>,
    val removedServiceSections: List<String>
) {
    val savedBytes: Int get() = (originalBytes - patchedBytes).coerceAtLeast(0)
    val savedPercent: Int
        get() = if (originalBytes > 0) ((savedBytes * 100f) / originalBytes).toInt() else 0
}

object CustomConfigPatcher {

    fun findFreePort(): Int = ServerSocket(0).use { it.localPort }

    /**
     * Tolerantly sanitizes anonymized JSON typos (like `"port": ,` or `"serverName": ",`)
     * only when standard strict parsing fails, returning the cleaned JSON and warning note.
     */
    fun parseJsonSafely(rawJson: String): Pair<JSONObject, String?> {
        val trimmed = rawJson.trim()
        return try {
            JSONObject(trimmed) to null
        } catch (firstErr: Exception) {
            val repaired = trimmed
                .replace(Regex(""""port"\s*:\s*,"""), """"port": 443,""")
                .replace(Regex(""""serverName"\s*:\s*","""), """"serverName": "",""")
                .replace(Regex(""""\s*\n\s*]"""), """"""" + "\n]")
            try {
                JSONObject(repaired) to "Исправлены синтаксические пропуски в обезличенном шаблоне"
            } catch (_: Exception) {
                throw firstErr
            }
        }
    }

    fun inspect(rawJson: String, fallbackSocksPort: Int = 10808): ConfigInspection {
        val (root, warning) = parseJsonSafely(rawJson)
        val remarks = root.optString("remarks").trim().ifBlank { "Custom Server" }
        val socks = extractSocksEndpoint(root, fallbackSocksPort)

        var protocol = "unknown"
        var network = "tcp"
        var networkMode: String? = null
        var security = "none"
        var fingerprint: String? = null
        var hasFragment = false
        var hasNoises = false

        val outbounds = root.optJSONArray("outbounds")
        if (outbounds != null) {
            for (i in 0 until outbounds.length()) {
                val ob = outbounds.optJSONObject(i) ?: continue
                val tag = ob.optString("tag")
                val obProto = ob.optString("protocol")
                if (tag == "proxy" || (protocol == "unknown" && obProto !in listOf("freedom", "blackhole", "dns"))) {
                    protocol = obProto.ifBlank { "unknown" }
                    val stream = ob.optJSONObject("streamSettings")
                    if (stream != null) {
                        network = stream.optString("network").ifBlank { "tcp" }
                        security = stream.optString("security").ifBlank { "none" }
                        when (network) {
                            "xhttp" -> networkMode = stream.optJSONObject("xhttpSettings")?.optString("mode")?.ifBlank { null }
                            "splithttp" -> networkMode = stream.optJSONObject("splithttpSettings")?.optString("mode")?.ifBlank { null }
                            "ws" -> networkMode = stream.optJSONObject("wsSettings")?.optString("path")?.ifBlank { null }
                            "httpupgrade" -> networkMode = stream.optJSONObject("httpupgradeSettings")?.optString("path")?.ifBlank { null }
                            "grpc" -> networkMode = stream.optJSONObject("grpcSettings")?.optString("serviceName")?.ifBlank { null }
                            "kcp" -> networkMode = stream.optJSONObject("kcpSettings")?.optJSONObject("header")?.optString("type")?.ifBlank { null }
                            "hysteria" -> networkMode = "v${stream.optJSONObject("hysteriaSettings")?.optInt("version", 2) ?: 2}"
                        }
                        val tls = stream.optJSONObject("tlsSettings")
                            ?: stream.optJSONObject("realitySettings")
                        fingerprint = tls?.optString("fingerprint")?.ifBlank { null }
                    }
                }
                if (tag == "fragment" || ob.optJSONObject("settings")?.has("fragment") == true) {
                    val settings = ob.optJSONObject("settings")
                    if (settings?.has("fragment") == true) hasFragment = true
                    if (settings?.optJSONArray("noises")?.let { it.length() > 0 } == true) hasNoises = true
                }
            }
        }

        var dnsServersCount = 0
        var ruDnsBlockCount = 0
        var ruDomainsCount = 0
        root.optJSONObject("dns")?.optJSONArray("servers")?.let { servers ->
            dnsServersCount = servers.length()
            for (i in 0 until servers.length()) {
                val item = servers.opt(i)
                if (item is JSONObject) {
                    val addr = item.optString("address")
                    val domains = item.optJSONArray("domains")
                    if (addr.contains("77.88.8.8") && domains != null) {
                        ruDnsBlockCount++
                        ruDomainsCount += domains.length()
                    }
                }
            }
        }

        var routingRulesCount = 0
        var emptyIpEntriesCount = 0
        root.optJSONObject("routing")?.optJSONArray("rules")?.let { rules ->
            routingRulesCount = rules.length()
            for (i in 0 until rules.length()) {
                val rule = rules.optJSONObject(i) ?: continue
                val ruleTag = rule.optString("ruleTag")
                if (ruleTag == "pro1-ru-direct-v1" || ruleTag == "pro1-cashera-direct-v1") {
                    ruDomainsCount = maxOf(ruDomainsCount, rule.optJSONArray("domain")?.length() ?: 0)
                }
                rule.optJSONArray("ip")?.let { ipArr ->
                    for (j in 0 until ipArr.length()) {
                        if (ipArr.optString(j).trim().isEmpty()) emptyIpEntriesCount++
                    }
                }
            }
        }

        return ConfigInspection(
            remarks = remarks,
            socksEndpoint = socks,
            protocol = protocol,
            network = network,
            networkMode = networkMode,
            security = security,
            fingerprint = fingerprint,
            hasFragment = hasFragment,
            hasNoises = hasNoises,
            dnsServersCount = dnsServersCount,
            ruDnsBlockCount = ruDnsBlockCount,
            ruDomainsCount = ruDomainsCount,
            routingRulesCount = routingRulesCount,
            emptyIpEntriesCount = emptyIpEntriesCount,
            rawSizeBytes = rawJson.toByteArray(Charsets.UTF_8).size,
            syntaxFixedWarning = warning
        )
    }

    fun extractActiveSocksEndpoint(rawJson: String, fallbackPort: Int = 10808): SocksEndpoint {
        return try {
            val (root, _) = parseJsonSafely(rawJson)
            extractSocksEndpoint(root, fallbackPort)
        } catch (_: Exception) {
            SocksEndpoint("127.0.0.1", fallbackPort)
        }
    }

    private fun extractSocksEndpoint(root: JSONObject, fallbackPort: Int): SocksEndpoint {
        val inbounds = root.optJSONArray("inbounds") ?: return SocksEndpoint("127.0.0.1", fallbackPort)
        for (i in 0 until inbounds.length()) {
            val ib = inbounds.optJSONObject(i) ?: continue
            if (ib.optString("protocol") == "socks") {
                val host = ib.optString("listen").ifBlank { "127.0.0.1" }
                val port = ib.optInt("port", fallbackPort).takeIf { it in 1..65535 } ?: fallbackPort
                return SocksEndpoint(host, port)
            }
        }
        return SocksEndpoint("127.0.0.1", fallbackPort)
    }

    fun patchForProbeWithReport(
        rawJson: String,
        localSocksPort: Int,
        slimRuLists: Boolean = true
    ): PatchReport {
        val originalBytes = rawJson.toByteArray(Charsets.UTF_8).size
        val (root, _) = parseJsonSafely(rawJson)

        val sniffing = JSONObject().apply {
            put("enabled", true)
            put("routeOnly", true)
            put("destOverride", JSONArray(listOf("http", "tls", "quic")))
        }
        val testSocksInbound = JSONObject().apply {
            put("tag", "failover-test-socks")
            put("listen", "127.0.0.1")
            put("port", localSocksPort)
            put("protocol", "socks")
            put("settings", JSONObject().apply {
                put("auth", "noauth")
                put("udp", false)
            })
            put("sniffing", sniffing)
        }
        root.put("inbounds", JSONArray().put(testSocksInbound))

        val removedServiceSections = mutableListOf<String>()
        for (key in listOf("api", "stats", "policy")) {
            if (root.has(key)) {
                root.remove(key)
                removedServiceSections.add(key)
            }
        }

        var removedDnsBlocks = 0
        var removedRoutingRules = 0
        var cleanedEmptyIps = 0

        if (slimRuLists) {
            root.optJSONObject("dns")?.let { dns ->
                val servers = dns.optJSONArray("servers")
                if (servers != null) {
                    val filtered = JSONArray()
                    for (i in 0 until servers.length()) {
                        val item = servers.opt(i)
                        if (item is JSONObject &&
                            item.optString("address").contains("77.88.8.8") &&
                            item.optJSONArray("domains") != null
                        ) {
                            removedDnsBlocks++
                            continue
                        }
                        filtered.put(item)
                    }
                    if (filtered.length() > 0) {
                        dns.put("servers", filtered)
                    }
                }
            }
        }

        root.optJSONObject("routing")?.let { routing ->
            val rules = routing.optJSONArray("rules")
            if (rules != null) {
                val filtered = JSONArray()
                for (i in 0 until rules.length()) {
                    val rule = rules.optJSONObject(i) ?: continue
                    val ruleTag = rule.optString("ruleTag")
                    if (slimRuLists && (ruleTag == "pro1-ru-direct-v1" || ruleTag == "pro1-cashera-direct-v1")) {
                        removedRoutingRules++
                        continue
                    }
                    val ipArr = rule.optJSONArray("ip")
                    if (ipArr != null) {
                        val cleanIps = JSONArray()
                        for (j in 0 until ipArr.length()) {
                            val ip = ipArr.optString(j).trim()
                            if (ip.isEmpty()) {
                                cleanedEmptyIps++
                            } else {
                                cleanIps.put(ip)
                            }
                        }
                        if (cleanIps.length() == 0 && rule.optJSONArray("domain") == null && rule.optJSONArray("protocol") == null) {
                            removedRoutingRules++
                            continue
                        }
                        rule.put("ip", cleanIps)
                    }
                    filtered.put(rule)
                }
                routing.put("rules", filtered)
            }
        }

        root.put("log", JSONObject().put("loglevel", "error"))

        val keptOutbounds = mutableListOf<String>()
        root.optJSONArray("outbounds")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("tag")?.takeIf { it.isNotBlank() }?.let { keptOutbounds.add(it) }
            }
        }

        val patched = root.toString(2)
        return PatchReport(
            patchedJson = patched,
            probePort = localSocksPort,
            originalBytes = originalBytes,
            patchedBytes = patched.toByteArray(Charsets.UTF_8).size,
            removedDnsBlocks = removedDnsBlocks,
            removedRoutingRules = removedRoutingRules,
            cleanedEmptyIps = cleanedEmptyIps,
            keptOutbounds = keptOutbounds,
            removedServiceSections = removedServiceSections
        )
    }
}
