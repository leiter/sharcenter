package cut.the.crap.ui.content.campaign

import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the country search matches.
 *
 * The list it narrows is around sixty rows long, so the failure that matters is not "returns the
 * wrong order" but "the country is in there and typing its name does not find it" — which is what
 * each of these pins, one typing habit at a time.
 */
class CampaignCountrySearchTest {

    private fun country(code: String, name: String, vararg languages: String) = CampaignCountry(
        countryCode = code,
        countryName = name,
        flag = "",
        defaultLanguage = languages.firstOrNull() ?: "en",
        languages = languages.toList(),
        url = "",
        hasParliamentAction = false,
        posts = listOf(CampaignPost("p", languages.firstOrNull() ?: "en", "Text")),
        contacts = emptyList(),
    )

    private val countries = listOf(
        country("de", "Deutschland", "de"),
        country("at", "Österreich", "de"),
        country("ch", "Schweiz", "de", "fr", "it"),
        country("fr", "France", "fr"),
        country("tr", "Türkiye", "tr"),
        country("cy", "Κύπρος", "el", "en"),
        country("bg", "България", "bg"),
    )

    private fun search(query: String) = countries.applySearch(query).map { it.countryCode }

    @Test
    fun `a blank query keeps the whole list`() {
        assertEquals(countries.size, countries.applySearch("").size)
        assertEquals(countries.size, countries.applySearch("   ").size)
    }

    @Test
    fun `a name matches anywhere in it, not just at the start`() {
        assertEquals(listOf("de"), search("land"))
        assertEquals(listOf("ch"), search("schweiz"))
    }

    @Test
    fun `case is ignored`() {
        assertEquals(listOf("fr"), search("FRANCE"))
        assertEquals(listOf("fr"), search("france"))
    }

    @Test
    fun `accents are ignored, in both directions`() {
        // Nobody types the umlaut on a phone keyboard; typing it must still work.
        assertEquals(listOf("at"), search("oster"))
        assertEquals(listOf("at"), search("Österreich"))
    }

    @Test
    fun `the Turkish dotless i folds to i`() {
        assertEquals(listOf("tr"), search("turkiye"))
    }

    @Test
    fun `a country code matches as a prefix`() {
        assertEquals(listOf("de"), search("de"))
        assertEquals(listOf("bg"), search("bg"))
    }

    @Test
    fun `a language is not matched, so a code answers one country`() {
        // "de" is Austria's and Switzerland's language as well as Germany's code. Answering all
        // three would bury the country actually asked for; the filter chips narrow by language.
        assertEquals(listOf("de"), search("de"))
    }

    @Test
    fun `names in their own script match what a reader of that script types`() {
        assertEquals(listOf("cy"), search("κύπρος"))
        assertEquals(listOf("bg"), search("България"))
    }

    @Test
    fun `surrounding whitespace is forgiven`() {
        assertEquals(listOf("fr"), search("  france "))
    }

    @Test
    fun `a query matching nothing returns nothing rather than everything`() {
        assertEquals(emptyList(), search("atlantis"))
    }
}
