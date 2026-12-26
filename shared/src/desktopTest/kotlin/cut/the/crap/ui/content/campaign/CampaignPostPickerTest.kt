package cut.the.crap.ui.content.campaign

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The share-sheet campaign picker.
 *
 * What these pin is the reason it was rewritten: the old picker flattened every post of every
 * country into one unsearchable list and never showed the country, so the only way to find your
 * country's text was to leave the share sheet and copy it out of the Campaigns tab by hand. So:
 * the country is on screen, typing narrows to it, and picking takes as few taps as the data
 * allows — one, when the country has only one post.
 */
@OptIn(ExperimentalTestApi::class)
class CampaignPostPickerTest {

    private fun post(language: String, id: String, text: String) = CampaignPost(id, language, text)

    private fun country(
        code: String,
        name: String,
        posts: List<CampaignPost>,
        languages: List<String> = posts.map { it.language }.distinct(),
    ) = CampaignCountry(
        countryCode = code,
        countryName = name,
        flag = "",
        defaultLanguage = languages.firstOrNull() ?: "en",
        languages = languages,
        url = "",
        hasParliamentAction = false,
        posts = posts,
        contacts = emptyList(),
    )

    private val italy = country("it", "Italia", listOf(post("it", "IT-1", "Testo italiano")))
    private val austria = country("at", "Österreich", listOf(post("de", "AT-1", "Text aus Wien")))
    private val switzerland = country(
        "ch",
        "Schweiz",
        listOf(
            post("de", "CH-1", "Deutscher Text"),
            post("fr", "CH-2", "Texte français"),
        ),
    )

    /** A country the campaign covers but has written nothing for — nothing to pick from it. */
    private val malta = country("mt", "Malta", emptyList(), languages = listOf("en"))

    private val campaign = Campaign(
        name = "abu-safiya",
        version = 1,
        locateUrl = null,
        countries = listOf(italy, austria, switzerland, malta),
        id = "abu-safiya",
        title = "Freiheit für Abu Safiya",
    )

    @Test
    fun `countries are listed by name, not by post id`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = {})
        }
        onNodeWithText("Italia").assertIsDisplayed()
        onNodeWithText("Österreich").assertIsDisplayed()
        onNodeWithText("Schweiz").assertIsDisplayed()
    }

    @Test
    fun `a country the campaign wrote nothing for is not offered`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = {})
        }
        onNodeWithText("Malta").assertDoesNotExist()
    }

    @Test
    fun `typing narrows the list to the country searched for`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = {})
        }
        onNodeWithTag(CAMPAIGN_PICKER_SEARCH_TAG).performTextInput("ital")
        onNodeWithText("Italia").assertIsDisplayed()
        onNodeWithText("Schweiz").assertDoesNotExist()
    }

    @Test
    fun `the search ignores accents, as the campaigns tab does`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = {})
        }
        // Nobody types the umlaut on a phone keyboard.
        onNodeWithTag(CAMPAIGN_PICKER_SEARCH_TAG).performTextInput("oster")
        onNodeWithText("Österreich").assertIsDisplayed()
        onNodeWithText("Italia").assertDoesNotExist()
    }

    @Test
    fun `a country with one post is picked in a single tap`() = runComposeUiTest {
        var picked: CampaignPostPick? = null
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = { picked = it })
        }

        onNodeWithText("Italia").performClick()

        val pick = picked
        assertTrue(pick != null, "tapping a single-post country must pick it, not open a sublevel")
        assertEquals("Testo italiano", pick.post.text)
        assertEquals("it", pick.country.countryCode)
        assertEquals("abu-safiya", pick.campaignId)
    }

    @Test
    fun `a country with several posts opens them instead of guessing`() = runComposeUiTest {
        var picked: CampaignPostPick? = null
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = { picked = it })
        }

        onNodeWithText("Schweiz").performClick()

        assertNull(picked, "a country with a choice to make must not pick on the user's behalf")
        onNodeWithText("Deutscher Text").assertIsDisplayed()
        onNodeWithText("Texte français").assertIsDisplayed()
    }

    @Test
    fun `picking one of several posts reports that post`() = runComposeUiTest {
        var picked: CampaignPostPick? = null
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = { picked = it })
        }

        onNodeWithText("Schweiz").performClick()
        onNodeWithText("Texte français").performClick()

        val pick = picked
        assertTrue(pick != null, "picking a post must report it")
        assertEquals("CH-2", pick.post.id)
        assertEquals("fr", pick.post.language)
        assertEquals("ch", pick.country.countryCode)
    }

    @Test
    fun `the post level can be left again`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign), onPick = {})
        }

        onNodeWithText("Schweiz").performClick()
        onNodeWithText("Back to countries").performClick()

        onNodeWithText("Italia").assertIsDisplayed()
    }

    @Test
    fun `two campaigns covering the same country both stay pickable`() = runComposeUiTest {
        // The country code alone is not a key: it collided across campaigns in the flat version.
        val other = campaign.copy(
            id = "gaza-politik",
            title = "Gaza-Politik",
            countries = listOf(country("it", "Italia", listOf(post("it", "GP-1", "Altro testo")))),
        )
        setContent {
            CampaignPostPickerBody(campaigns = listOf(campaign, other), onPick = {})
        }
        onNodeWithTag(CAMPAIGN_PICKER_SEARCH_TAG).performTextInput("italia")
        onAllNodesWithText("Italia").assertCountEquals(2)
    }

    // --- The remembered country ---------------------------------------------------------------
    //
    // One person answers posts for one country over and over, so the list being searched almost
    // always has a near-certain answer in it. These pin that the answer is offered rather than
    // imposed: first in the list and labelled, never auto-picked.

    @Test
    fun `the country last used is listed first, ahead of registry order`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                lastCountryByCampaign = mapOf("abu-safiya" to "ch"),
            )
        }
        // Italy leads the campaign's own registry order; Switzerland was last used, so it leads
        // now. Asserted by where the rows actually sit, not by their presence.
        val swiss = onNodeWithText("Schweiz").fetchSemanticsNode().positionInRoot.y
        val italy = onNodeWithText("Italia").fetchSemanticsNode().positionInRoot.y
        assertTrue(swiss < italy, "last-used country must sort above registry order ($swiss, $italy)")
        onNodeWithText("Last used · DE, FR").assertIsDisplayed()
    }

    @Test
    fun `the remembered country is still only offered, never picked for you`() = runComposeUiTest {
        var picked: CampaignPostPick? = null
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = { picked = it },
                lastCountryByCampaign = mapOf("abu-safiya" to "it"),
            )
        }
        assertNull(picked, "opening the picker must not pick anything on its own")
        onNodeWithText("Italia").assertIsDisplayed()
    }

    @Test
    fun `a remembered country from another campaign does not promote this one`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                // Same country code, different campaign: membership is plural and the preference
                // is per campaign.
                lastCountryByCampaign = mapOf("gaza-politik" to "ch"),
            )
        }
        onNodeWithText("Last used · DE, FR").assertDoesNotExist()
    }

    @Test
    fun `a remembered country that the campaign no longer covers is ignored`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                lastCountryByCampaign = mapOf("abu-safiya" to "xx"),
            )
        }
        // No crash, no empty list, no phantom row — just the ordinary list.
        onNodeWithText("Italia").assertIsDisplayed()
        onNodeWithText("Schweiz").assertIsDisplayed()
    }

    @Test
    fun `an empty campaign list says so rather than showing nothing`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(campaigns = emptyList(), onPick = {})
        }
        onNodeWithText("No campaign posts available").assertIsDisplayed()
    }
}
