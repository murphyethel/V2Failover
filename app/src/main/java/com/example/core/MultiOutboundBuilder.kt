package com.example.core

import com.example.data.db.CustomServerEntity
import org.json.JSONArray
import org.json.JSONObject

data class CandidateProbeSlot(
    val server: CustomServerEntity,
    val socksPort: Int,
    val inboundTag: String,
    val outboundTag: String
)

data class MultiProbeConfig(
    val configJson: String,
    val slots: List<CandidateProbeSlot>
)

data class VpnConfigWithStandby(
    val configJson: String,
    val standbySlots: List<CandidateProbeSlot>,
    val archiveSlots: List<CandidateProbeSlot> = emptyList()
)

/**
 * Builds valid single-core Xray JSON configurations for:
 * 1. Testing a batch of Custom servers simultaneously inside ONE libXray instance
 *    (each candidate gets its own isolated local SOCKS5 port and tagged outbound).
 * 2. Running an active Android VpnService TUN tunnel alongside optional candidate probe slots.
 */
object MultiOutboundBuilder {

    fun buildBatchProbeConfig(
        candidates: List<CustomServerEntity>,
        basePort: Int = 18100,
        slimRuLists: Boolean = true
    ): MultiProbeConfig {
        val inbounds = JSONArray()
        val outbounds = JSONArray()
        val rules = JSONArray()
        val slots = mutableListOf<CandidateProbeSlot>()

        val usedPorts = HashSet<Int>()

        candidates.forEachIndexed { idx, server ->
            appendCandidateSlot(
                server = server,
                idx = idx,
                prefix = "cand",
                usedPorts = usedPorts,
                fallbackPort = basePort + idx,
                inbounds = inbounds,
                outbounds = outbounds,
                rules = rules
            )?.let { slots.add(it) }
        }

        outbounds.put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
        outbounds.put(JSONObject().put("tag", "block").put("protocol", "blackhole"))

        val root = JSONObject().apply {
            put("log", JSONObject().put("loglevel", "error"))
            put(
                "dns",
                JSONObject().apply {
                    put("servers", JSONArray(listOf("1.1.1.1", "1.0.0.1")))
                    put("queryStrategy", "UseIP")
                }
            )
            put("inbounds", inbounds)
            put("outbounds", outbounds)
            put(
                "routing",
                JSONObject().apply {
                    put("domainStrategy", if (slimRuLists) "AsIs" else "IPOnDemand")
                    put("rules", rules)
                }
            )
        }

        return MultiProbeConfig(root.toString(), slots)
    }

    /**
     * Injects a Layer-3 TUN inbound (using VpnService fd) into the active server's Custom JSON
     * while preserving all original outbounds (xhttp/tls/fragment), dns, and routing rules.
     */
    fun buildVpnConfig(
        rawJson: String,
        socksPortOverride: Int? = null,
        tunMtu: Int = 1500
    ): String = buildVpnConfigWithStandby(
        rawJson = rawJson,
        socksPortOverride = socksPortOverride,
        tunMtu = tunMtu,
        standbyCandidates = emptyList()
    ).configJson

    /**
     * Injects a Layer-3 TUN inbound (using VpnService fd) into the active server's Custom JSON
     * and optionally embeds up to 3 isolated standby candidate outbounds + loopback SOCKS5 ports
     * so background readiness checks never restart Xray or interrupt active VPN traffic.
     */
    fun buildVpnConfigWithStandby(
        rawJson: String,
        socksPortOverride: Int? = null,
        tunMtu: Int = 1500,
        standbyCandidates: List<CustomServerEntity> = emptyList(),
        standbyBasePort: Int = 18300,
        archiveCandidates: List<CustomServerEntity> = emptyList()
    ): VpnConfigWithStandby {
        val (root, _) = CustomConfigPatcher.parseJsonSafely(rawJson)

        val existingInbounds = root.optJSONArray("inbounds") ?: JSONArray()
        val newInbounds = JSONArray()
        val usedPorts = HashSet<Int>()

        // 1. Add Android VpnService TUN inbound
        newInbounds.put(
            JSONObject().apply {
                put("tag", "tun-in")
                put("protocol", "tun")
                put("settings", JSONObject().apply {
                    put("name", "xray0")
                    put("MTU", tunMtu)
                    put("userLevel", 8)
                })
                put("sniffing", JSONObject().apply {
                    put("enabled", true)
                    put("routeOnly", true)
                    put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                })
            }
        )

        // 2. Keep ONE local SOCKS and at most ONE local HTTP inbound (avoid port bind conflicts)
        var hasSocks = false
        var hasHttp = false
        for (i in 0 until existingInbounds.length()) {
            val ib = existingInbounds.optJSONObject(i) ?: continue
            val proto = ib.optString("protocol")
            if (proto == "socks" && !hasSocks) {
                val cloned = JSONObject(ib.toString())
                val resolvedPort = if (socksPortOverride != null && socksPortOverride in 1..65535) {
                    socksPortOverride
                } else {
                    cloned.optInt("port", 10808)
                }
                cloned.put("port", resolvedPort)
                usedPorts.add(resolvedPort)
                newInbounds.put(cloned)
                hasSocks = true
            } else if (proto == "http" && !hasHttp) {
                val cloned = JSONObject(ib.toString())
                val httpPort = cloned.optInt("port", 10809)
                val targetSocks = socksPortOverride ?: 10808
                val resolvedHttp = if (httpPort == targetSocks) {
                    if (targetSocks < 65535) targetSocks + 1 else 10807
                } else {
                    httpPort
                }
                cloned.put("port", resolvedHttp)
                usedPorts.add(resolvedHttp)
                newInbounds.put(cloned)
                hasHttp = true
            }
        }
        if (!hasSocks) {
            val defaultSocks = socksPortOverride ?: 10808
            usedPorts.add(defaultSocks)
            newInbounds.put(
                JSONObject().apply {
                    put("tag", "socks")
                    put("listen", "127.0.0.1")
                    put("port", defaultSocks)
                    put("protocol", "socks")
                    put("settings", JSONObject().apply {
                        put("auth", "noauth")
                        put("udp", true)
                    })
                    put("sniffing", JSONObject().apply {
                        put("enabled", true)
                        put("routeOnly", true)
                        put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                    })
                }
            )
        }

        // Strip unused service sections that can fail port binding or add memory overhead
        for (section in listOf("api", "stats", "policy")) {
            root.remove(section)
        }

        // 3. Clean any empty IP strings in routing rules so Xray never rejects the config
        val cleanActiveRules = JSONArray()
        root.optJSONObject("routing")?.optJSONArray("rules")?.let { rules ->
            for (i in 0 until rules.length()) {
                val rule = rules.optJSONObject(i) ?: continue
                val ipArr = rule.optJSONArray("ip")
                if (ipArr != null) {
                    val validIps = JSONArray()
                    for (j in 0 until ipArr.length()) {
                        val ip = ipArr.optString(j).trim()
                        if (ip.isNotEmpty()) validIps.put(ip)
                    }
                    if (validIps.length() == 0 && rule.optJSONArray("domain") == null && rule.optJSONArray("protocol") == null) {
                        continue
                    }
                    rule.put("ip", validIps)
                }
                cleanActiveRules.put(rule)
            }
        }

        // 4. Append isolated standby candidate outbounds & loopback SOCKS5 inbounds;
        //    prepend their routing rules BEFORE active rules so TUN traffic stays untouched.
        val outbounds = root.optJSONArray("outbounds") ?: JSONArray().also { root.put("outbounds", it) }
        val standbyRules = JSONArray()
        val standbySlots = mutableListOf<CandidateProbeSlot>()
        standbyCandidates.take(3).forEachIndexed { idx, server ->
            appendCandidateSlot(
                server = server,
                idx = idx,
                prefix = "standby",
                usedPorts = usedPorts,
                fallbackPort = standbyBasePort + idx,
                inbounds = newInbounds,
                outbounds = outbounds,
                rules = standbyRules
            )?.let { standbySlots.add(it) }
        }

        val archiveSlots = mutableListOf<CandidateProbeSlot>()
        archiveCandidates.take(2).forEachIndexed { idx, server ->
            appendCandidateSlot(
                server = server,
                idx = idx,
                prefix = "archive",
                usedPorts = usedPorts,
                fallbackPort = standbyBasePort + 10 + idx,
                inbounds = newInbounds,
                outbounds = outbounds,
                rules = standbyRules
            )?.let { archiveSlots.add(it) }
        }

        root.put("inbounds", newInbounds)

        val mergedRules = JSONArray()
        for (i in 0 until standbyRules.length()) {
            mergedRules.put(standbyRules.getJSONObject(i))
        }
        for (i in 0 until cleanActiveRules.length()) {
            mergedRules.put(cleanActiveRules.getJSONObject(i))
        }
        if (standbyRules.length() > 0 || root.has("routing")) {
            val routing = root.optJSONObject("routing") ?: JSONObject().also { root.put("routing", it) }
            routing.put("rules", mergedRules)
        }

        root.put("log", JSONObject().put("loglevel", "warning"))
        return VpnConfigWithStandby(root.toString(), standbySlots, archiveSlots)
    }

    private fun appendCandidateSlot(
        server: CustomServerEntity,
        idx: Int,
        prefix: String,
        usedPorts: MutableSet<Int>,
        fallbackPort: Int,
        inbounds: JSONArray,
        outbounds: JSONArray,
        rules: JSONArray
    ): CandidateProbeSlot? {
        val parsed = runCatching { CustomConfigPatcher.parseJsonSafely(server.rawJson).first }.getOrNull()
            ?: return null

        val serverOutbounds = parsed.optJSONArray("outbounds") ?: return null
        val inTag = "in_${prefix}_${server.id}_$idx"
        val primaryOutTag = "out_${prefix}_${server.id}_$idx"
        val tagMap = mutableMapOf<String, String>()
        var primaryMapped = false

        // Find the proxy outbound & any auxiliary outbound (e.g. fragment) used by dialerProxy
        for (i in 0 until serverOutbounds.length()) {
            val ob = serverOutbounds.optJSONObject(i) ?: continue
            val origTag = ob.optString("tag")
            val proto = ob.optString("protocol")
            when {
                !primaryMapped && (origTag == "proxy" || (i == 0 && proto !in listOf("freedom", "blackhole", "dns"))) -> {
                    tagMap[origTag.ifBlank { "proxy" }] = primaryOutTag
                    primaryMapped = true
                }
                origTag.isNotBlank() && origTag !in listOf("direct", "block") && !tagMap.containsKey(origTag) -> {
                    val auxPrefix = if (prefix == "cand") "aux" else "aux_$prefix"
                    tagMap[origTag] = "${auxPrefix}_${server.id}_${idx}_$origTag"
                }
            }
        }

        if (!primaryMapped) return null

        val port = allocateUniquePort(usedPorts, fallbackPort)

        // Clone and rename candidate outbounds so multiple servers coexist cleanly
        val emittedTags = HashSet<String>()
        for (i in 0 until serverOutbounds.length()) {
            val ob = serverOutbounds.optJSONObject(i) ?: continue
            val origTag = ob.optString("tag").ifBlank { if (i == 0) "proxy" else "" }
            val newTag = tagMap[origTag] ?: continue
            if (!emittedTags.add(newTag)) continue
            val cloned = JSONObject(ob.toString())
            cloned.put("tag", newTag)
            // Rewrite dialerProxy reference if it pointed to this server's fragment outbound
            cloned.optJSONObject("streamSettings")
                ?.optJSONObject("sockopt")
                ?.let { sockopt ->
                    val dp = sockopt.optString("dialerProxy")
                    if (dp.isNotBlank() && tagMap.containsKey(dp)) {
                        sockopt.put("dialerProxy", tagMap[dp])
                    }
                }
            outbounds.put(cloned)
        }

        // Local isolated SOCKS5 inbound for this candidate
        inbounds.put(
            JSONObject().apply {
                put("tag", inTag)
                put("listen", "127.0.0.1")
                put("port", port)
                put("protocol", "socks")
                put("settings", JSONObject().apply {
                    put("auth", "noauth")
                    put("udp", false)
                })
                put("sniffing", JSONObject().apply {
                    put("enabled", true)
                    put("routeOnly", true)
                    put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                })
            }
        )

        // Route inbound strictly through this candidate's outbound
        rules.put(
            JSONObject().apply {
                put("type", "field")
                put("inboundTag", JSONArray().put(inTag))
                put("outboundTag", primaryOutTag)
            }
        )

        return CandidateProbeSlot(server, port, inTag, primaryOutTag)
    }

    private fun allocateUniquePort(used: MutableSet<Int>, fallback: Int): Int {
        repeat(8) {
            val candidate = runCatching { CustomConfigPatcher.findFreePort() }.getOrNull()
            if (candidate != null && candidate in 1024..65535 && used.add(candidate)) {
                return candidate
            }
        }
        var port = fallback.coerceIn(1024, 65500)
        while (!used.add(port) && port < 65530) {
            port++
        }
        return port
    }
}
