package de.worldradio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CountrySearchTest {
    private val names = Locale.getISOCountries().associateWith { CountrySearch.names(it) }

    private fun find(q: String, app: Locale) = names.mapNotNull { (cc, n) -> CountrySearch.rank(q, Locale("", cc).getDisplayCountry(app), n)?.let { cc to it } }.sortedBy { it.second }.map { it.first }

    @Test fun laender_in_jeder_sprache() {
        val cases = mapOf("cuba" to "CU", "Kuba" to "CU", "CUBA " to "CU", "germany" to "DE", "Deutschland" to "DE", "spain" to "ES", "España" to "ES", "espana" to "ES", "italia" to "IT",
            "usa" to "US", "uk" to "GB", "england" to "GB", "Holland" to "NL", "turkey" to "TR", "tuerkei" to "TR", "turkei" to "TR", "Türkei" to "TR", "österreich" to "AT", "oesterreich" to "AT", "austria" to "AT",
            "ivory coast" to "CI", "cote d'ivoire" to "CI", "日本" to "JP", "japan" to "JP", "Россия" to "RU", "switzerland" to "CH", "suisse" to "CH", "croatia" to "HR", "hrvatska" to "HR", "greece" to "GR", "brazil" to "BR")
        for (app in listOf(Locale.GERMAN, Locale.ENGLISH)) for ((q, cc) in cases) assertEquals("$q ($app)", cc, find(q, app).firstOrNull())
    }

    @Test fun schon_der_anfang_reicht_und_unsinn_findet_nichts() {
        assertTrue("CU" in find("cub", Locale.GERMAN)); assertTrue("DE" in find("germ", Locale.GERMAN))
        assertTrue(find("xyzq", Locale.GERMAN).isEmpty()); assertTrue(find("  ", Locale.GERMAN).isEmpty())
    }
}
