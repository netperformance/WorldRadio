package de.worldradio.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SongTitleTest {
    private fun song(title: String, vararg names: String) = SongTitle.songOf(title, names.toList())

    @Test fun sendername_und_ansagen_sind_kein_lied() {
        for ((title, name) in listOf("ON AIR - Arab Mix FM" to "87.8 Mix FM", "Arab Mix FM" to "87.8 Mix FM", "Arab Mix FM - The Best Music" to "87.8 Mix FM",
            "87.8 Mix FM" to "87.8 Mix FM", "Mix 87.8" to "Mix FM", "Mix FM Live" to "Mix FM", "RadioBob" to "Radio BOB!", "Radio Kairo" to "Nile",
            "On Air" to "X", "Live" to "X", "Unknown - Unknown" to "X", "www.mixfm.com" to "X", "-" to "X", " - " to "X", "" to "X", "Fréquence Jazz" to "Frequence Jazz",
            "إذاعة القرآن الكريم" to "إذاعة القرآن الكريم")) assertEquals("$title bei $name", "", song(title, name))
        assertEquals("Name nur aus dem Datenstrom bekannt", "", song("Nile Hits", "87.8 Mix FM", "Nile Hits"))
    }

    @Test fun echte_lieder_bleiben() {
        for ((title, name) in listOf("Queen - Radio Ga Ga" to "Queen Radio", "Michael Jackson - Bad" to "Michael Jackson Radio", "Tagesschau" to "X", "Live - Lightning Crashes" to "Live FM",
            "Steely Dan - FM" to "X", "TV on the Radio - Wolf Like Me" to "X", "Adele - Hello" to "Adele", "Lied a" to "Sender a", "عمرو دياب - تملي معاك" to "87.8 Mix FM",
            "Unknown - Hello" to "X", "Beyoncé - Halo" to "Halo FM", "U2 - One" to "One FM")) assertEquals("$title bei $name", title, song(title, name))
        assertEquals("Adele - Hello", song("ON AIR - Adele - Hello", "Mix FM"))
        assertEquals("Adele - Hello", song("Radio Nil - Adele - Hello - Mix FM", "Radio Nil"))
        assertEquals("Lied", song("- Lied -", "Mix FM"))
    }
}
