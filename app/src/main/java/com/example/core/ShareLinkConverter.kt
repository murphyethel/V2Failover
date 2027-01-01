package com.example.core

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts standard v2rayNG share links (vless://, vmess://, trojan://, ss://)
 * into clean, self-contained Xray JSON configurations runnable by libXray.
 */
object ShareLinkConverter {

    private val SUPPORTED_SCHEMES = listOf("vless://", "vmess://", "trojan://", "ss://")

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
        val b64 = link.substringAfter("://").substringBefore("#").trim()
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
        val sni = obj.optString("sni").trim().ifBlank { obj.optString("host").trim() }

        val params = mutableMapOf<String, String>(
            "type" to net,
            "security" to if (tlsVal == "tls" || tlsVal == "reality") tlsVal else "none",
            "host" to obj.optString("host").trim(),
            "path" to obj.optString("path").trim(),
            "headerType" to obj.optString("type").trim(),
            "sni" to sni,
            "fp" to obj.optString("fp").trim(),
            "alpn" to obj.optString("alpn").trim(),
            "serviceName" to obj.optString("path").trim()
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

    private fun parseShadowsocks(link: String, socksPort: Int): String? {
        val withoutScheme = link.substringAfter("://")
        val fragmentRaw = withoutScheme.substringAfter("#", "")
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")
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
            put("streamSettings", JSONObject().apply {
                put("network", "tcp")
                put("security", "none")
            })
        }
        return wrapInXrayConfig(remarks, outbound, socksPort)
    }

    private fun buildStreamSettings(params: Map<String, String>, defaultSni: String): JSONObject {
        val rawType = params["type"]?.lowercase().orEmpty().ifBlank { "tcp" }
        val network = when (rawType) {
            "raw" -> "tcp"
            "splithttp" -> "xhttp"
            else -> rawType
        }
        val security = params["security"]?.lowercase().orEmpty().ifBlank { "none" }
        val hostHeader = params["host"].orEmpty()
        val path = params["path"].orEmpty()
        val sni = params["sni"].orEmpty().ifBlank { hostHeader.substringBefore(",").ifBlank { defaultSni } }
        val fp = params["fp"].orEmpty()
        val alpnRaw = params["alpn"].orEmpty()

        return JSONObject().apply {
            put("network", network)
            put("security", security)

            when (security) {
                "tls" -> put("tlsSettings", JSONObject().apply {
                    if (sni.isNotBlank()) put("serverName", sni)
                    if (fp.isNotBlank()) put("fingerprint", fp)
                    val alpn = alpnRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (alpn.isNotEmpty()) put("alpn", JSONArray(alpn))
                    val insecure = params["allowInsecure"]?.lowercase()
                    if (insecure == "1" || insecure == "true") put("allowInsecure", true)
                })
                "reality" -> put("realitySettings", JSONObject().apply {
                    if (sni.isNotBlank()) put("serverName", sni)
                    put("fingerprint", fp.ifBlank { "chrome" })
                    params["pbk"]?.takeIf { it.isNotBlank() }?.let { put("publicKey", it) }
                    params["sid"]?.takeIf { it.isNotBlank() }?.let { put("shortId", it) }
                    params["spx"]?.takeIf { it.isNotBlank() }?.let { put("spiderX", it) }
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

    private fun wrapInXrayConfig(remarks: String, proxyOutbound: JSONObject, socksPort: Int): String {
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
