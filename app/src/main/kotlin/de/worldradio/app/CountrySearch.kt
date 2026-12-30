package de.worldradio.app

import java.text.Normalizer
import java.util.Locale

/** Findet Länder unabhängig von der Sprache der App: auf Deutsch, Englisch, in den Landessprachen und unter gängigen Kurznamen. */
object CountrySearch {
    /** Namen, die kein Wörterbuch des Handys kennt. */
    private val MORE = mapOf(
        "US" to "usa|us|america|amerika|united states of america|vereinigte staaten von amerika", "GB" to "uk|great britain|england|scotland|wales|northern ireland|grossbritannien|schottland|nordirland",
        "AE" to "uae|vae|dubai|abu dhabi|emirates|emirate", "NL" to "holland", "CZ" to "czech republic|tschechische republik|tschechei", "TR" to "turkey|turkiye",
        "CI" to "ivory coast|elfenbeinkuste|elfenbeinkueste", "CD" to "dr congo|dr kongo|drc|congo kinshasa|zaire", "CG" to "congo|kongo|congo brazzaville", "MM" to "burma|birma|myanmar",
        "MK" to "macedonia|mazedonien", "SZ" to "swaziland|swasiland", "CV" to "cape verde|kap verde|kapverden", "TL" to "east timor|osttimor", "BY" to "weissrussland|white russia|belarus",
        "MD" to "moldova|moldawien|moldau", "RU" to "russian federation|russische foderation", "KR" to "south korea|sudkorea|suedkorea|korea", "KP" to "north korea|nordkorea|korea",
        "PS" to "palestine|palastina|palaestina", "VA" to "vatican|vatikan", "IR" to "persia|persien", "CN" to "prc", "NZ" to "nz", "ZA" to "rsa", "SA" to "ksa", "PG" to "png", "DE" to "brd",
        "HK" to "hong kong|hongkong", "MO" to "macau|macao", "FK" to "falkland", "VC" to "saint vincent|st vincent", "LC" to "saint lucia|st lucia", "KN" to "saint kitts|st kitts")

    private val spoken: Map<String, Set<String>> by lazy {
        Locale.getAvailableLocales().filter { it.country.length == 2 && it.language.isNotEmpty() }.groupBy({ it.country }, { it.language }).mapValues { it.value.toSet() }
    }

    /** Alle Namen eines Landes in Suchform. Beim ersten Mal etwas Arbeit, daher im Hintergrund aufrufen. */
    fun names(cc: String): Set<String> {
        if (cc.length != 2) return emptySet()
        val land = Locale("", cc)
        val out = MORE[cc]?.split("|").orEmpty().toMutableSet()
        for (l in setOf("de", "en") + spoken[cc].orEmpty()) land.getDisplayCountry(Locale(l)).takeIf { it.isNotBlank() && it != cc }?.let { out += plain(it); out += plain(umlauts(it)) }
        return out
    }

    /** Klein, ohne Akzente und Satzzeichen: "Côte d’Ivoire" wird zu "cote d ivoire". */
    fun plain(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(MARKS, "")
        .replace("ß", "ss").replace('ø', 'o').replace('ł', 'l').replace('đ', 'd').replace('ı', 'i').replace("æ", "ae").replace("&", " and ").replace(OTHER, " ").trim()

    private fun umlauts(s: String) = s.lowercase(Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")

    /** Wie gut passt das Land? 0 ist am besten, null heißt gar nicht. [shown] ist der Name, der in der App steht. */
    fun rank(q: String, shown: String, names: Set<String>): Int? {
        val p = plain(q); val s = plain(shown)
        if (p.isEmpty()) return null
        fun begins(n: String) = n.startsWith(p) || n.contains(" $p")
        return when {
            s == p || p in names -> 0
            s.startsWith(p) -> 1
            // Bei einem einzelnen Buchstaben kämen sonst Länder, deren sichtbarer Name nichts damit zu tun hat.
            begins(s) || p.length > 1 && names.any { begins(it) } -> 2
            s.contains(p) -> 3
            else -> null
        }
    }

    private val MARKS = Regex("\\p{M}+")
    private val OTHER = Regex("[^\\p{L}\\p{N}]+")
}
