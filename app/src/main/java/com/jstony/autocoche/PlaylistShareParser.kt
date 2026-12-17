package com.jstony.autocoche

import java.util.Locale

object PlaylistShareParser {

    const val SEARCH_PREFIX = "search:"

    private val URL_EXTRACT_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val DEEP_LINK_EXTRACT_REGEX =
        Regex("\\b(?:spotify|amznmp3|music):\\S+", RegexOption.IGNORE_CASE)
    private val TRAILING_URL_PUNCTUATION = setOf('.', ',', ';', ')', ']', '>', '"', '\'')

    private val OG_TITLE_REGEX_1 = Regex(
        "<meta[^>]*property\\s*=\\s*[\"']og:title[\"'][^>]*content\\s*=\\s*([\"'])(.*?)\\1",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val OG_TITLE_REGEX_2 = Regex(
        "<meta[^>]*content\\s*=\\s*([\"'])(.*?)\\1[^>]*property\\s*=\\s*[\"']og:title[\"']",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val HTML_TITLE_REGEX = Regex(
        "<title[^>]*>(.*?)</title>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val GENERIC_TITLES = setOf(
        "amazon music",
        "youtube music",
        "youtube",
        "metrolist",
        "spotify",
        "deezer",
        "tidal",
        "apple music",
        "soundcloud",
        "sign in",
        "iniciar sesión",
        "iniciar sesion"
    )

    enum class MusicProvider(
        val knownPackages: List<String>,
        val packageKeywords: List<String>,
        val displayName: String
    ) {
        AMAZON_MUSIC(
            knownPackages = listOf("com.amazon.mp3"),
            packageKeywords = listOf("amazon.mp3", "amazon"),
            displayName = "Amazon Music"
        ),
        METROLIST_OR_YT_MUSIC(
            knownPackages = listOf("com.metrolist.music", "com.google.android.apps.youtube.music"),
            packageKeywords = listOf("metrolist", "youtube.music", "innertune", "outertune"),
            displayName = "Metrolist / YouTube Music"
        ),
        SPOTIFY(
            knownPackages = listOf("com.spotify.music"),
            packageKeywords = listOf("spotify"),
            displayName = "Spotify"
        ),
        DEEZER(
            knownPackages = listOf("deezer.android.app"),
            packageKeywords = listOf("deezer"),
            displayName = "Deezer"
        ),
        TIDAL(
            knownPackages = listOf("com.aspiro.tidal"),
            packageKeywords = listOf("tidal"),
            displayName = "Tidal"
        ),
        APPLE_MUSIC(
            knownPackages = listOf("com.apple.android.music"),
            packageKeywords = listOf("apple.android.music"),
            displayName = "Apple Music"
        ),
        SOUNDCLOUD(
            knownPackages = listOf("com.soundcloud.android"),
            packageKeywords = listOf("soundcloud"),
            displayName = "SoundCloud"
        )
    }

    data class ParsedSharedPlaylist(
        val url: String,
        val suggestedName: String,
        val provider: MusicProvider?
    )

    fun isSearchTarget(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.startsWith(SEARCH_PREFIX, ignoreCase = true) &&
            trimmed.substringAfter(':').isNotBlank()
    }

    fun searchQueryFromTarget(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(SEARCH_PREFIX, ignoreCase = true)) return ""
        return trimmed.substringAfter(':').trim()
    }

    fun buildSearchTarget(name: String): String {
        return "$SEARCH_PREFIX${name.trim()}"
    }

    fun extractFromSharedText(rawText: String?, subject: String? = null): ParsedSharedPlaylist? {
        val text = rawText?.trim().orEmpty()
        val subj = subject?.trim().orEmpty()
        if (text.isEmpty() && subj.isEmpty()) return null

        val matchInText = findUrlOrDeepLink(text)
        val rawUrl = matchInText ?: findUrlOrDeepLink(subj) ?: return null
        val cleanUrl = cleanExtractedUrl(rawUrl)
        if (cleanUrl.isBlank()) return null

        val provider = detectProvider(cleanUrl)
        val suggestedName = buildSuggestedName(text, rawUrl, subj)

        return ParsedSharedPlaylist(
            url = cleanUrl,
            suggestedName = suggestedName,
            provider = provider
        )
    }

    fun extractHtmlTitle(html: String): String? {
        if (html.isBlank()) return null
        val rawTitle = OG_TITLE_REGEX_1.find(html)?.groupValues?.getOrNull(2)
            ?: OG_TITLE_REGEX_2.find(html)?.groupValues?.getOrNull(2)
            ?: HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: return null

        var cleaned = decodeHtmlEntities(rawTitle)
            .replace(Regex("\\s+"), " ")
            .trim()

        val suffixes = listOf(
            " - YouTube Music",
            " - YouTube",
            " | Amazon Music",
            " on Amazon Music",
            " en Amazon Music",
            " | Spotify",
            " - Spotify",
            " - Metrolist"
        )
        var changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (cleaned.endsWith(suffix, ignoreCase = true)) {
                    cleaned = cleaned.substring(0, cleaned.length - suffix.length).trim()
                    changed = true
                }
            }
        }

        if (cleaned.isBlank()) return null
        if (cleaned.lowercase(Locale.ROOT) in GENERIC_TITLES) return null
        return cleaned.take(60)
    }

    fun resolveBestSavedAppPkg(
        provider: MusicProvider?,
        savedApps: List<Pair<String, String>>,
        fallbackPkg: String
    ): String {
        if (provider == null || savedApps.isEmpty()) return fallbackPkg

        if (provider == MusicProvider.METROLIST_OR_YT_MUSIC) {
            val metrolistMatch = savedApps.firstOrNull { (pkg, name) ->
                pkg.contains("metrolist", ignoreCase = true) ||
                    name.contains("metrolist", ignoreCase = true)
            }
            if (metrolistMatch != null) return metrolistMatch.first
        }

        for (knownPkg in provider.knownPackages) {
            val exact = savedApps.firstOrNull { (pkg, _) -> pkg.equals(knownPkg, ignoreCase = true) }
            if (exact != null) return exact.first
        }

        for (keyword in provider.packageKeywords) {
            val partial = savedApps.firstOrNull { (pkg, name) ->
                pkg.contains(keyword, ignoreCase = true) || name.contains(keyword, ignoreCase = true)
            }
            if (partial != null) return partial.first
        }

        return fallbackPkg
    }

    fun isSearchCapableApp(pkg: String, name: String): Boolean {
        val combined = "$pkg $name".lowercase(Locale.ROOT)
        return combined.contains("metrolist") ||
            combined.contains("youtube.music") ||
            combined.contains("spotify") ||
            combined.contains("innertune") ||
            combined.contains("outertune")
    }

    private fun findUrlOrDeepLink(text: String): String? {
        if (text.isBlank()) return null
        return URL_EXTRACT_REGEX.find(text)?.value
            ?: DEEP_LINK_EXTRACT_REGEX.find(text)?.value
    }

    private fun cleanExtractedUrl(raw: String): String {
        var result = raw.trim()
        while (result.isNotEmpty() && result.last() in TRAILING_URL_PUNCTUATION) {
            result = result.dropLast(1)
        }
        return result
    }

    private fun detectProvider(url: String): MusicProvider? {
        val lower = url.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("amznmp3:") || lower.contains("music.amazon.") -> MusicProvider.AMAZON_MUSIC
            lower.startsWith("metrolist:") ||
                lower.contains("music.youtube.com") ||
                lower.contains("youtube.com") ||
                lower.contains("youtu.be") ||
                lower.contains("metrolist.cc") -> MusicProvider.METROLIST_OR_YT_MUSIC
            lower.startsWith("spotify:") ||
                lower.contains("open.spotify.com") ||
                lower.contains("spotify.link") -> MusicProvider.SPOTIFY
            lower.contains("deezer.com") || lower.contains("deezer.page.link") -> MusicProvider.DEEZER
            lower.contains("tidal.com") -> MusicProvider.TIDAL
            lower.contains("music.apple.com") -> MusicProvider.APPLE_MUSIC
            lower.contains("soundcloud.com") -> MusicProvider.SOUNDCLOUD
            else -> null
        }
    }

    private fun buildSuggestedName(rawText: String, rawUrl: String, subject: String): String {
        if (subject.isNotBlank() && findUrlOrDeepLink(subject) == null) {
            val cleanedSubject = cleanShareFiller(subject)
            if (cleanedSubject.isNotBlank() && cleanedSubject.lowercase(Locale.ROOT) !in GENERIC_TITLES) {
                return cleanedSubject.take(60)
            }
        }

        val withoutUrl = rawText
            .replace(rawUrl, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val cleaned = cleanShareFiller(withoutUrl)
        if (cleaned.isNotBlank() && cleaned.lowercase(Locale.ROOT) !in GENERIC_TITLES) {
            return cleaned.take(60)
        }
        return ""
    }

    private fun cleanShareFiller(input: String): String {
        var result = input.trim()
        val prefixPatterns = listOf(
            Regex("^escucha\\s+mi\\s+lista\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE),
            Regex("^escucha\\s+la\\s+lista\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE),
            Regex("^escucha\\s+esta\\s+lista\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE),
            Regex("^escucha\\s+", RegexOption.IGNORE_CASE),
            Regex("^echa\\s+un\\s+vistazo\\s+a\\s+", RegexOption.IGNORE_CASE),
            Regex("^mira\\s+esta\\s+lista\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE),
            Regex("^check\\s+out\\s+my\\s+playlist\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE),
            Regex("^check\\s+out\\s+", RegexOption.IGNORE_CASE),
            Regex("^listen\\s+to\\s+", RegexOption.IGNORE_CASE)
        )
        val suffixPatterns = listOf(
            Regex("(?:^|\\s+)en\\s+amazon\\s+music\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)on\\s+amazon\\s+music\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)de\\s+amazon\\s+music\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)en\\s+youtube\\s+music\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)on\\s+youtube\\s+music\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)en\\s+metrolist\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)en\\s+spotify\\s*$", RegexOption.IGNORE_CASE),
            Regex("(?:^|\\s+)on\\s+spotify\\s*$", RegexOption.IGNORE_CASE)
        )

        var changed = true
        while (changed) {
            changed = false
            val before = result
            for (p in prefixPatterns) {
                result = result.replace(p, "").trim()
            }
            for (s in suffixPatterns) {
                result = result.replace(s, "").trim()
            }
            result = result.trim('"', '\'', '«', '»', '-', ':', '·', '|', ' ')
            if (result != before) changed = true
        }
        return result
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
