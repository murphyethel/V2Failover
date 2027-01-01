package com.example.core

import java.util.Locale

data class ServerMeta(
    val countryCode: String?,
    val countryFlag: String?,
    val countryDisplayName: String,
    val routeGroup: String?
)

object CountryExtractor {

    private fun wordRegex(pattern: String): Regex =
        Regex("""(?:^|[^\p{L}\p{N}_])(?:$pattern)(?:$|[^\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)

    private val namePatterns: List<Pair<String, Regex>> = listOf(
        "US" to wordRegex("""us|usa|united states|сша|америк\p{L}*|new york|nyc|dallas|ashburn|los angeles|miami|seattle|chicago"""),
        "DE" to wordRegex("""de|deu|germany|frankfurt|berlin|munich|германи\p{L}*|франкфурт\p{L}*|берлин\p{L}*"""),
        "NL" to wordRegex("""nl|nld|netherlands|amsterdam|нидерланд\p{L}*|голланди\p{L}*|амстердам\p{L}*"""),
        "FI" to wordRegex("""fi|fin|finland|helsinki|финлянди\p{L}*|хельсинки"""),
        "SE" to wordRegex("""se|swe|sweden|stockholm|швеци\p{L}*|стокгольм\p{L}*"""),
        "GB" to wordRegex("""gb|uk|britain|london|великобритани\p{L}*|англи\p{L}*|лондон\p{L}*"""),
        "FR" to wordRegex("""fr|fra|france|paris|франци\p{L}*|париж\p{L}*"""),
        "PL" to wordRegex("""pl|pol|poland|warsaw|польш\p{L}*|варшав\p{L}*"""),
        "TR" to wordRegex("""tr|tur|turkey|istanbul|турци\p{L}*|стамбул\p{L}*"""),
        "KZ" to wordRegex("""kz|kaz|kazakhstan|almaty|astana|казахстан\p{L}*|алматы|астан\p{L}*"""),
        "EE" to wordRegex("""ee|est|estonia|tallinn|эстони\p{L}*|таллин\p{L}*"""),
        "LV" to wordRegex("""lv|lva|latvia|riga|латви\p{L}*|риг\p{L}*"""),
        "LT" to wordRegex("""lt|ltu|lithuania|vilnius|литв\p{L}*|вильнюс\p{L}*"""),
        "CH" to wordRegex("""ch|che|switzerland|zurich|швейцари\p{L}*|цюрих\p{L}*"""),
        "AT" to wordRegex("""at|aut|austria|vienna|австри\p{L}*|вен\p{L}*"""),
        "IT" to wordRegex("""it|ita|italy|milan|rome|итали\p{L}*|милан\p{L}*|рим\p{L}*"""),
        "ES" to wordRegex("""es|esp|spain|madrid|испани\p{L}*|мадрид\p{L}*"""),
        "CZ" to wordRegex("""cz|cze|czech|prague|чехи\p{L}*|праг\p{L}*"""),
        "RO" to wordRegex("""ro|rou|romania|bucharest|румыни\p{L}*|бухарест\p{L}*"""),
        "BG" to wordRegex("""bg|bgr|bulgaria|sofia|болгари\p{L}*|софи\p{L}*"""),
        "NO" to wordRegex("""no|nor|norway|oslo|норвеги\p{L}*|осло"""),
        "DK" to wordRegex("""dk|dnk|denmark|copenhagen|дани\p{L}*|копенгаген\p{L}*"""),
        "JP" to wordRegex("""jp|jpn|japan|tokyo|япони\p{L}*|токио"""),
        "SG" to wordRegex("""sg|sgp|singapore|сингапур\p{L}*"""),
        "CA" to wordRegex("""ca|can|canada|toronto|канад\p{L}*|торонто"""),
        "RU" to wordRegex("""ru|rus|russia|moscow|росси\p{L}*|москв\p{L}*|спб""")
    )

    private val russianNames: Map<String, String> = mapOf(
        "US" to "США",
        "DE" to "Германия",
        "NL" to "Нидерланды",
        "FI" to "Финляндия",
        "SE" to "Швеция",
        "GB" to "Великобритания",
        "FR" to "Франция",
        "PL" to "Польша",
        "TR" to "Турция",
        "KZ" to "Казахстан",
        "EE" to "Эстония",
        "LV" to "Латвия",
        "LT" to "Литва",
        "CH" to "Швейцария",
        "AT" to "Австрия",
        "IT" to "Италия",
        "ES" to "Испания",
        "CZ" to "Чехия",
        "RO" to "Румыния",
        "BG" to "Болгария",
        "NO" to "Норвегия",
        "DK" to "Дания",
        "JP" to "Япония",
        "SG" to "Сингапур",
        "CA" to "Канада",
        "RU" to "Россия"
    )

    fun extractCountryCode(remarks: String): String? {
        val cps = remarks.codePoints().toArray()
        for (i in 0 until cps.size - 1) {
            val a = cps[i]
            val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                val c1 = ('A'.code + (a - 0x1F1E6)).toChar()
                val c2 = ('A'.code + (b - 0x1F1E6)).toChar()
                return "$c1$c2"
            }
        }
        for ((iso, regex) in namePatterns) {
            if (regex.containsMatchIn(remarks)) return iso
        }
        return null
    }

    fun flagFromIso(isoCode: String?): String? {
        if (isoCode == null || isoCode.length != 2) return null
        val upper = isoCode.uppercase(Locale.ROOT)
        if (!upper.all { it in 'A'..'Z' }) return null
        val first = 0x1F1E6 + (upper[0] - 'A')
        val second = 0x1F1E6 + (upper[1] - 'A')
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun displayNameForIso(isoCode: String?): String {
        if (isoCode.isNullOrBlank()) return "Не определена"
        val upper = isoCode.uppercase(Locale.ROOT)
        russianNames[upper]?.let { return it }
        return Locale("", upper).getDisplayCountry(Locale("ru")).ifBlank { upper }
    }

    fun parseMeta(remarks: String): ServerMeta {
        val code = extractCountryCode(remarks)
        val flag = flagFromIso(code)
        val routeGroup = remarks
            .substringAfter("·", missingDelimiterValue = "")
            .replace(Regex("""#\d+\s*$"""), "")
            .trim()
            .ifEmpty { null }
        return ServerMeta(
            countryCode = code,
            countryFlag = flag,
            countryDisplayName = displayNameForIso(code),
            routeGroup = routeGroup
        )
    }
}
