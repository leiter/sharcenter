package cut.the.crap.ui.content.campaign

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import cut.the.crap.data.preferences.CountryUse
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

    // --- Usage ranking ------------------------------------------------------------------------
    //
    // One person answers posts for one country over and over, so the list being searched almost
    // always has a near-certain answer in it. These pin that the answer is offered rather than
    // imposed: ranked to the top and labelled, never auto-picked.

    private val day = 86_400_000L
    private val now = 1_700_000_000_000L

    private fun used(count: Int, daysAgo: Int = 0) = CountryUse(count, now - daysAgo * day)

    private fun ComposeUiTest.yOf(text: String) =
        onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `the country used most recently is listed first, ahead of registry order`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf("abu-safiya" to mapOf("ch" to used(count = 1))),
            )
        }
        // Italy leads the campaign's own registry order; Switzerland was used, so it leads now.
        // Asserted by where the rows actually sit, not by their presence.
        assertTrue(yOf("Schweiz") < yOf("Italia"), "a used country must sort above registry order")
        onNodeWithText("Used 1 time · DE, FR").assertIsDisplayed()
    }

    @Test
    fun `recency wins over a higher count from an earlier day`() = runComposeUiTest {
        // The ordering rule, stated: recency first. Austria was used once today, Switzerland forty
        // times but not since yesterday.
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf(
                    "abu-safiya" to mapOf(
                        "ch" to used(count = 40, daysAgo = 1),
                        "at" to used(count = 1, daysAgo = 0),
                    ),
                ),
            )
        }
        assertTrue(yOf("Österreich") < yOf("Schweiz"), "today's country must lead yesterday's")
        assertTrue(yOf("Schweiz") < yOf("Italia"), "both used countries lead the unused one")
    }

    @Test
    fun `the count decides between countries used on the same day`() = runComposeUiTest {
        // And this is what the counter is for. Both were used today, hours apart; the one used far
        // more often leads, which a last-one-wins rule could never express.
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf(
                    "abu-safiya" to mapOf(
                        "ch" to CountryUse(count = 12, lastUsedAtMillis = now - 6 * 3_600_000L),
                        "at" to CountryUse(count = 2, lastUsedAtMillis = now),
                    ),
                ),
            )
        }
        assertTrue(yOf("Schweiz") < yOf("Österreich"), "same day: the more-used country leads")
        onNodeWithText("Used 12 times · DE, FR").assertIsDisplayed()
    }

    @Test
    fun `an exact code match outranks a heavily used substring match`() = runComposeUiTest {
        // A typed query is an instruction, not a hint. "ch" is Switzerland's code and also sits
        // inside "Österreich", so both match — and the exact code must win even though Austria is
        // the country this person uses constantly.
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf("abu-safiya" to mapOf("at" to used(count = 99))),
            )
        }
        onNodeWithTag(CAMPAIGN_PICKER_SEARCH_TAG).performTextInput("ch")
        assertTrue(yOf("Schweiz") < yOf("Österreich"), "the exact code match must lead the usage order")
    }

    @Test
    fun `within one match tier the more-used country leads`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf("abu-safiya" to mapOf("ch" to used(count = 5))),
            )
        }
        // "e" sits inside both Schweiz and Österreich and starts neither, so both land in the same
        // tier and only usage can separate them. Italia drops out entirely.
        onNodeWithTag(CAMPAIGN_PICKER_SEARCH_TAG).performTextInput("e")
        assertTrue(yOf("Schweiz") < yOf("Österreich"), "equal tiers fall back to usage")
    }

    @Test
    fun `a used country is still only offered, never picked for you`() = runComposeUiTest {
        var picked: CampaignPostPick? = null
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = { picked = it },
                usageByCampaign = mapOf("abu-safiya" to mapOf("it" to used(count = 3))),
            )
        }
        assertNull(picked, "opening the picker must not pick anything on its own")
        onNodeWithText("Italia").assertIsDisplayed()
    }

    @Test
    fun `usage from another campaign does not promote this one`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                // Same country code, different campaign: membership is plural and the history is
                // per campaign.
                usageByCampaign = mapOf("gaza-politik" to mapOf("ch" to used(count = 9))),
            )
        }
        onNodeWithText("Used 9 times · DE, FR").assertDoesNotExist()
    }

    @Test
    fun `usage for a country the campaign no longer covers is ignored`() = runComposeUiTest {
        setContent {
            CampaignPostPickerBody(
                campaigns = listOf(campaign),
                onPick = {},
                usageByCampaign = mapOf("abu-safiya" to mapOf("xx" to used(count = 4))),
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
