package com.example.core

import com.example.data.db.CustomServerEntity

data class CandidateQueue(
    val activeCountryCode: String?,
    val activeCountryName: String,
    val sameCountry: List<CustomServerEntity>,
    val otherCountries: List<CustomServerEntity>,
    val banned: List<CustomServerEntity>
) {
    val totalEligible: Int get() = sameCountry.size + otherCountries.size
    val nextRecommended: CustomServerEntity?
        get() = sameCountry.firstOrNull() ?: otherCountries.firstOrNull()
}

object FailoverEngine {

    /**
     * Builds the exact same-country-first failover candidate queue for the active server's
     * subscription, excluding the active node and moving temporarily banned nodes aside.
     */
    fun buildQueue(
        activeServer: CustomServerEntity?,
        allServers: List<CustomServerEntity>,
        nowMs: Long = System.currentTimeMillis(),
        requireGemini: Boolean = false
    ): CandidateQueue {
        if (activeServer == null) {
            return CandidateQueue(null, "Не выбрана", emptyList(), emptyList(), emptyList())
        }

        val peers = allServers.filter {
            it.subscriptionId == activeServer.subscriptionId && it.id != activeServer.id
        }

        val banned = peers.filter { it.bannedUntilMs > nowMs }
            .sortedBy { it.bannedUntilMs }

        val eligible = peers.filter { it.bannedUntilMs <= nowMs }
            .sortedWith(
                compareByDescending<CustomServerEntity> {
                    it.lastYoutubeOk == true && it.lastTelegramOk == true && (!requireGemini || it.lastGeminiOk == true)
                }.thenByDescending {
                    if (requireGemini) it.lastGeminiOk == true else (it.lastYoutubeOk == true && it.lastTelegramOk == true)
                }.thenBy {
                    it.lastYoutubeOk == false || it.lastTelegramOk == false || (requireGemini && it.lastGeminiOk == false)
                }.thenByDescending {
                    it.lastGeminiOk == true
                }.thenBy {
                    it.lastTotalLatencyMs ?: Long.MAX_VALUE
                }
            )

        val activeCode = activeServer.countryCode
        val sameCountry = if (activeCode != null) {
            eligible.filter { it.countryCode == activeCode }
        } else {
            emptyList()
        }
        val otherCountries = if (activeCode != null) {
            eligible.filter { it.countryCode != activeCode }
        } else {
            eligible
        }

        return CandidateQueue(
            activeCountryCode = activeCode,
            activeCountryName = CountryExtractor.displayNameForIso(activeCode),
            sameCountry = sameCountry,
            otherCountries = otherCountries,
            banned = banned
        )
    }
}
