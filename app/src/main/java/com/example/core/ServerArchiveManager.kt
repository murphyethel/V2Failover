package com.example.core

import com.example.data.db.CustomServerEntity
import java.security.MessageDigest

/**
 * Pure domain helpers for the persistent Archive of removed-from-subscription servers.
 * Handles endpoint fingerprinting (survives server renames), archive eligibility, and
 * dual-condition expiration (elapsed days + consecutive failed checks while online).
 */
object ServerArchiveManager {

    const val DAY_MS = 86_400_000L

    /**
     * Computes a stable SHA-256 fingerprint from the server's actual proxy endpoint
     * (protocol, address, port, credentials, transport & TLS/REALITY parameters),
     * ignoring cosmetic fields such as `remarks`, `inbounds`, and `routing`.
     */
    fun computeEndpointFingerprint(rawJson: String, remarksFallback: String = ""): String {
        val signature = try {
            val (root, _) = CustomConfigPatcher.parseJsonSafely(rawJson)
            val outbounds = root.optJSONArray("outbounds")
            var proxy = outbounds?.optJSONObject(0)
            if (outbounds != null) {
                for (i in 0 until outbounds.length()) {
                    val ob = outbounds.optJSONObject(i) ?: continue
                    val tag = ob.optString("tag")
                    val proto = ob.optString("protocol")
                    if (tag == "proxy") {
                        proxy = ob
                        break
                    }
                    if (proto !in listOf("freedom", "blackhole", "dns") && proxy?.optString("protocol") in listOf("freedom", "blackhole", "dns")) {
                        proxy = ob
                    }
                }
            }
            if (proxy == null) {
                "remarks:${remarksFallback.trim().lowercase()}"
            } else {
                val proto = proxy.optString("protocol").lowercase()
                val settings = proxy.optJSONObject("settings")
                val vnext0 = settings?.optJSONArray("vnext")?.optJSONObject(0)
                val server0 = settings?.optJSONArray("servers")?.optJSONObject(0)
                val user0 = vnext0?.optJSONArray("users")?.optJSONObject(0)

                val addr = vnext0?.optString("address").orEmpty()
                    .ifBlank { server0?.optString("address").orEmpty() }
                    .ifBlank { settings?.optString("address").orEmpty() }
                    .lowercase()
                val port = vnext0?.optInt("port", 0)?.takeIf { it > 0 }
                    ?: server0?.optInt("port", 0)?.takeIf { it > 0 }
                    ?: settings?.optInt("port", 0)?.takeIf { it > 0 }
                    ?: 0
                val auth = user0?.optString("id").orEmpty()
                    .ifBlank { user0?.optString("password").orEmpty() }
                    .ifBlank { server0?.optString("password").orEmpty() }
                    .ifBlank { server0?.optString("method").orEmpty() }
                    .ifBlank { settings?.optString("secretKey").orEmpty() }

                val stream = proxy.optJSONObject("streamSettings")
                val network = stream?.optString("network").orEmpty().lowercase()
                val security = stream?.optString("security").orEmpty().lowercase()
                val path = stream?.optJSONObject("wsSettings")?.optString("path").orEmpty()
                    .ifBlank { stream?.optJSONObject("xhttpSettings")?.optString("path").orEmpty() }
                    .ifBlank { stream?.optJSONObject("grpcSettings")?.optString("serviceName").orEmpty() }
                val sni = stream?.optJSONObject("realitySettings")?.optString("serverName").orEmpty()
                    .ifBlank { stream?.optJSONObject("tlsSettings")?.optString("serverName").orEmpty() }
                val pubKey = stream?.optJSONObject("realitySettings")?.optString("publicKey").orEmpty()
                val shortId = stream?.optJSONObject("realitySettings")?.optString("shortId").orEmpty()

                if (addr.isBlank() && port == 0 && auth.isBlank()) {
                    "remarks:${remarksFallback.trim().lowercase()}"
                } else {
                    listOf(proto, addr, port.toString(), auth, network, security, path, sni, pubKey, shortId)
                        .joinToString("|")
                }
            }
        } catch (_: Exception) {
            "remarks:${remarksFallback.trim().lowercase()}"
        }

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(signature.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * Preserves a server removed from a refreshed subscription when it passed YT+TG,
     * is marked favorite, or is currently active.
     */
    fun shouldArchiveOnRemoval(server: CustomServerEntity): Boolean {
        return (server.lastYoutubeOk == true && server.lastTelegramOk == true) ||
            server.isFavorite ||
            server.isActive
    }

    /**
     * Deletes an archived server only when BOTH elapsed time since last OK
     * AND consecutive failed check count reach the user-configured thresholds.
     * Active and pinned servers are never auto-deleted.
     */
    fun shouldDeleteFromArchive(
        server: CustomServerEntity,
        nowMs: Long,
        deleteAfterDays: Int,
        deleteAfterFails: Int
    ): Boolean {
        if (!server.isArchived || server.isActive || server.isPinnedInArchive) return false
        val safeDays = deleteAfterDays.coerceAtLeast(1)
        val safeFails = deleteAfterFails.coerceAtLeast(1)
        val refMs = server.lastOkMs ?: server.archivedAtMs ?: server.createdAtMs
        val elapsedMs = (nowMs - refMs).coerceAtLeast(0L)
        return elapsedMs >= safeDays * DAY_MS && server.consecutiveArchiveFails >= safeFails
    }
}
