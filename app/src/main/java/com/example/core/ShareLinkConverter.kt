package com.example.core

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts standard VPN share links (vless://, vmess://, trojan://, ss://, hysteria2://, hy2://,
 * wireguard://, wg://, socks://, socks5://) into self-contained Xray JSON configs runnable by
 * embedded libXray 26.6.27 (the same formats supported by v2rayNG, V2Box, NekoRay, and Happ).
 */
object ShareLinkConverter {

    private val SUPPORTED_SCHEMES = listOf(
        "vless://",
        "vmess://",
        "trojan://",
        "ss://",
        "hysteria2://",
        "hy2://",
        "wireguard://",
        "wg://",
        "socks://",
        "socks5://"
    )

    fun isSupportedLink(line: String): Boolean {
        val lower = line.trim().lowercase()
        return SUPPORTED_SCHEMES.any { lower.startsWith(it) }
    }

    fun convertToXrayJson(rawLine: String, fallbackSocksPort: Int = 10808): String? {
        val line = rawLine.trim()
        val lower = line.lowercase()
        return try {
            when {
                lower.startsWith("vless://") -> parseVless(line, fallbackSocksPort)
                lower.startsWith("vmess://") -> parseVmess(line, fallbackSocksPort)
                lower.startsWith("trojan://") -> parseTrojan(line, fallbackSocksPort)
                lower.startsWith("ss://") -> parseShadowsocks(line, fallbackSocksPort)
                lower.startsWith("hysteria2://") || lower.startsWith("hy2://") -> parseHysteria2(line, fallbackSocksPort)
                lower.startsWith("wireguard://") || lower.startsWith("wg://") -> parseWireGuard(line, fallbackSocksPort)
                lower.startsWith("socks://") || lower.startsWith("socks5://") -> parseSocks(line, fallbackSocksPort)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseVless(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val remarks = decodePart(fragmentRaw).ifBlank { "VLESS Server" }
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val authority = mainAndQuery.substringBefore("?")

        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val uuid = decodePart(authority.substring(0, atIdx))
        val (host, port) = splitHostPort(authority.substring(atIdx + 1)) ?: return null

        val user = JSONObject().apply {
            put("id", uuid)
            put("encryption", params["encryption"].orEmpty().ifBlank { "none" })
            params["flow"]?.takeIf { it.isNotBlank() }?.let { put("flow", it) }
        }
        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "vless")
            put("settings", JSONObject().apply {
                put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", host)
                    put("port", port)
                    put("users", JSONArray().put(user))
                }))
            })
            put("streamSettings", buildStreamSettings(params, defaultSni = host))
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun parseTrojan(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val remarks = decodePart(fragmentRaw).ifBlank { "Trojan Server" }
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val authority = mainAndQuery.substringBefore("?")

        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val password = decodePart(authority.substring(0, atIdx))
        val (host, port) = splitHostPort(authority.substring(atIdx + 1)) ?: return null

        val effectiveParams = if (params["security"].isNullOrBlank()) {
            params + ("security" to "tls")
        } else {
            params
        }
        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "trojan")
            put("settings", JSONObject().apply {
                put("servers", JSONArray().put(JSONObject().apply {
                    put("address", host)
                    put("port", port)
                    put("password", password)
                }))
            })
            put("streamSettings", buildStreamSettings(effectiveParams, defaultSni = host))
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun parseVmess(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val mainNoHash = withoutScheme.substringBefore("#").trim()

        // Support Shadowrocket / V2Box URI format: vmess://uuid@host:port?type=ws&...#remarks
        if (mainNoHash.substringBefore("?").contains("@")) {
            return parseVmessUriStyle(withoutScheme, socksPort)
        }

        val b64 = mainNoHash
        val jsonStr = decodeBase64Flexible(b64) ?: return null
        val obj = JSONObject(jsonStr)
        val host = obj.optString("add").trim()
        val port = obj.opt("port")?.toString()?.trim()?.toIntOrNull() ?: return null
        val uuid = obj.optString("id").trim()
        if (host.isEmpty() || uuid.isEmpty() || port !in 1..65535) return null

        val remarks = obj.optString("ps").trim().ifBlank { "VMess $host" }
        val aid = obj.opt("aid")?.toString()?.trim()?.toIntOrNull() ?: 0
        val scy = obj.optString("scy").trim().ifBlank { "auto" }
        val net = obj.optString("net").trim().ifBlank { "tcp" }
        val tlsVal = obj.optString("tls").trim().lowercase()
        val sni = obj.optString("sni").trim()
            .ifBlank { obj.optString("peer").trim() }
            .ifBlank { obj.optString("host").trim() }

        val params = mutableMapOf<String, String>(
            "type" to net,
            "security" to if (tlsVal == "tls" || tlsVal == "reality") tlsVal else "none",
            "host" to obj.optString("host").trim(),
            "path" to obj.optString("path").trim(),
            "headerType" to obj.optString("type").trim(),
            "sni" to sni,
            "fp" to obj.optString("fp").trim(),
            "alpn" to obj.optString("alpn").trim(),
            "serviceName" to obj.optString("serviceName").trim().ifBlank { obj.optString("path").trim() },
            "authority" to obj.optString("authority").trim(),
            "mode" to obj.optString("mode").trim(),
            "pbk" to obj.optString("pbk").trim(),
            "sid" to obj.optString("sid").trim(),
            "spx" to obj.optString("spx").trim(),
            "pqv" to obj.optString("pqv").trim(),
            "allowInsecure" to obj.optString("allowInsecure").trim()
                .ifBlank { obj.optString("insecure").trim() }
        )
        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "vmess")
            put("settings", JSONObject().apply {
                put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", host)
                    put("port", port)
                    put("users", JSONArray().put(JSONObject().apply {
                        put("id", uuid)
                        put("alterId", aid)
                        put("security", scy)
                    }))
                }))
            })
            put("streamSettings", buildStreamSettings(params, defaultSni = host))
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun parseVmessUriStyle(withoutScheme: String, socksPort: Int): String? {
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val authority = mainAndQuery.substringBefore("?")
        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val uuid = decodePart(authority.substring(0, atIdx))
        val (host, port) = splitHostPort(authority.substring(atIdx + 1)) ?: return null
        val remarks = decodePart(fragmentRaw)
            .ifBlank { params["remarks"].orEmpty() }
            .ifBlank { "VMess $host" }
        val aid = params["aid"]?.toIntOrNull() ?: params["alterId"]?.toIntOrNull() ?: 0
        val scy = params["scy"].orEmpty().ifBlank { params["encryption"].orEmpty() }.ifBlank { "auto" }

        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "vmess")
            put("settings", JSONObject().apply {
                put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", host)
                    put("port", port)
                    put("users", JSONArray().put(JSONObject().apply {
                        put("id", uuid)
                        put("alterId", aid)
                        put("security", scy)
                    }))
                }))
            })
            put("streamSettings", buildStreamSettings(params, defaultSni = host))
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun parseShadowsocks(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val mainPart = mainAndQuery.substringBefore("?")
        val remarks = decodePart(fragmentRaw).ifBlank { "SS Server" }

        val decodedUser: String
        val hostPortRaw: String
        if (mainPart.contains("@")) {
            val atIdx = mainPart.lastIndexOf('@')
            val userPart = mainPart.substring(0, atIdx)
            hostPortRaw = mainPart.substring(atIdx + 1)
            decodedUser = if (userPart.contains(":")) {
                decodePart(userPart)
            } else {
                decodeBase64Flexible(userPart) ?: decodePart(userPart)
            }
        } else {
            val fullDecoded = decodeBase64Flexible(mainPart) ?: return null
            val atIdx = fullDecoded.lastIndexOf('@')
            if (atIdx <= 0) return null
            decodedUser = fullDecoded.substring(0, atIdx)
            hostPortRaw = fullDecoded.substring(atIdx + 1)
        }

        val colonIdx = decodedUser.indexOf(':')
        if (colonIdx <= 0) return null
        val method = decodedUser.substring(0, colonIdx).trim()
        val password = decodedUser.substring(colonIdx + 1)
        val (host, port) = splitHostPort(hostPortRaw) ?: return null

        val pluginRaw = params["plugin"].orEmpty()
        val streamSettings = buildShadowsocksStreamSettings(pluginRaw, params, host)

        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "shadowsocks")
            put("settings", JSONObject().apply {
                put("servers", JSONArray().put(JSONObject().apply {
                    put("address", host)
                    put("port", port)
                    put("method", method)
                    put("password", password)
                }))
            })
            put("streamSettings", streamSettings)
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun buildShadowsocksStreamSettings(
        pluginRaw: String,
        params: Map<String, String>,
        defaultHost: String
    ): JSONObject {
        if (pluginRaw.contains("v2ray-plugin", ignoreCase = true)) {
            val opts = mutableMapOf<String, String>()
            for (token in pluginRaw.split(";")) {
                val eq = token.indexOf('=')
                if (eq > 0) {
                    opts[token.substring(0, eq).trim().lowercase()] = token.substring(eq + 1).trim()
                } else if (token.trim().equals("tls", ignoreCase = true)) {
                    opts["tls"] = "1"
                }
            }
            val mode = opts["mode"]?.lowercase().orEmpty().ifBlank { "websocket" }
            val network = if (mode == "grpc") "grpc" else "ws"
            val security = if (opts.containsKey("tls")) "tls" else "none"
            val merged = mutableMapOf(
                "type" to network,
                "security" to security,
                "host" to opts["host"].orEmpty(),
                "path" to opts["path"].orEmpty(),
                "sni" to opts["host"].orEmpty().ifBlank { defaultHost },
                "serviceName" to opts["serviceName"].orEmpty().ifBlank { opts["servicename"].orEmpty() }
            )
            return buildStreamSettings(merged, defaultSni = defaultHost)
        }

        if (!params["type"].isNullOrBlank() || !params["security"].isNullOrBlank()) {
            return buildStreamSettings(params, defaultSni = defaultHost)
        }

        return JSONObject().apply {
            put("network", "tcp")
            put("security", "none")
        }
    }

    /**
     * Converts `hysteria2://auth@host:port/?sni=...&obfs=salamander&obfs-password=...&insecure=1#remarks`
     * (and `hy2://`) into native Xray-core 26.x `hysteria` (version 2) outbound JSON.
     */
    private fun parseHysteria2(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val authority = mainAndQuery.substringBefore("?")

        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val auth = decodePart(authority.substring(0, atIdx))
        val hostPortSegment = authority.substring(atIdx + 1).substringBefore("/")
        // Handle optional port-hopping lists like `host:443,8000-9000` by taking the first valid port
        val (host, port) = splitHostPortFlexible(hostPortSegment) ?: return null
        val remarks = decodePart(fragmentRaw).ifBlank { "Hysteria2 $host" }

        val sni = params["sni"].orEmpty()
            .ifBlank { params["peer"].orEmpty() }
            .ifBlank { host }
        val insecureVal = params["insecure"]?.lowercase().orEmpty()
            .ifBlank { params["allowInsecure"]?.lowercase().orEmpty() }
        val allowInsecure = insecureVal == "1" || insecureVal == "true"

        val tlsSettings = JSONObject().apply {
            if (sni.isNotBlank()) put("serverName", sni)
            put("alpn", JSONArray(listOf("h3")))
            if (allowInsecure) put("allowInsecure", true)
            params["fp"]?.takeIf { it.isNotBlank() }?.let { put("fingerprint", it) }
        }

        val hysteriaSettings = JSONObject().apply {
            put("version", 2)
            put("auth", auth)
            params["up"]?.takeIf { it.isNotBlank() }?.let { put("up", it) }
            params["down"]?.takeIf { it.isNotBlank() }?.let { put("down", it) }
        }

        val streamSettings = JSONObject().apply {
            put("network", "hysteria")
            put("security", "tls")
            put("tlsSettings", tlsSettings)
            put("hysteriaSettings", hysteriaSettings)

            val obfs = params["obfs"]?.trim()?.lowercase().orEmpty()
            val obfsPass = params["obfs-password"].orEmpty()
            if (obfs == "salamander" && obfsPass.isNotBlank()) {
                put("finalmask", JSONObject().apply {
                    put("udp", JSONArray().put(JSONObject().apply {
                        put("type", "salamander")
                        put("settings", JSONObject().put("password", obfsPass))
                    }))
                })
            }
        }

        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "hysteria")
            put("settings", JSONObject().apply {
                put("version", 2)
                put("address", host)
                put("port", port)
            })
            put("streamSettings", streamSettings)
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    /**
     * Converts `wireguard://privateKey@host:port?publickey=...&address=172.16.0.2/32&reserved=1,2,3&mtu=1280#remarks`
     * (and `wg://`) into native Xray-core `wireguard` outbound JSON with `noKernelTun: true`.
     */
    private fun parseWireGuard(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val mainAndQuery = withoutScheme.substringBefore("#")
        val queryRaw = mainAndQuery.substringAfter("?", "")
        val params = parseQuery(queryRaw)
        val authority = mainAndQuery.substringBefore("?")

        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) return null
        val secretKey = decodePart(authority.substring(0, atIdx))
        val (host, port) = splitHostPort(authority.substring(atIdx + 1)) ?: return null
        val publicKey = params["publickey"].orEmpty()
            .ifBlank { params["publicKey"].orEmpty() }
            .ifBlank { params["pbk"].orEmpty() }
        if (secretKey.isBlank() || publicKey.isBlank()) return null

        val remarks = decodePart(fragmentRaw).ifBlank { "WireGuard $host" }
        val localAddresses = params["address"].orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("172.16.0.2/32") }

        val reserved = params["reserved"].orEmpty()
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..255 }

        val peerObj = JSONObject().apply {
            put("publicKey", publicKey)
            put("endpoint", if (host.contains(":")) "[$host]:$port" else "$host:$port")
            params["presharedkey"]?.takeIf { it.isNotBlank() }?.let { put("preSharedKey", it) }
            params["psk"]?.takeIf { it.isNotBlank() }?.let { put("preSharedKey", it) }
            put("allowedIPs", JSONArray(listOf("0.0.0.0/0", "::/0")))
        }

        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "wireguard")
            put("settings", JSONObject().apply {
                put("secretKey", secretKey)
                put("address", JSONArray(localAddresses))
                put("peers", JSONArray().put(peerObj))
                if (reserved.size == 3) put("reserved", JSONArray(reserved))
                params["mtu"]?.toIntOrNull()?.takeIf { it in 576..1500 }?.let { put("mtu", it) }
                put("noKernelTun", true)
            })
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    /**
     * Converts `socks://[user:pass@|base64(user:pass)@]host:port#remarks` (and `socks5://`)
     * into native Xray-core `socks` outbound JSON.
     */
    private fun parseSocks(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val authority = withoutScheme.substringBefore("#").substringBefore("?")
        val remarks = decodePart(fragmentRaw).ifBlank { "SOCKS5 Server" }

        var hostPortRaw = authority
        var username: String? = null
        var password: String? = null

        val atIdx = authority.lastIndexOf('@')
        if (atIdx > 0) {
            val userInfoRaw = authority.substring(0, atIdx)
            hostPortRaw = authority.substring(atIdx + 1)
            val decoded = if (userInfoRaw.contains(":")) {
                decodePart(userInfoRaw)
            } else {
                decodeBase64Flexible(userInfoRaw) ?: decodePart(userInfoRaw)
            }
            val colon = decoded.indexOf(':')
            if (colon > 0) {
                username = decoded.substring(0, colon)
                password = decoded.substring(colon + 1)
            } else if (decoded.isNotEmpty()) {
                username = decoded
            }
        }

        val (host, port) = splitHostPort(hostPortRaw) ?: return null
        val serverObj = JSONObject().apply {
            put("address", host)
            put("port", port)
            if (!username.isNullOrEmpty()) {
                put("users", JSONArray().put(JSONObject().apply {
                    put("user", username)
                    put("pass", password.orEmpty())
                }))
            }
        }
        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "socks")
            put("settings", JSONObject().put("servers", JSONArray().put(serverObj)))
            put("streamSettings", JSONObject().apply {
                put("network", "tcp")
                put("security", "none")
            })
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    internal fun buildStreamSettings(params: Map<String, String>, defaultSni: String): JSONObject {
        val rawType = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
        val network = when (rawType) {
            "raw" -> "tcp"
            "splithttp" -> "xhttp"
            "mkcp" -> "kcp"
            "websocket" -> "ws"
            "h2" -> "http"
            else -> rawType
        }
        val security = params["security"]?.lowercase().orEmpty().ifBlank { "none" }
        val hostHeader = params["host"].orEmpty()
        val rawPath = params["path"].orEmpty()
        val ed = params["ed"].orEmpty().trim()
        val path = if (network == "ws" && ed.isNotEmpty() && !rawPath.contains("ed=")) {
            val base = rawPath.ifBlank { "/" }
            val sep = if (base.contains("?")) "&" else "?"
            "$base${sep}ed=$ed"
        } else {
            rawPath
        }
        val sni = params["sni"].orEmpty()
            .ifBlank { params["peer"].orEmpty() }
            .ifBlank { params["servername"].orEmpty() }
            .ifBlank { hostHeader.substringBefore(",").ifBlank { defaultSni } }
        val fp = params["fp"].orEmpty()
        val alpnRaw = params["alpn"].orEmpty()
        val insecureFlag = params["allowInsecure"]?.lowercase().orEmpty()
            .ifBlank { params["insecure"]?.lowercase().orEmpty() }

        return JSONObject().apply {
            put("network", network)
            put("security", security)

            when (security) {
                "tls" -> put("tlsSettings", JSONObject().apply {
                    if (sni.isNotBlank()) put("serverName", sni)
                    if (fp.isNotBlank()) put("fingerprint", fp)
                    val alpn = alpnRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (alpn.isNotEmpty()) put("alpn", JSONArray(alpn))
                    if (insecureFlag == "1" || insecureFlag == "true") put("allowInsecure", true)
                })
                "reality" -> put("realitySettings", JSONObject().apply {
                    if (sni.isNotBlank()) put("serverName", sni)
                    put("fingerprint", fp.ifBlank { "chrome" })
                    params["pbk"]?.takeIf { it.isNotBlank() }?.let { put("publicKey", it) }
                    params["sid"]?.takeIf { it.isNotBlank() }?.let { put("shortId", it) }
                    params["spx"]?.takeIf { it.isNotBlank() }?.let { put("spiderX", it) }
                    params["pqv"]?.takeIf { it.isNotBlank() }?.let { put("mldsa65Verify", it) }
                })
            }

            when (network) {
                "ws" -> put("wsSettings", JSONObject().apply {
                    if (path.isNotBlank()) put("path", path)
                    if (hostHeader.isNotBlank()) {
                        put("headers", JSONObject().put("Host", hostHeader))
                    }
                })
                "httpupgrade" -> put("httpupgradeSettings", JSONObject().apply {
                    if (path.isNotBlank()) put("path", path)
                    if (hostHeader.isNotBlank()) put("host", hostHeader)
                })
                "xhttp" -> put("xhttpSettings", JSONObject().apply {
                    if (path.isNotBlank()) put("path", path)
                    if (hostHeader.isNotBlank()) put("host", hostHeader)
                    params["mode"]?.takeIf { it.isNotBlank() }?.let { put("mode", it) }
                    params["extra"]?.takeIf { it.isNotBlank() }?.let { extraRaw ->
                        runCatching { put("extra", JSONObject(extraRaw)) }
                    }
                })
                "grpc" -> put("grpcSettings", JSONObject().apply {
                    val sn = params["serviceName"].orEmpty().ifBlank { path }
                    if (sn.isNotBlank()) put("serviceName", sn)
                    params["authority"]?.takeIf { it.isNotBlank() }?.let { put("authority", it) }
                    if (params["mode"] == "multi") put("multiMode", true)
                })
                "kcp" -> put("kcpSettings", JSONObject().apply {
                    val headerType = params["headerType"]?.lowercase().orEmpty().ifBlank { "none" }
                    put("header", JSONObject().put("type", headerType))
                    params["seed"]?.takeIf { it.isNotBlank() }?.let { put("seed", it) }
                    params["mtu"]?.toIntOrNull()?.takeIf { it in 576..1460 }?.let { put("mtu", it) }
                    params["tti"]?.toIntOrNull()?.takeIf { it in 10..100 }?.let { put("tti", it) }
                })
                "http" -> put("httpSettings", JSONObject().apply {
                    if (path.isNotBlank()) put("path", path)
                    val hosts = hostHeader.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (hosts.isNotEmpty()) put("host", JSONArray(hosts))
                })
                "tcp" -> {
                    val headerType = params["headerType"]?.lowercase().orEmpty()
                    if (headerType == "http") {
                        put("tcpSettings", JSONObject().apply {
                            put("header", JSONObject().apply {
                                put("type", "http")
                                put("request", JSONObject().apply {
                                    put("path", JSONArray(listOf(path.ifBlank { "/" })))
                                    if (hostHeader.isNotBlank()) {
                                        put("headers", JSONObject().put("Host", JSONArray(hostHeader.split(",").map { it.trim() })))
                                    }
                                })
                            })
                        })
                    }
                }
            }
        }
    }

    internal fun wrapInXrayConfig(remarks: String, proxyOutbound: JSONObject, socksPort: Int): String {
        val httpPort = if (socksPort in 1..65534) socksPort + 1 else 10809
        val sniffing = JSONObject().apply {
            put("enabled", true)
            put("routeOnly", true)
            put("destOverride", JSONArray(listOf("http", "tls", "quic")))
        }
        val config = JSONObject().apply {
            put("remarks", remarks)
            put("log", JSONObject().put("loglevel", "warning"))
            put("dns", JSONObject().apply {
                put("queryStrategy", "UseIP")
                put("servers", JSONArray().apply {
                    put("1.1.1.1")
                    put("8.8.8.8")
                })
            })
            put("inbounds", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "socks")
                    put("listen", "127.0.0.1")
                    put("port", socksPort)
                    put("protocol", "socks")
                    put("settings", JSONObject().apply {
                        put("auth", "noauth")
                        put("udp", true)
                    })
                    put("sniffing", sniffing)
                })
                put(JSONObject().apply {
                    put("tag", "http")
                    put("listen", "127.0.0.1")
                    put("port", httpPort)
                    put("protocol", "http")
                    put("settings", JSONObject())
                    put("sniffing", sniffing)
                })
            })
            put("outbounds", JSONArray().apply {
                put(proxyOutbound)
                put(JSONObject().apply {
                    put("tag", "direct")
                    put("protocol", "freedom")
                })
                put(JSONObject().apply {
                    put("tag", "block")
                    put("protocol", "blackhole")
                })
            })
            put("routing", JSONObject().apply {
                put("domainStrategy", "IPIfNonMatch")
                put("rules", JSONArray())
            })
        }
        return config.toString(2)
    }

    private fun parseQuery(queryRaw: String): Map<String, String> {
        if (queryRaw.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in queryRaw.split("&")) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            if (idx <= 0) {
                result[decodePart(pair)] = ""
            } else {
                val key = decodePart(pair.substring(0, idx))
                val value = decodePart(pair.substring(idx + 1))
                result[key] = value
            }
        }
        return result
    }

    private fun splitHostPortFlexible(rawHostPort: String): Pair<String, Int>? {
        val direct = splitHostPort(rawHostPort)
        if (direct != null) return direct
        // Handle Hysteria2 port-hopping syntax `host:443,8000-9000`
        val cleaned = rawHostPort.trim().substringBefore("/").substringBefore(",")
        val base = cleaned.substringBefore("-")
        return splitHostPort(base)
    }

    private fun splitHostPort(rawHostPort: String): Pair<String, Int>? {
        val cleaned = rawHostPort.trim().substringBefore("/")
        return if (cleaned.startsWith("[")) {
            val closeBracket = cleaned.indexOf(']')
            if (closeBracket <= 1) return null
            val host = cleaned.substring(1, closeBracket)
            val portStr = cleaned.substring(closeBracket + 1).removePrefix(":")
            val port = portStr.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            host to port
        } else {
            val colonIdx = cleaned.lastIndexOf(':')
            if (colonIdx <= 0) return null
            val host = cleaned.substring(0, colonIdx).trim()
            val port = cleaned.substring(colonIdx + 1).trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (host.isEmpty()) null else host to port
        }
    }

    private fun decodePart(value: String): String {
        return try {
            Uri.decode(value)
        } catch (_: Exception) {
            value
        }
    }

    internal fun decodeBase64Flexible(raw: String): String? {
        val cleaned = raw
            .replace("\uFEFF", "")
            .replace("\n", "")
            .replace("\r", "")
            .replace("\t", "")
            .replace(" ", "")
            .trim()
        if (cleaned.length < 4) return null
        if (!cleaned.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' || it == '-' || it == '_' }) {
            return null
        }

        val normalized = cleaned.replace('-', '+').replace('_', '/')
        val padLen = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(padLen)

        return try {
            val bytes = Base64.decode(padded, Base64.DEFAULT)
            String(bytes, Charsets.UTF_8).replace("\uFEFF", "").trim()
        } catch (_: Exception) {
            try {
                val bytes = Base64.decode(cleaned, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                String(bytes, Charsets.UTF_8).replace("\uFEFF", "").trim()
            } catch (_: Exception) {
                null
            }
        }
    }
}
