package com.example.core

import org.json.JSONArray
import org.json.JSONObject

data class ParsedServer(
    val remarks: String,
    val rawJson: String,
    val meta: ServerMeta,
    val inspection: ConfigInspection
)

object SubscriptionParser {

    private val WRAPPER_ARRAY_KEYS = listOf("configs", "servers", "profiles", "data", "items", "result", "proxies")
    private val WRAPPER_CONFIG_KEYS = listOf("config", "json", "xray", "xrayConfig")

    /**
     * Parses raw text from clipboard, file, or HTTP subscription body.
     * Supports:
     * 1. Single Custom Xray JSON object (including wrapper objects with "config" / "configs" / "servers" / "data")
     * 2. JSON array of Custom Xray JSON objects, stringified JSON, or share links
     * 3. Concatenated multi-line JSON objects or NDJSON
     * 4. Standard v2rayNG share links (vless://, vmess://, trojan://, ss://)
     * 5. Base64 / URL-safe Base64 / unpadded Base64 / double-Base64 wrapping any of the above
     */
    fun parse(rawInput: String, fallbackSocksPort: Int = 10808): List<ParsedServer> {
        val cleaned = stripBomAndInvisible(rawInput).trim()
        if (cleaned.isEmpty()) return emptyList()

        return parseRecursive(cleaned, fallbackSocksPort, depth = 0)
    }

    private fun parseRecursive(text: String, fallbackSocksPort: Int, depth: Int): List<ParsedServer> {
        if (depth > 2) return emptyList()
        val t = stripBomAndInvisible(text).trim()
        if (t.isEmpty()) return emptyList()

        // 1. JSON array or single JSON object
        val directJson = tryParseJsonOrArray(t, fallbackSocksPort)
        if (directJson.isNotEmpty()) return directJson

        // 2. Concatenated multi-line or single-line JSON objects (e.g. `{...}\n{...}`)
        if (t.contains("{") && t.contains("}")) {
            val streamParsed = parseJsonObjectStream(t, fallbackSocksPort)
            if (streamParsed.isNotEmpty()) return streamParsed
        }

        // 3. Plain-text share links (vless://, vmess://, trojan://, ss://, hysteria2://, hy2://, wireguard://, wg://, socks://, socks5://)
        val links = parseShareLinks(t, fallbackSocksPort)
        if (links.isNotEmpty()) return links

        // 4. Clash / Mihomo YAML `proxies:` blocks
        if (ClashYamlParser.looksLikeClashYaml(t)) {
            val clashParsed = ClashYamlParser.parse(t, fallbackSocksPort).mapNotNull { xrayJson ->
                runCatching {
                    val insp = CustomConfigPatcher.inspect(xrayJson, fallbackSocksPort)
                    ParsedServer(insp.remarks, xrayJson, CountryExtractor.parseMeta(insp.remarks), insp)
                }.getOrNull()
            }
            if (clashParsed.isNotEmpty()) return clashParsed
        }

        // 5. Base64 / URL-safe Base64 / unpadded Base64 decoding
        val decoded = ShareLinkConverter.decodeBase64Flexible(t)
        if (decoded != null && decoded != t && looksPrintable(decoded)) {
            return parseRecursive(decoded, fallbackSocksPort, depth + 1)
        }

        return emptyList()
    }

    private fun tryParseJsonOrArray(text: String, fallbackSocksPort: Int): List<ParsedServer> {
        val t = text.trim()
        if (t.startsWith("[")) {
            return try {
                val arr = JSONArray(t)
                parseJsonArray(arr, fallbackSocksPort)
            } catch (_: Exception) {
                emptyList()
            }
        }
        if (t.startsWith("{")) {
            // org.json.JSONObject silently ignores trailing objects (`{...}\n{...}`),
            // so only treat as a single object when no non-whitespace follows its closing brace.
            val firstEnd = findMatchingBraceEnd(t, 0)
            if (firstEnd != null && t.substring(firstEnd + 1).isNotBlank()) {
                return emptyList()
            }
            return try {
                val (obj, _) = CustomConfigPatcher.parseJsonSafely(t)
                parseSingleJsonObject(obj, fallbackSocksPort)
            } catch (_: Exception) {
                emptyList()
            }
        }
        return emptyList()
    }

    private fun findMatchingBraceEnd(text: String, start: Int): Int? {
        var depth = 0
        var inString = false
        var escape = false
        var j = start
        while (j < text.length) {
            val c = text[j]
            if (inString) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return j
                    }
                }
            }
            j++
        }
        return null
    }

    private fun parseJsonArray(arr: JSONArray, fallbackSocksPort: Int): List<ParsedServer> {
        val out = mutableListOf<ParsedServer>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) ?: continue
            when (item) {
                is JSONObject -> {
                    out.addAll(parseSingleJsonObject(item, fallbackSocksPort))
                }
                is String -> {
                    val s = item.trim()
                    if (s.startsWith("{") || s.startsWith("[")) {
                        out.addAll(tryParseJsonOrArray(s, fallbackSocksPort))
                    } else if (ShareLinkConverter.isSupportedLink(s)) {
                        buildFromShareLink(s, fallbackSocksPort)?.let { out.add(it) }
                    }
                }
            }
        }
        return out
    }

    private fun parseSingleJsonObject(obj: JSONObject, fallbackSocksPort: Int): List<ParsedServer> {
        // Check if this is a wrapper around a list of configs/servers
        for (key in WRAPPER_ARRAY_KEYS) {
            val nestedArr = obj.optJSONArray(key)
            if (nestedArr != null && nestedArr.length() > 0) {
                val nested = parseJsonArray(nestedArr, fallbackSocksPort)
                if (nested.isNotEmpty()) return nested
            }
        }

        // Check if this is a wrapper holding an inner config object/string (preserving remarks if outer has it)
        val outerRemarks = obj.optString("remarks").trim()
            .ifBlank { obj.optString("name").trim() }
            .ifBlank { obj.optString("title").trim() }

        if (!obj.has("outbounds")) {
            for (key in WRAPPER_CONFIG_KEYS) {
                val nestedObj = obj.optJSONObject(key)
                if (nestedObj != null) {
                    if (outerRemarks.isNotBlank() && nestedObj.optString("remarks").isBlank()) {
                        nestedObj.put("remarks", outerRemarks)
                    }
                    val res = parseSingleJsonObject(nestedObj, fallbackSocksPort)
                    if (res.isNotEmpty()) return res
                }
                val nestedStr = obj.optString(key).trim()
                if (nestedStr.startsWith("{") || nestedStr.startsWith("[") || ShareLinkConverter.isSupportedLink(nestedStr)) {
                    val res = parseRecursive(nestedStr, fallbackSocksPort, depth = 1)
                    if (res.isNotEmpty()) {
                        return if (outerRemarks.isNotBlank() && res.size == 1 && res[0].remarks == "Custom Server") {
                            val patchedObj = JSONObject(res[0].rawJson).apply { put("remarks", outerRemarks) }
                            val str = patchedObj.toString(2)
                            val insp = CustomConfigPatcher.inspect(str, fallbackSocksPort)
                            listOf(ParsedServer(insp.remarks, str, CountryExtractor.parseMeta(insp.remarks), insp))
                        } else {
                            res
                        }
                    }
                }
            }
            // Reject unrelated JSON objects (like API error responses `{"error": "unauthorized"}`)
            if (!obj.has("inbounds") && !obj.has("routing")) {
                return emptyList()
            }
        }

        return try {
            if (outerRemarks.isNotBlank() && obj.optString("remarks").isBlank()) {
                obj.put("remarks", outerRemarks)
            }
            val normalized = obj.toString(2)
            val insp = CustomConfigPatcher.inspect(normalized, fallbackSocksPort)
            listOf(ParsedServer(insp.remarks, normalized, CountryExtractor.parseMeta(insp.remarks), insp))
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Extracts multiple consecutive JSON objects from text (both single-line NDJSON and pretty-printed).
     */
    private fun parseJsonObjectStream(text: String, fallbackSocksPort: Int): List<ParsedServer> {
        val result = mutableListOf<ParsedServer>()
        var i = 0
        val len = text.length
        while (i < len) {
            val start = text.indexOf('{', i)
            if (start < 0) break

            var depth = 0
            var inString = false
            var escape = false
            var end = -1

            var j = start
            while (j < len) {
                val c = text[j]
                if (inString) {
                    if (escape) {
                        escape = false
                    } else if (c == '\\') {
                        escape = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                end = j
                                break
                            }
                        }
                    }
                }
                j++
            }

            if (end > start) {
                val slice = text.substring(start, end + 1)
                try {
                    val (obj, _) = CustomConfigPatcher.parseJsonSafely(slice)
                    result.addAll(parseSingleJsonObject(obj, fallbackSocksPort))
                } catch (_: Exception) {
                    // Skip broken object and continue scanning
                }
                i = end + 1
            } else {
                break
            }
        }
        return result
    }

    private fun parseShareLinks(text: String, fallbackSocksPort: Int): List<ParsedServer> {
        return text.lineSequence()
            .map { it.trim() }
            .filter { ShareLinkConverter.isSupportedLink(it) }
            .mapNotNull { buildFromShareLink(it, fallbackSocksPort) }
            .toList()
    }

    private fun buildFromShareLink(link: String, fallbackSocksPort: Int): ParsedServer? {
        val xrayJson = ShareLinkConverter.convertToXrayJson(link, fallbackSocksPort) ?: return null
        return try {
            val insp = CustomConfigPatcher.inspect(xrayJson, fallbackSocksPort)
            ParsedServer(insp.remarks, xrayJson, CountryExtractor.parseMeta(insp.remarks), insp)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Produces a helpful Russian diagnostic explaining why a subscription response could not be parsed.
     */
    fun describeUnrecognized(rawInput: String): String {
        val t = stripBomAndInvisible(rawInput).trim()
        val lower = t.lowercase()
        val decoded = ShareLinkConverter.decodeBase64Flexible(t)
        val probeText = if (decoded != null && looksPrintable(decoded)) decoded.lowercase() else lower

        return when {
            t.isEmpty() ->
                "Сервер подписки вернул пустой ответ."
            lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.contains("<body") ->
                "По ссылке открылась HTML-страница вместо подписки (возможна защита, редирект или неверный URL)."
            probeText.contains("proxies:") && (probeText.contains("server:") || probeText.contains("port:")) ->
                "Обнаружен Clash/Mihomo YAML, но не удалось разобрать прокси. Проверьте, что в proxies: есть записи vless/vmess/trojan/ss/hysteria2/socks5."
            probeText.contains("tuic://") || probeText.contains("ssr://") ->
                "В ответе найдены только ссылки tuic/ssr — эти протоколы не поддерживаются встроенным ядром libXray 26.6.27. Используйте vless, vmess, trojan, ss, hysteria2, wireguard, socks5 или Custom JSON."
            lower.startsWith("http://") || lower.startsWith("https://") ->
                "Вы вставили ссылку во вкладку JSON — переключитесь на вкладку «URL» или нажмите «Импортировать» ещё раз."
            else ->
                "Не удалось распознать формат подписки (получено ${t.length} симв.). Поддерживаются Custom Xray JSON, массивы JSON, NDJSON, Base64, Clash YAML и ссылки vless/vmess/trojan/ss/hysteria2/hy2/wireguard/wg/socks5."
        }
    }

    private fun stripBomAndInvisible(text: String): String {
        return text
            .replace("\uFEFF", "")
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
    }

    private fun looksPrintable(s: String): Boolean {
        if (s.isEmpty()) return false
        val sample = s.take(200)
        val printable = sample.count { it == '\n' || it == '\r' || it == '\t' || it.code >= 32 }
        return printable.toFloat() / sample.length >= 0.85f
    }
}
