package com.example.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight zero-dependency parser for Clash / Mihomo YAML `proxies:` blocks.
 * Converts standard `vless`, `vmess`, `trojan`, `ss`, `hysteria2`, and `socks5` entries
 * into self-contained Xray JSON configs runnable by embedded libXray 26.6.27.
 */
object ClashYamlParser {

    fun looksLikeClashYaml(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("proxies:") &&
            (lower.contains("server:") || lower.contains("server\"")) &&
            lower.contains("type:")
    }

    fun parse(yamlText: String, fallbackSocksPort: Int = 10808): List<String> {
        val lines = yamlText.lines()
        val proxiesStart = lines.indexOfFirst { it.trim() == "proxies:" }
        if (proxiesStart < 0) return emptyList()

        val entries = mutableListOf<String>()
        var currentIndent: Int? = null
        val buffer = StringBuilder()

        fun flushBuffer() {
            val raw = buffer.toString().trim()
            buffer.clear()
            if (raw.isNotEmpty()) entries.add(raw)
        }

        for (idx in (proxiesStart + 1) until lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            // Stop when exiting the `proxies:` top-level section
            if (indent == 0 && !trimmed.startsWith("-") && trimmed.endsWith(":")) {
                flushBuffer()
                break
            }
            if (trimmed.startsWith("-")) {
                val itemIndent = indent
                if (currentIndent == null || itemIndent <= currentIndent) {
                    currentIndent = itemIndent
                    flushBuffer()
                    buffer.append(trimmed.removePrefix("-").trim()).append('\n')
                    continue
                }
            }
            if (currentIndent != null) {
                buffer.append(trimmed).append('\n')
            }
        }
        flushBuffer()

        return entries.mapNotNull { raw ->
            val obj = parseEntryToMap(raw) ?: return@mapNotNull null
            convertEntryToXrayJson(obj, fallbackSocksPort)
        }
    }

    private fun parseEntryToMap(raw: String): JSONObject? {
        val trimmed = raw.trim()
        // Inline flow-style YAML `{name: DE, type: vless, ...}`
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val direct = runCatching { JSONObject(trimmed) }.getOrNull()
            if (direct != null) return direct
            return parseFlowStyleMap(trimmed.substring(1, trimmed.length - 1))
        }
        // Block-style YAML `name: DE\nserver: ...`
        val root = JSONObject()
        var currentSubKey: String? = null
        var currentSubObj: JSONObject? = null
        for (line in trimmed.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val colon = t.indexOf(':')
            if (colon <= 0) continue
            val key = t.substring(0, colon).trim().trim('"', '\'')
            val value = t.substring(colon + 1).trim()
            if (value.isEmpty()) {
                currentSubKey = key
                currentSubObj = JSONObject()
                root.put(key, currentSubObj)
            } else if (currentSubObj != null && currentSubKey in SUB_OBJECT_KEYS && key !in TOP_LEVEL_KEYS) {
                currentSubObj.put(key, unquote(value))
            } else {
                currentSubKey = null
                currentSubObj = null
                if (value.startsWith("{") && value.endsWith("}")) {
                    val nested = runCatching { JSONObject(value) }.getOrNull()
                        ?: parseFlowStyleMap(value.substring(1, value.length - 1))
                    if (nested != null) root.put(key, nested) else root.put(key, unquote(value))
                } else {
                    root.put(key, unquote(value))
                }
            }
        }
        return if (root.has("type") && root.has("server")) root else null
    }

    private fun parseFlowStyleMap(inner: String): JSONObject? {
        val result = JSONObject()
        val pairs = splitTopLevelCommas(inner)
        for (pair in pairs) {
            val colon = pair.indexOf(':')
            if (colon <= 0) continue
            val key = pair.substring(0, colon).trim().trim('"', '\'')
            val rawVal = pair.substring(colon + 1).trim()
            if (rawVal.startsWith("{") && rawVal.endsWith("}")) {
                val nested = parseFlowStyleMap(rawVal.substring(1, rawVal.length - 1))
                if (nested != null) result.put(key, nested)
            } else if (rawVal.startsWith("[") && rawVal.endsWith("]")) {
                val arr = JSONArray()
                splitTopLevelCommas(rawVal.substring(1, rawVal.length - 1)).forEach { item ->
                    val clean = unquote(item.trim())
                    if (clean.isNotEmpty()) arr.put(clean)
                }
                result.put(key, arr)
            } else {
                result.put(key, unquote(rawVal))
            }
        }
        return if (result.has("type") && result.has("server")) result else null
    }

    private fun splitTopLevelCommas(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        var quote: Char? = null
        for (c in s) {
            if (quote != null) {
                cur.append(c)
                if (c == quote) quote = null
            } else {
                when (c) {
                    '"', '\'' -> {
                        quote = c
                        cur.append(c)
                    }
                    '{', '[' -> {
                        depth++
                        cur.append(c)
                    }
                    '}', ']' -> {
                        depth = (depth - 1).coerceAtLeast(0)
                        cur.append(c)
                    }
                    ',' -> if (depth == 0) {
                        out.add(cur.toString())
                        cur.clear()
                    } else {
                        cur.append(c)
                    }
                    else -> cur.append(c)
                }
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun unquote(raw: String): String {
        val t = raw.trim()
        return if ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'"))) {
            t.substring(1, t.length - 1)
        } else {
            t
        }
    }

    private fun convertEntryToXrayJson(obj: JSONObject, socksPort: Int): String? {
        val type = obj.optString("type").trim().lowercase()
        val name = obj.optString("name").trim().ifBlank { type.uppercase() }
        val server = obj.optString("server").trim()
        val port = obj.opt("port")?.toString()?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        if (server.isEmpty()) return null

        val network = obj.optString("network").trim().lowercase().ifBlank { "tcp" }
        val tls = obj.optString("tls").trim().lowercase() == "true"
        val reality = obj.optJSONObject("reality-opts")
        val security = when {
            reality != null -> "reality"
            tls -> "tls"
            else -> "none"
        }
        val sni = obj.optString("servername").trim()
            .ifBlank { obj.optString("sni").trim() }
            .ifBlank { server }
        val fp = obj.optString("client-fingerprint").trim()
        val skipVerify = obj.optString("skip-cert-verify").trim().lowercase() == "true"
        val alpnArr = obj.optJSONArray("alpn")
        val alpn = alpnArr?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotEmpty) }.joinToString(",")
        }.orEmpty()

        val wsOpts = obj.optJSONObject("ws-opts")
        val grpcOpts = obj.optJSONObject("grpc-opts")
        val path = wsOpts?.optString("path").orEmpty()
        val hostHeader = wsOpts?.optJSONObject("headers")?.optString("Host").orEmpty()
        val serviceName = grpcOpts?.optString("grpc-service-name").orEmpty()

        val params = mutableMapOf(
            "type" to network,
            "security" to security,
            "sni" to sni,
            "fp" to fp,
            "alpn" to alpn,
            "allowInsecure" to if (skipVerify) "1" else "",
            "path" to path,
            "host" to hostHeader,
            "serviceName" to serviceName,
            "pbk" to reality?.optString("public-key").orEmpty(),
            "sid" to reality?.optString("short-id").orEmpty()
        )

        val outbound = when (type) {
            "vless" -> {
                val uuid = obj.optString("uuid").trim().ifBlank { return null }
                val flow = obj.optString("flow").trim()
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "vless")
                    put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                        put("address", server)
                        put("port", port)
                        put("users", JSONArray().put(JSONObject().apply {
                            put("id", uuid)
                            put("encryption", "none")
                            if (flow.isNotEmpty()) put("flow", flow)
                        }))
                    })))
                    put("streamSettings", ShareLinkConverter.buildStreamSettings(params, server))
                }
            }
            "vmess" -> {
                val uuid = obj.optString("uuid").trim().ifBlank { return null }
                val aid = obj.opt("alterId")?.toString()?.toIntOrNull() ?: 0
                val cipher = obj.optString("cipher").trim().ifBlank { "auto" }
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "vmess")
                    put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                        put("address", server)
                        put("port", port)
                        put("users", JSONArray().put(JSONObject().apply {
                            put("id", uuid)
                            put("alterId", aid)
                            put("security", cipher)
                        }))
                    })))
                    put("streamSettings", ShareLinkConverter.buildStreamSettings(params, server))
                }
            }
            "trojan" -> {
                val password = obj.optString("password").trim().ifBlank { return null }
                if (params["security"] == "none") params["security"] = "tls"
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "trojan")
                    put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().apply {
                        put("address", server)
                        put("port", port)
                        put("password", password)
                    })))
                    put("streamSettings", ShareLinkConverter.buildStreamSettings(params, server))
                }
            }
            "ss" -> {
                val method = obj.optString("cipher").trim().ifBlank { return null }
                val password = obj.optString("password").trim()
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "shadowsocks")
                    put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().apply {
                        put("address", server)
                        put("port", port)
                        put("method", method)
                        put("password", password)
                    })))
                    put("streamSettings", JSONObject().put("network", "tcp").put("security", "none"))
                }
            }
            "hysteria2", "hy2" -> {
                val password = obj.optString("password").trim().ifBlank { return null }
                val obfs = obj.optString("obfs").trim().lowercase()
                val obfsPass = obj.optString("obfs-password").trim()
                val tlsObj = JSONObject().apply {
                    put("serverName", sni)
                    put("alpn", JSONArray(listOf("h3")))
                    if (skipVerify) put("allowInsecure", true)
                }
                val stream = JSONObject().apply {
                    put("network", "hysteria")
                    put("security", "tls")
                    put("tlsSettings", tlsObj)
                    put("hysteriaSettings", JSONObject().put("version", 2).put("auth", password))
                    if (obfs == "salamander" && obfsPass.isNotEmpty()) {
                        put("finalmask", JSONObject().put("udp", JSONArray().put(JSONObject().apply {
                            put("type", "salamander")
                            put("settings", JSONObject().put("password", obfsPass))
                        })))
                    }
                }
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "hysteria")
                    put("settings", JSONObject().apply {
                        put("version", 2)
                        put("address", server)
                        put("port", port)
                    })
                    put("streamSettings", stream)
                }
            }
            "socks5" -> {
                val user = obj.optString("username").trim()
                val pass = obj.optString("password").trim()
                JSONObject().apply {
                    put("tag", "proxy")
                    put("protocol", "socks")
                    put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().apply {
                        put("address", server)
                        put("port", port)
                        if (user.isNotEmpty()) {
                            put("users", JSONArray().put(JSONObject().put("user", user).put("pass", pass)))
                        }
                    })))
                    put("streamSettings", JSONObject().put("network", "tcp").put("security", "none"))
                }
            }
            else -> return null
        }

        return ShareLinkConverter.wrapInXrayConfig(name, outbound, socksPort)
    }

    private val SUB_OBJECT_KEYS = setOf("ws-opts", "grpc-opts", "reality-opts", "headers", "h2-opts")
    private val TOP_LEVEL_KEYS = setOf(
        "name", "type", "server", "port", "uuid", "password", "cipher", "alterId", "tls",
        "network", "servername", "sni", "client-fingerprint", "skip-cert-verify", "flow",
        "alpn", "udp", "obfs", "obfs-password", "username"
    )
}
