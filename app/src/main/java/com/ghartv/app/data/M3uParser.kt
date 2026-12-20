package com.ghartv.app.data

/**
 * Lightweight, fault-tolerant M3U / M3U8 playlist parser tailored for Indian FTA playlists
 * (including iptv-org's in.m3u format with #EXTVLCOPT headers and multi-group tags).
 */
object M3uParser {

    private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
    private val RES_REGEX = Regex("""\((\d{3,4}p)\)""", RegexOption.IGNORE_CASE)
    private val GEO_REGEX = Regex("""\[Geo-blocked]""", RegexOption.IGNORE_CASE)
    private val NOT_247_REGEX = Regex("""\[Not 24/7]""", RegexOption.IGNORE_CASE)

    /** Standard display order for language filter chips. */
    val LANGUAGE_ORDER = listOf(
        "Hindi",
        "Marathi",
        "Gujarati",
        "Punjabi",
        "Bhojpuri",
        "Bengali",
        "Odia",
        "Assamese",
        "Tamil",
        "Telugu",
        "Kannada",
        "Malayalam",
        "Urdu",
        "English",
        "Other"
    )

    fun parse(content: String): List<Channel> {
        val lines = content.lineSequence()
        val results = ArrayList<Channel>(512)
        val seenUrls = HashSet<String>(512)

        var pendingName = ""
        var pendingId = ""
        var pendingLogo = ""
        var pendingGroup = ""
        var pendingUserAgent: String? = null
        var pendingReferrer: String? = null
        var pendingLanguage = ""

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val commaIdx = findTitleComma(line)
                    val metaPart = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                    pendingName = if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else ""

                    val attrs = HashMap<String, String>()
                    for (match in ATTR_REGEX.findAll(metaPart)) {
                        attrs[match.groupValues[1].lowercase()] = match.groupValues[2].trim()
                    }
                    pendingId = attrs["tvg-id"].orEmpty()
                    pendingLogo = attrs["tvg-logo"].orEmpty()
                    pendingGroup = attrs["group-title"].orEmpty()
                    pendingUserAgent = attrs["http-user-agent"]?.takeIf { it.isNotBlank() }
                    pendingReferrer = attrs["http-referrer"]?.takeIf { it.isNotBlank() }
                        ?: attrs["http-referer"]?.takeIf { it.isNotBlank() }
                    pendingLanguage = attrs["tvg-language"].orEmpty()
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(":").trim()
                    val eqIdx = opt.indexOf('=')
                    if (eqIdx > 0) {
                        val key = opt.substring(0, eqIdx).trim().lowercase()
                        val value = opt.substring(eqIdx + 1).trim()
                        if (value.isNotBlank()) {
                            when (key) {
                                "http-user-agent" -> pendingUserAgent = value
                                "http-referrer", "http-referer" -> pendingReferrer = value
                            }
                        }
                    }
                }

                line.startsWith("#") -> {
                    // Ignore other metadata comments
                }

                line.startsWith("http://", ignoreCase = true) ||
                    line.startsWith("https://", ignoreCase = true) -> {
                    val url = line
                    if (seenUrls.add(url)) {
                        val rawTitle = pendingName.ifBlank { extractFallbackName(url) }
                        val resHint = RES_REGEX.find(rawTitle)?.groupValues?.get(1)?.lowercase().orEmpty()
                        val isGeo = GEO_REGEX.containsMatchIn(rawTitle)
                        val isNot247 = NOT_247_REGEX.containsMatchIn(rawTitle)
                        val cleanName = rawTitle
                            .replace(RES_REGEX, "")
                            .replace(GEO_REGEX, "")
                            .replace(NOT_247_REGEX, "")
                            .replace(Regex("\\s{2,}"), " ")
                            .trim()
                            .ifBlank { rawTitle }

                        val category = classifyCategory(pendingGroup, cleanName)
                        val detectedLang = classifyLanguage(cleanName, pendingLanguage, pendingGroup)
                        results.add(
                            Channel(
                                number = results.size + 1,
                                id = pendingId,
                                name = cleanName,
                                streamUrl = url,
                                logoUrl = pendingLogo,
                                category = category,
                                rawGroup = pendingGroup.ifBlank { category.displayName },
                                resolutionHint = resHint,
                                userAgent = pendingUserAgent,
                                referrer = pendingReferrer,
                                isGeoBlocked = isGeo,
                                isNot24x7 = isNot247,
                                language = detectedLang
                            )
                        )
                    }
                    pendingName = ""
                    pendingId = ""
                    pendingLogo = ""
                    pendingGroup = ""
                    pendingUserAgent = null
                    pendingReferrer = null
                    pendingLanguage = ""
                }
            }
        }

        // Hindi / National channels ALWAYS appear FIRST, followed by other regional languages cleanly!
        val sorted = results.sortedWith(
            compareBy<Channel> { languageRank(it.language) }
                .thenBy { priorityRank(it) }
                .thenBy { it.category.ordinal }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
        return sorted.mapIndexed { idx, ch -> ch.copy(number = idx + 1) }
    }

    fun availableLanguages(channels: List<Channel>): List<String> {
        val present = channels.map { it.language }.toSet()
        val ordered = LANGUAGE_ORDER.filter { present.contains(it) }
        val extras = present.filterNot { LANGUAGE_ORDER.contains(it) }.sorted()
        return ordered + extras
    }

    private fun languageRank(language: String): Int = when (language) {
        "Hindi" -> 0
        "Marathi", "Gujarati", "Punjabi", "Bhojpuri" -> 1
        "Bengali", "Odia", "Assamese" -> 2
        "Tamil", "Telugu", "Kannada", "Malayalam" -> 3
        "Urdu", "English" -> 4
        else -> 5
    }

    private fun classifyLanguage(name: String, tvgLang: String, rawGroup: String): String {
        val lang = tvgLang.lowercase()
        val n = name.lowercase()
        val g = rawGroup.lowercase()

        // Explicit M3U tvg-language tag wins if provided
        when {
            lang.contains("hindi") || lang == "hin" -> return "Hindi"
            lang.contains("marathi") || lang == "mar" -> return "Marathi"
            lang.contains("gujarat") || lang == "guj" -> return "Gujarati"
            lang.contains("punjab") || lang == "pan" -> return "Punjabi"
            lang.contains("bhojpur") || lang == "bho" -> return "Bhojpuri"
            lang.contains("bengal") || lang.contains("bangla") || lang == "ben" -> return "Bengali"
            lang.contains("odia") || lang.contains("oriya") || lang == "ori" -> return "Odia"
            lang.contains("assam") || lang == "asm" -> return "Assamese"
            lang.contains("tamil") || lang == "tam" -> return "Tamil"
            lang.contains("telugu") || lang == "tel" -> return "Telugu"
            lang.contains("kannad") || lang == "kan" -> return "Kannada"
            lang.contains("malayal") || lang == "mal" -> return "Malayalam"
            lang.contains("urdu") || lang == "urd" -> return "Urdu"
            lang.contains("english") || lang == "eng" -> return "English"
        }

        // Clearly non-Hindi regional markers (check BEFORE generic Hindi brands)
        val hay = "$n $g"
        return when {
            listOf("marathi", "sahyadri", "lokshahi", "saam tv").any { n.contains(it) } -> "Marathi"
            listOf("gujarati", "gujarat", "girnar", "vtv gujarati", "sandesh", "mantavya").any { n.contains(it) } -> "Gujarati"
            listOf("punjabi", "punjab", "ptc ", "gurbani", "chardikla", "mh1").any { n.contains(it) } -> "Punjabi"
            listOf("bhojpuri", "bhojpur", "bhojpuriya").any { n.contains(it) } -> "Bhojpuri"
            listOf("bengali", "bangla", "kolkata", "ananda", "calcutta", "tara ").any { n.contains(it) } -> "Bengali"
            listOf("odia", "oriya", "otv", "kanak", "kalinga", "prameya", "argus").any { n.contains(it) } -> "Odia"
            listOf("assamese", "assam", "prag news", "dy365", "arun prabha").any { n.contains(it) } -> "Assamese"
            listOf("tamil", "sun tv", "polimer", "puthiya", "podhigai", "kalaignar", "jaya tv", "7s ", "aaryaa", "aaseervatham").any { n.contains(it) } -> "Tamil"
            listOf("telugu", "etv ", "gemini", "sakshi", "ntr", "abn", "v6", "tnews", "10 tv", "6 tv", "99tv", "saptagiri", "yadagiri").any { n.contains(it) } -> "Telugu"
            listOf("kannada", "suvarna", "udaya", "chandana", "public tv", "tv9 kannada").any { n.contains(it) } -> "Kannada"
            listOf("malayalam", "malayal", "kairali", "asianet", "surya", "24 news", "mathrubhumi", "manorama", "reporter tv", "janam tv", "kaumudy", "amrita").any { n.contains(it) } -> "Malayalam"
            listOf("urdu", "kashmir").any { n.contains(it) } -> "Urdu"
            listOf("english", "global", "world", "international", "cnbc", "wion", "cnn", "bbc", "ndtv 24x7", "india today", "times now", "mirror now", "republic tv").any { n.contains(it) } &&
                !n.contains("navbharat") && !n.contains("bharat") -> "English"
            listOf("rajasthani", "haryanvi", "chhattisgarhi").any { n.contains(it) } -> "Hindi"
            listOf(
                "hindi", "dd national", "dd news", "dd sports", "dd india", "dd bharati", "dd kisan",
                "dd bihar", "dd up", "dd uttar", "dd madhya", "dd rajasthan", "dd haryana",
                "dd himachal", "dd uttarakhand", "dd jharkhand", "dd chhattisgarh",
                "aaj tak", "ndtv india", "india tv", "zee news", "zee hindustan", "zee bihar", "zee mp", "zee up", "zee rajasthan",
                "abp news", "abp ganga", "republic bharat", "news18 india", "news 18 india", "news18 up", "news18 bihar", "news18 mp", "news18 rajasthan",
                "tv9 bharatvarsh", "good news today", "news24", "news 24", "times now navbharat", "sudarshan", "india news", "sahara samay", "bharat samachar",
                "samachar", "khabar", "bharat", "hindustan", "aaj ki", "janta tv", "sadhna", "k news", "live bharat", "jan tv", "news nation", "news state", "bansal news", "inh news", "swaraj",
                "aastha", "sanskar", "satsang", "bhakti", "dharma", "divya", "ishwar", "darshan", "shri", "ram", "shiv", "krishna", "vedic", "arihant", "aadinath", "jinvani", "paras", "mahavira", "peace of mind",
                "anmol cinema", "b4u movies", "b4u kadak", "b4u music", "sony max", "sony entertainment", "sony wah", "goldmines", "filmy", "cinema tv", "shemaroo", "dangal", "enterr10", "big magic", "nazara", "ishara", "manoranjan", "all time movies", "dhoom", "showbox",
                "9xm", "9x jalwa", "mastiii", "zing", "music india", "yrf", "sangeet",
                "star sports khel", "kabaddi", "sansad tv", "gyan darshan", "swayam prabha", "pm e-vidya", "e-vidya", "shutter", "epic", "chumbak", "the q", "unique", "atrangi", "wow", "josh", "apna"
            ).any { hay.contains(it) } -> "Hindi"
            else -> "Other"
        }
    }

    private fun findTitleComma(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) return i
            }
        }
        return line.lastIndexOf(',')
    }

    private fun extractFallbackName(url: String): String {
        val last = url.substringAfterLast('/').substringBefore('?').substringBefore('.')
        return last.replace('_', ' ').replace('-', ' ').trim().ifBlank { "Live Channel" }
    }

    private fun priorityRank(ch: Channel): Int {
        val n = ch.name.lowercase()
        return when {
            n.startsWith("dd national") -> 0
            n.startsWith("dd news") -> 1
            n.startsWith("dd sports") -> 2
            n.startsWith("dd india") -> 3
            n.startsWith("aaj tak") -> 4
            n.startsWith("ndtv") -> 5
            n.startsWith("india tv") -> 6
            n.startsWith("republic") -> 7
            n.startsWith("zee news") -> 8
            n.startsWith("news18") || n.startsWith("news 18") -> 9
            n.startsWith("dd ") -> 10
            n.startsWith("aastha") || n.startsWith("sanskar") -> 11
            n.startsWith("9xm") || n.startsWith("9x ") -> 12
            ch.category == ChannelCategory.SPORTS -> 13
            ch.category == ChannelCategory.MOVIES -> 15
            ch.category == ChannelCategory.NEWS -> 18
            ch.category == ChannelCategory.ENTERTAINMENT -> 20
            ch.category == ChannelCategory.DEVOTIONAL -> 22
            ch.category == ChannelCategory.MUSIC -> 24
            ch.category == ChannelCategory.KIDS -> 26
            else -> 30
        }
    }

    private fun classifyCategory(rawGroup: String, name: String): ChannelCategory {
        val g = rawGroup.lowercase()
        val tokens = g.split(';', ',', '/', '|').map { it.trim() }
        val n = name.lowercase()

        for (t in tokens) {
            when {
                t.contains("sport") || t.contains("cricket") || t.contains("kabaddi") ->
                    return ChannelCategory.SPORTS
                t.contains("movie") || t.contains("cinema") || t.contains("film") ->
                    return ChannelCategory.MOVIES
                t.contains("kid") || t.contains("animation") || t.contains("cartoon") ->
                    return ChannelCategory.KIDS
                t.contains("news") || t.contains("business") || t.contains("legislative") ->
                    return ChannelCategory.NEWS
                t.contains("music") ->
                    return ChannelCategory.MUSIC
                t.contains("relig") || t.contains("devot") || t.contains("spirit") ->
                    return ChannelCategory.DEVOTIONAL
                t.contains("educat") || t.contains("document") || t.contains("science") || t.contains("culture") ->
                    return ChannelCategory.EDUCATION
                t.contains("entertain") || t.contains("comedy") || t.contains("family") || t.contains("classic") || t.contains("lifestyle") ->
                    return ChannelCategory.ENTERTAINMENT
                t.contains("general") ->
                    return ChannelCategory.GENERAL
            }
        }

        return when {
            n.contains("sport") || n.contains("cricket") || n.contains("kabaddi") || n.contains("ten ") ->
                ChannelCategory.SPORTS
            n.contains("movie") || n.contains("cinema") || n.contains("filmy") || n.contains("b4u") || n.contains("goldmines") ->
                ChannelCategory.MOVIES
            n.contains("news") || n.contains("samachar") || n.contains("aaj tak") || n.contains("ndtv") || n.contains("tv9") || n.contains("abp") ->
                ChannelCategory.NEWS
            n.contains("bhakti") || n.contains("aastha") || n.contains("sanskar") || n.contains("satsang") || n.contains("darshan") || n.contains("gurbani") ->
                ChannelCategory.DEVOTIONAL
            n.contains("music") || n.contains("9xm") || n.contains("mastiii") || n.contains("songs") || n.contains("jalwa") ->
                ChannelCategory.MUSIC
            n.contains("kids") || n.contains("cartoon") || n.contains("pogo") || n.contains("junior") ->
                ChannelCategory.KIDS
            n.contains("gyan") || n.contains("swayam") || n.contains("vidya") || n.contains("edu") ->
                ChannelCategory.EDUCATION
            else -> ChannelCategory.OTHER
        }
    }
}
