package cut.the.crap.ui.content.share

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.createPreferencesStore
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import cut.the.crap.fake.FakeCampaignRepository
import cut.the.crap.share.ShareFinish
import cut.the.crap.share.SharedDraftEntry
import okio.Path.Companion.toPath
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The share dialog, driven on the desktop target — which is the point of it living in `commonMain`:
 * the surface Android only ever showed from a share intent can now be opened, filled in and
 * asserted on without a device, and iOS can render the same one.
 *
 * What is asserted here is what the dialog *collects*, not what is done with it: the draft handed
 * back, and which of the three exits produced it.
 */
@OptIn(ExperimentalTestApi::class)
class ShareEditDialogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun history() = CampaignCountryHistoryRepository(
        createPreferencesStore(
            "unused",
            "${tempFolder.newFolder().path}/campaign_country_history.preferences_pb".toPath(),
        )
    )

    private val postLink = "https://x.com/someone/status/1234567890"

    private fun campaignRepository() = FakeCampaignRepository(
        campaign = Campaign(
            name = "abu-safiya",
            version = 1,
            locateUrl = null,
            id = "c1",
            title = "Abu Safiya",
            countries = listOf(
                CampaignCountry(
                    countryCode = "de",
                    countryName = "Germany",
                    flag = "🇩🇪",
                    defaultLanguage = "de",
                    languages = listOf("de"),
                    url = "https://cutthecrap.link/de/abu-safiya",
                    hasParliamentAction = false,
                    posts = listOf(CampaignPost(id = "DE-1", language = "de", text = "Freiheit für Abu Safiya")),
                ),
            ),
        ),
        summaries = listOf(FakeCampaignRepository.summary("c1", title = "Abu Safiya")),
    )

    @Test
    fun `saving hands back the edited link and parsed keywords`() = runComposeUiTest {
        var saved: SharedDraftEntry? = null
        var finish: ShareFinish? = null

        setContent {
            ShareEditDialog(
                initialUrl = postLink,
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { draft, then -> saved = draft; finish = then },
                onCancel = {},
            )
        }

        onNodeWithTag(SHARE_DIALOG_KEYWORDS_TAG).performTextInput("gaza, press ,, freedom")
        onNodeWithText("Save").performClick()

        assertEquals(postLink, saved?.url)
        // Blank entries between the commas are dropped rather than saved as empty keywords.
        assertEquals(listOf("gaza", "press", "freedom"), saved?.keywords)
        assertNull(saved?.comment)
        assertEquals(ShareFinish.SaveOnly, finish)
    }

    @Test
    fun `the X actions appear for a post link and carry the comment`() = runComposeUiTest {
        var saved: SharedDraftEntry? = null
        var finish: ShareFinish? = null

        setContent {
            ShareEditDialog(
                initialUrl = postLink,
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { draft, then -> saved = draft; finish = then },
                onCancel = {},
            )
        }

        // Visible from the start, but dead until there is something to post.
        onNodeWithText("Reply on X").assertIsDisplayed().assertIsNotEnabled()

        onNodeWithTag(SHARE_DIALOG_COMMENT_TAG).performTextInput("  Free him  ")
        onNodeWithText("Reply on X").assertIsEnabled().performClick()

        assertEquals("Free him", saved?.comment)
        assertEquals(ShareFinish.CommentOnX, finish)
        // Typed by hand, so the picker must learn nothing from it.
        assertNull(saved?.campaignId)
        assertNull(saved?.countryCode)
    }

    @Test
    fun `a link that is not a post gets no X actions`() = runComposeUiTest {
        setContent {
            ShareEditDialog(
                initialUrl = "https://www.youtube.com/watch?v=abc123",
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { _, _ -> },
                onCancel = {},
            )
        }

        onNodeWithText("Reply on X").assertDoesNotExist()
        onNodeWithText("Quote on X").assertDoesNotExist()
        onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun `text taken from a campaign is attributed to its country`() = runComposeUiTest {
        var saved: SharedDraftEntry? = null

        setContent {
            ShareEditDialog(
                initialUrl = postLink,
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { draft, _ -> saved = draft },
                onCancel = {},
            )
        }

        onNodeWithText("Use campaign text…").performClick()
        waitUntil { onAllNodesWithText("Germany", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Germany", substring = true).performClick()
        onNodeWithText("Quote on X").performClick()

        assertEquals("Freiheit für Abu Safiya", saved?.comment)
        assertEquals("c1", saved?.campaignId)
        assertEquals("de", saved?.countryCode)
    }

    @Test
    fun `editing picked text drops the country, so the picker learns nothing wrong`() = runComposeUiTest {
        var saved: SharedDraftEntry? = null

        setContent {
            ShareEditDialog(
                initialUrl = postLink,
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { draft, _ -> saved = draft },
                onCancel = {},
            )
        }

        onNodeWithText("Use campaign text…").performClick()
        waitUntil { onAllNodesWithText("Germany", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Germany", substring = true).performClick()
        onNodeWithTag(SHARE_DIALOG_COMMENT_TAG).performTextInput("!")
        onNodeWithText("Save").performClick()

        assertTrue(saved?.comment?.isNotBlank() == true)
        assertNull(saved?.campaignId)
        assertNull(saved?.countryCode)
    }

    @Test
    fun `cancelling saves nothing`() = runComposeUiTest {
        var saves = 0
        var cancelled = false

        setContent {
            ShareEditDialog(
                initialUrl = postLink,
                campaignRepository = campaignRepository(),
                countryHistoryRepository = history(),
                onSave = { _, _ -> saves++ },
                onCancel = { cancelled = true },
            )
        }

        onNodeWithText("Cancel").performClick()

        assertEquals(0, saves)
        assertTrue(cancelled)
    }
}
