package com.example.core

import org.json.JSONArray
import org.json.JSONObject

data class ServerConfigSummary(
    val remarks: String,
    val protocol: String,
    val address: String?,
    val port: Int?,
    val credentialLabel: String?,
    val credentialValue: String?,
    val encryptionOrMethod: String?,
    val alterId: Int?,
    val flow: String?,
    val network: String,
    val networkMode: String?,
    val path: String?,
    val hostHeader: String?,
    val serviceName: String?,
    val authority: String?,
    val headerType: String?,
    val security: String,
    val sni: String?,
    val fingerprint: String?,
    val alpn: String?,
    val allowInsecure: Boolean?,
    val realityPublicKey: String?,
    val realityShortId: String?,
    val realitySpiderX: String?,
    val realityMldsa65Verify: String?,
    val obfsType: String?,
    val obfsPassword: String?,
    val wgLocalAddresses: String?,
    val wgReserved: String?,
    val wgMtu: Int?,
    val hasFragment: Boolean,
    val hasNoises: Boolean,
    val socksEndpoint: SocksEndpoint,
    val outboundsTags: List<String>,
    val dnsServersCount: Int,
    val ruDomainsCount: Int,
    val routingRulesCount: Int,
    val rawSizeBytes: Int,
    val rawJsonFormatted: String
)

/**
 * Extracts human-readable server configuration details from any Xray JSON stored in Room
 * (whether originally imported as Custom JSON or converted from a share link / Clash YAML).
 */
object ServerConfigSummaryExtractor {

    fun extract(rawJson: String, fallbackSocksPort: Int = 10808): ServerConfigSummary {
        val inspection = CustomConfigPatcher.inspect(rawJson, fallbackSocksPort)
        val (root, _) = CustomConfigPatcher.parseJsonSafely(rawJson)
        val formatted = runCatching { root.toString(2) }.getOrDefault(rawJson)

        var address: String? = null
        var port: Int? = null
        var credentialLabel: String? = null
        var credentialValue: String? = null
        var encryptionOrMethod: String? = null
        var alterId: Int? = null
        var flow: String? = null
        var path: String? = null
        var hostHeader: String? = null
        var serviceName: String? = null
        var authority: String? = null
        var headerType: String? = null
        var sni: String? = null
        var alpn: String? = null
        var allowInsecure: Boolean? = null
        var realityPublicKey: String? = null
        var realityShortId: String? = null
        var realitySpiderX: String? = null
        var realityMldsa65Verify: String? = null
        var obfsType: String? = null
        var obfsPassword: String? = null
        var wgLocalAddresses: String? = null
        var wgReserved: String? = null
        var wgMtu: Int? = null

        val outboundsTags = mutableListOf<String>()
        val outbounds = root.optJSONArray("outbounds")
        var primaryOb: JSONObject? = null

        if (outbounds != null) {
            for (i in 0 until outbounds.length()) {
                val ob = outbounds.optJSONObject(i) ?: continue
                val tag = ob.optString("tag").trim()
                val proto = ob.optString("protocol").trim().lowercase()
                if (tag.isNotEmpty()) outboundsTags.add(tag)
                if (primaryOb == null && (tag == "proxy" || proto !in listOf("freedom", "blackhole", "dns"))) {
                    primaryOb = ob
                }
            }
        }

        if (primaryOb != null) {
            val proto = primaryOb.optString("protocol").trim().lowercase()
            val settings = primaryOb.optJSONObject("settings")
            when (proto) {
                "vless", "vmess" -> {
                    val vnext = settings?.optJSONArray("vnext")?.optJSONObject(0)
                    address = vnext?.optString("address")?.ifBlank { null }
                    port = vnext?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    val user = vnext?.optJSONArray("users")?.optJSONObject(0)
                    credentialLabel = "UUID"
                    credentialValue = user?.optString("id")?.ifBlank { null }
                    if (proto == "vless") {
                        encryptionOrMethod = user?.optString("encryption")?.ifBlank { null }
                        flow = user?.optString("flow")?.ifBlank { null }
                    } else {
                        encryptionOrMethod = user?.optString("security")?.ifBlank { null }
                        alterId = user?.optInt("alterId", 0)
                    }
                }
                "trojan" -> {
                    val srv = settings?.optJSONArray("servers")?.optJSONObject(0)
                    address = srv?.optString("address")?.ifBlank { null }
                    port = srv?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    credentialLabel = "Пароль"
                    credentialValue = srv?.optString("password")?.ifBlank { null }
                }
                "shadowsocks" -> {
                    val srv = settings?.optJSONArray("servers")?.optJSONObject(0)
                    address = srv?.optString("address")?.ifBlank { null }
                    port = srv?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    encryptionOrMethod = srv?.optString("method")?.ifBlank { null }
                    credentialLabel = "Пароль"
                    credentialValue = srv?.optString("password")?.ifBlank { null }
                }
                "hysteria" -> {
                    address = settings?.optString("address")?.ifBlank { null }
                    port = settings?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    encryptionOrMethod = "Hysteria v${settings?.optInt("version", 2) ?: 2}"
                }
                "wireguard" -> {
                    credentialLabel = "SecretKey"
                    credentialValue = settings?.optString("secretKey")?.ifBlank { null }
                    wgLocalAddresses = settings?.optJSONArray("address")?.joinNonBlank(", ")
                    wgReserved = settings?.optJSONArray("reserved")?.let { arr ->
                        (0 until arr.length()).map { arr.optInt(it) }.takeIf { it.isNotEmpty() }?.joinToString(",")
                    }
                    wgMtu = settings?.optInt("mtu", 0)?.takeIf { it > 0 }
                    val peer = settings?.optJSONArray("peers")?.optJSONObject(0)
                    val ep = peer?.optString("endpoint")?.trim().orEmpty()
                    if (ep.isNotEmpty()) {
                        val parsedEp = splitEndpoint(ep)
                        address = parsedEp?.first ?: ep
                        port = parsedEp?.second
                    }
                    encryptionOrMethod = peer?.optString("publicKey")?.ifBlank { null }?.let { "PeerKey: ${it.take(12)}…" }
                }
                "socks", "http" -> {
                    val srv = settings?.optJSONArray("servers")?.optJSONObject(0)
                    address = srv?.optString("address")?.ifBlank { null }
                    port = srv?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    val user = srv?.optJSONArray("users")?.optJSONObject(0)
                    val u = user?.optString("user")?.ifBlank { null }
                    val p = user?.optString("pass")?.ifBlank { null }
                    if (u != null || p != null) {
                        credentialLabel = "Логин / пароль"
                        credentialValue = listOfNotNull(u, p).joinToString(":")
                    }
                }
            }

            val stream = primaryOb.optJSONObject("streamSettings")
            if (stream != null) {
                val tls = stream.optJSONObject("tlsSettings")
                if (tls != null) {
                    sni = tls.optString("serverName").ifBlank { null }
                    alpn = tls.optJSONArray("alpn")?.joinNonBlank(", ")
                    if (tls.has("allowInsecure")) allowInsecure = tls.optBoolean("allowInsecure")
                }
                val reality = stream.optJSONObject("realitySettings")
                if (reality != null) {
                    sni = sni ?: reality.optString("serverName").ifBlank { null }
                    realityPublicKey = reality.optString("publicKey").ifBlank { null }
                    realityShortId = reality.optString("shortId").ifBlank { null }
                    realitySpiderX = reality.optString("spiderX").ifBlank { null }
                    realityMldsa65Verify = reality.optString("mldsa65Verify").ifBlank { null }
                }

                stream.optJSONObject("wsSettings")?.let { ws ->
                    path = ws.optString("path").ifBlank { null }
                    hostHeader = ws.optJSONObject("headers")?.optString("Host")?.ifBlank { null }
                        ?: ws.optString("host").ifBlank { null }
                }
                stream.optJSONObject("httpupgradeSettings")?.let { hu ->
                    path = hu.optString("path").ifBlank { path }
                    hostHeader = hu.optString("host").ifBlank { hostHeader }
                }
                (stream.optJSONObject("xhttpSettings") ?: stream.optJSONObject("splithttpSettings"))?.let { xh ->
                    path = xh.optString("path").ifBlank { path }
                    hostHeader = xh.optString("host").ifBlank { hostHeader }
                }
                stream.optJSONObject("grpcSettings")?.let { grpc ->
                    serviceName = grpc.optString("serviceName").ifBlank { null }
                    authority = grpc.optString("authority").ifBlank { null }
                }
                stream.optJSONObject("tcpSettings")?.let { tcp ->
                    val hdr = tcp.optJSONObject("header")
                    headerType = hdr?.optString("type")?.ifBlank { null }
                    if (headerType == "http") {
                        val req = hdr.optJSONObject("request")
                        path = req?.optJSONArray("path")?.optString(0)?.ifBlank { null } ?: path
                        hostHeader = req?.optJSONObject("headers")?.optJSONArray("Host")?.optString(0)?.ifBlank { null } ?: hostHeader
                    }
                }
                stream.optJSONObject("kcpSettings")?.let { kcp ->
                    headerType = kcp.optJSONObject("header")?.optString("type")?.ifBlank { null } ?: headerType
                    obfsPassword = kcp.optString("seed").ifBlank { obfsPassword }
                    if (obfsPassword != null && obfsType == null) obfsType = "seed"
                }
                stream.optJSONObject("hysteriaSettings")?.let { hy ->
                    val auth = hy.optString("auth").ifBlank { null }
                    if (auth != null) {
                        credentialLabel = "Auth (пароль)"
                        credentialValue = auth
                    }
                }
                val udpMasks = stream.optJSONObject("finalmask")?.optJSONArray("udp")
                    ?: stream.optJSONArray("udpmasks")
                if (udpMasks != null) {
                    for (j in 0 until udpMasks.length()) {
                        val mask = udpMasks.optJSONObject(j) ?: continue
                        val type = mask.optString("type").ifBlank { null }
                        if (type != null) {
                            obfsType = type
                            obfsPassword = mask.optJSONObject("settings")?.optString("password")?.ifBlank { null }
                            break
                        }
                    }
                }
            }
        }

        return ServerConfigSummary(
            remarks = inspection.remarks,
            protocol = inspection.protocol,
            address = address,
            port = port,
            credentialLabel = credentialLabel,
            credentialValue = credentialValue,
            encryptionOrMethod = encryptionOrMethod,
            alterId = alterId,
            flow = flow,
            network = inspection.network,
            networkMode = inspection.networkMode,
            path = path,
            hostHeader = hostHeader,
            serviceName = serviceName,
            authority = authority,
            headerType = headerType,
            security = inspection.security,
            sni = sni,
            fingerprint = inspection.fingerprint,
            alpn = alpn,
            allowInsecure = allowInsecure,
            realityPublicKey = realityPublicKey,
            realityShortId = realityShortId,
            realitySpiderX = realitySpiderX,
            realityMldsa65Verify = realityMldsa65Verify,
            obfsType = obfsType,
            obfsPassword = obfsPassword,
            wgLocalAddresses = wgLocalAddresses,
            wgReserved = wgReserved,
            wgMtu = wgMtu,
            hasFragment = inspection.hasFragment,
            hasNoises = inspection.hasNoises,
            socksEndpoint = inspection.socksEndpoint,
            outboundsTags = outboundsTags,
            dnsServersCount = inspection.dnsServersCount,
            ruDomainsCount = inspection.ruDomainsCount,
            routingRulesCount = inspection.routingRulesCount,
            rawSizeBytes = inspection.rawSizeBytes,
            rawJsonFormatted = formatted
        )
    }

    private fun JSONArray.joinNonBlank(sep: String): String? {
        val items = (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotEmpty) }
        return items.takeIf { it.isNotEmpty() }?.joinToString(sep)
    }

    private fun splitEndpoint(raw: String): Pair<String, Int>? {
        return if (raw.startsWith("[")) {
            val close = raw.indexOf(']')
            if (close <= 1) return null
            val h = raw.substring(1, close)
            val p = raw.substring(close + 1).removePrefix(":").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            h to p
        } else {
            val colon = raw.lastIndexOf(':')
            if (colon <= 0) return null
            val h = raw.substring(0, colon).trim()
            val p = raw.substring(colon + 1).trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (h.isEmpty()) null else h to p
        }
    }
}
