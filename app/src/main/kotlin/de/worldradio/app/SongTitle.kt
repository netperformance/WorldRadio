package de.worldradio.app

import java.text.Normalizer

/**
 * Viele Sender schicken im Titelfeld kein Lied, sondern ihren eigenen Namen ("ON AIR - Arab Mix FM").
 * [songOf] gibt nur zurück, was ein Lied sein kann, sonst "". Ein Sendername darf nie als Lied gelten.
 */
object SongTitle {
    private val dash = Regex("""\s+[-–—|]\s+""")
    private val split = Regex("""[^\p{L}\p{N}]+""")
    private val marks = Regex("""\p{Mn}+""")
    private val frequency = Regex("""\b(8[7-9]|9\d|10[0-8])[.,]\d{1,2}\b""")
    private val address = Regex("""(https?://\S+|www\.\S+)""", RegexOption.IGNORE_CASE)
    /** Steht vor dem Lied oder statt des Liedes, ist aber nie der Interpret. */
    private val notice = setOf("on air", "onair", "now on air", "now playing", "live on air", "you are listening to")
    private val nothing = setOf("unknown", "untitled", "no title", "no name", "n a", "null", "undefined", "track", "artist", "unknown artist", "unknown title", "unknown track")
    /** Sagt allein nichts über ein Lied. */
    private val filler = setOf("radio", "fm", "am", "live", "on", "air", "onair", "now", "playing", "stream", "online", "web", "webradio", "station", "the")

    private fun words(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(marks, "").lowercase().split(split).filter { it.isNotEmpty() }
    private fun plain(s: String) = words(s).joinToString(" ")

    /** "Arab Mix FM" oder "Joy 94.9". Das Lied "FM" und "FM Belfast" sind keine Sender. */
    private fun soundsLikeStation(part: String) = words(part).let { it.size > 1 && it.last() == "fm" } || frequency.containsMatchIn(part)
    private fun radioAtEdge(part: String) = words(part).let { it.firstOrNull() == "radio" || it.lastOrNull() == "radio" }

    /** [names]: wie der Sender in der Liste heißt und wie er sich im Datenstrom selbst nennt. */
    fun songOf(title: String, names: List<String>): String {
        val clean = title.trim().trim('-').trim()
        val parts = clean.split(dash).map { it.trim() }.filter { it.isNotEmpty() }
        val own = names.map(::words).filter { it.isNotEmpty() }
        fun extra(part: String) = plain(part) in notice || soundsLikeStation(part) || radioAtEdge(part) && words(part) in own
        val rest = parts.dropWhile(::extra).dropLastWhile(::extra)
        val stripped = rest.size < parts.size
        if (rest.isEmpty() || stripped && rest.size < 2) return "" // "ON AIR - Name": kein Interpret, also kein Lied
        if (rest.size == 1 && radioAtEdge(rest[0])) return "" // "Radio Kairo" kann auch ein anderer Name des Senders sein
        if (rest.all { plain(it) in nothing }) return ""
        val song = if (stripped) rest.joinToString(" - ") else clean
        val told = words(song.replace(address, " "))
        if (told.all { it in filler }) return ""
        if (own.any { name -> told.all { it in name || it in filler } || told.joinToString("") == name.joinToString("") }) return ""
        return song
    }
}
