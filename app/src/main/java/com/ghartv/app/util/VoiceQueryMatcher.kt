package com.ghartv.app.util

import com.ghartv.app.data.Channel
import com.ghartv.app.data.ChannelCategory

sealed class VoiceAction {
    data class PlayChannel(val channel: Channel) : VoiceAction()
    data class OpenCategory(val category: ChannelCategory) : VoiceAction()
    data class FilterQuery(val query: String) : VoiceAction()
    data class TuneNumber(val number: Int) : VoiceAction()
}

/**
 * Understands spoken voice commands in BOTH English and Hindi (plus Hinglish).
 * Examples:
 *  - "Aaj Tak" / "आज तक चलाओ" -> Play Aaj Tak
 *  - "Play DD Sports" / "डीडी स्पोर्ट्स लगाओ" -> Play DD Sports
 *  - "News" / "समाचार दिखाओ" -> Open News category
 *  - "Movies" / "फ़िल्में" -> Open Movies category
 *  - "Channel 9" / "चैनल नौ" / "9" -> Tune Channel #9
 */
object VoiceQueryMatcher {

    // Spoken command filler words to strip (English + Hindi + Hinglish)
    private val FILLER_WORDS = listOf(
        "play", "open", "show", "watch", "switch to", "turn on", "put on", "go to", "find", "search",
        "channel", "number", "no.", "no",
        "चलाओ", "लगाओ", "लगा दो", "चला दो", "खोलो", "खोल दो", "दिखाओ", "दिखा दो", "सर्च करो", "खोजो", "देखना है", "देखना", "चैनल", "नंबर", "पर", "वाला",
        "chalao", "chala do", "chala", "lagao", "laga do", "kholo", "dikhao", "dekhna hai", "search karo"
    )

    // Hindi / Hinglish spoken phrases mapped to searchable English channel tokens
    private val PHRASE_MAP = mapOf(
        "आज तक" to "aaj tak",
        "आजतक" to "aaj tak",
        "डीडी नेशनल" to "dd national",
        "डीडी न्यूज़" to "dd news",
        "डीडी न्यूज" to "dd news",
        "डीडी समाचार" to "dd news",
        "डीडी स्पोर्ट्स" to "dd sports",
        "डीडी इंडिया" to "dd india",
        "डीडी भारती" to "dd bharati",
        "दूरदर्शन" to "dd national",
        "इंडिया टीवी" to "india tv",
        "इंडिया न्यूज़" to "india news",
        "ज़ी न्यूज़" to "zee news",
        "जी न्यूज" to "zee news",
        "जी न्यूज़" to "zee news",
        "एनडीटीवी" to "ndtv",
        "एबीपी न्यूज़" to "abp news",
        "एबीपी" to "abp",
        "रिपब्लिक भारत" to "republic bharat",
        "रिपब्लिक" to "republic",
        "टीवी 9" to "tv9",
        "टीवी9" to "tv9",
        "टीवी नाइन" to "tv9",
        "न्यूज़ 18" to "news18",
        "न्यूज 18" to "news18",
        "आस्था" to "aastha",
        "संस्कार" to "sanskar",
        "सत्संग" to "satsang",
        "स्टार स्पोर्ट्स" to "star sports",
        "सोनी मैक्स" to "sony max",
        "सोनी" to "sony",
        "अनमोल सिनेमा" to "anmol cinema",
        "बी4यू" to "b4u",
        "बी फोर यू" to "b4u",
        "9xm" to "9xm",
        "नाइन एक्स एम" to "9xm",
        "मस्ती" to "mastiii",
        "कबड्डी" to "kabaddi"
    )

    // Hindi spoken digit words
    private val HINDI_NUMBERS = mapOf(
        "एक" to 1, "दो" to 2, "तीन" to 3, "चार" to 4, "पांच" to 5, "पाँच" to 5,
        "छह" to 6, "सात" to 7, "आठ" to 8, "नौ" to 9, "दस" to 10,
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10
    )

    // Category keywords (English + Hindi + Hinglish)
    private val CATEGORY_KEYWORDS: List<Pair<ChannelCategory, List<String>>> = listOf(
        ChannelCategory.FAVORITES to listOf("favorites", "favourite", "fav", "पसंदीदा", "फेवरेट"),
        ChannelCategory.NEWS to listOf("news", "samachar", "khabar", "समाचार", "न्यूज़", "न्यूज", "खबर", "खबरें"),
        ChannelCategory.SPORTS to listOf("sports", "sport", "cricket", "khel", "खेल", "स्पोर्ट्स", "स्पोर्ट", "क्रिकेट"),
        ChannelCategory.MOVIES to listOf("movies", "movie", "cinema", "film", "films", "फ़िल्में", "फिल्म", "फिल्में", "मूवी", "मूवीज़", "सिनेमा"),
        ChannelCategory.ENTERTAINMENT to listOf("entertainment", "serial", "drama", "comedy", "मनोरंजन", "सीरियल", "कॉमेडी", "नातक", "नाटक"),
        ChannelCategory.MUSIC to listOf("music", "songs", "song", "gana", "gane", "संगीत", "गाना", "गाने", "म्यूज़िक", "म्यूजिक"),
        ChannelCategory.DEVOTIONAL to listOf("devotional", "bhakti", "religious", "spiritual", "bhajan", "भक्ति", "धर्म", "आध्यात्मिक", "भजन", "सत्संग"),
        ChannelCategory.KIDS to listOf("kids", "kid", "cartoon", "cartoons", "bacche", "बच्चे", "बच्चों", "कार्टून", "किड्स"),
        ChannelCategory.EDUCATION to listOf("education", "study", "documentary", "science", "शिक्षा", "पढ़ाई", "विज्ञान", "एजुकेशन"),
        ChannelCategory.ALL to listOf("all channels", "all", "sabhi", "सभी चैनल", "सभी", "सारे")
    )

    fun resolve(rawSpoken: String, channels: List<Channel>): VoiceAction {
        val original = rawSpoken.trim()
        // Strip common trailing punctuation from speech transcripts (including Hindi danda '।')
        val lower = original.lowercase()
            .replace(Regex("[.,!?।\"']+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

        // 1. Check direct channel number first (e.g., "9", "channel 9", "चैनल नौ")
        val cleaned = stripFillers(lower)
        val directNum = cleaned.toIntOrNull()
            ?: Regex("""\b(\d{1,4})\b""").find(cleaned)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { cleaned.replace(it.toString(), "").trim().isEmpty() }
            ?: HINDI_NUMBERS[cleaned]
        if (directNum != null && channels.any { it.number == directNum }) {
            return VoiceAction.TuneNumber(directNum)
        }

        // 2. Translate well-known Hindi channel phrases to English names
        var normalized = cleaned
        for ((hiPhrase, enToken) in PHRASE_MAP) {
            if (lower.contains(hiPhrase) || cleaned.contains(hiPhrase)) {
                normalized = enToken
                break
            }
        }

        // 3. Check exact or close channel name match
        val exactMatch = channels.firstOrNull { it.name.lowercase() == normalized }
            ?: channels.firstOrNull { it.name.lowercase().startsWith("$normalized ") || it.name.lowercase() == "$normalized hd" }
        if (exactMatch != null) {
            return VoiceAction.PlayChannel(exactMatch)
        }

        // 4. Check if user explicitly asked for a category (e.g. "sports", "समाचार", "फ़िल्में")
        for ((cat, words) in CATEGORY_KEYWORDS) {
            if (words.any { normalized == it || cleaned == it || lower == it }) {
                return VoiceAction.OpenCategory(cat)
            }
        }

        // 5. Partial channel name matches
        val matches = channels.filter {
            it.name.lowercase().contains(normalized) ||
                it.category.matchesSearch(normalized)
        }
        if (matches.size == 1) {
            return VoiceAction.PlayChannel(matches.first())
        }
        val explicitPlayRegex = Regex(
            "(^|\\s)(play|open|चलाओ|लगाओ|खोलो|दिखाओ|chalao|lagao|kholo)(\\s|$)",
            RegexOption.IGNORE_CASE
        )
        if (matches.isNotEmpty() && explicitPlayRegex.containsMatchIn(lower)) {
            // User explicitly asked to PLAY a channel — pick best HD/first match immediately!
            val best = matches.firstOrNull { it.name.lowercase().contains("hd") } ?: matches.first()
            return VoiceAction.PlayChannel(best)
        }

        // 6. Fallback: filter Home/Drawer list with normalized query
        return VoiceAction.FilterQuery(normalized.ifBlank { original })
    }

    private fun stripFillers(input: String): String {
        var result = input
        for (word in FILLER_WORDS) {
            result = result.replace(Regex("(^|\\s)${Regex.escape(word)}(\\s|$)", RegexOption.IGNORE_CASE), " ")
        }
        return result.replace(Regex("\\s{2,}"), " ").trim()
    }
}
