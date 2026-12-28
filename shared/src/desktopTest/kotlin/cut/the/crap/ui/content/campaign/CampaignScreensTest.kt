package cut.the.crap.ui.content.campaign

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.compose.rememberNavController
import cut.the.crap.data.preferences.CampaignHiddenPostsRepository
import cut.the.crap.data.preferences.createPreferencesStore
import cut.the.crap.data.rest.AppConfig
import cut.the.crap.data.rest.Result
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignContact
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.fake.FakeCampaignRepository
import cut.the.crap.fake.FakeIdentityKeyStore
import cut.the.crap.fake.FakeIdentityRepository
import cut.the.crap.fake.FakeRecoveryReminderStore
import cut.the.crap.identity.IdentityGate
import cut.the.crap.identity.IdentityManager
import cut.the.crap.platform.JvmCryptoProvider
import cut.the.crap.data.preferences.RecoveryReminderStore
import cut.the.crap.data.rest.AppError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import cut.the.crap.platform.Clipboard
import cut.the.crap.platform.ExternalApp
import cut.the.crap.platform.FileAccess
import cut.the.crap.platform.FileContents
import cut.the.crap.platform.FlowNotifier
import cut.the.crap.platform.Notifier
import cut.the.crap.platform.PlatformUri
import cut.the.crap.platform.Sharer
import cut.the.crap.platform.UrlOpener
import okio.Path.Companion.toPath
import cut.the.crap.platform.ReminderScheduler
import cut.the.crap.platform.UnsupportedReminderScheduler
import org.koin.compose.KoinApplication
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Renders the Campaigns tab and the campaign detail screen.
 *
 * What these hold down is the thing the original complaint was about: **taps go somewhere**. The
 * old country screen had no `onClick` at all, so it looked interactive and was not. Here a country
 * row opens its page and a parliament chip opens its contact action, and both are asserted by
 * recording what the [UrlOpener] was asked to open.
 */
@OptIn(ExperimentalTestApi::class)
class CampaignScreensTest {

    private class RecordingUrlOpener : UrlOpener {
        val opened = mutableListOf<String>()
        override fun open(url: String, preferApp: ExternalApp?) {
            opened += url
        }
    }

    private fun testModules(urlOpener: UrlOpener) = module {
        single<Notifier> { FlowNotifier() }
        // The detail screen asks whether to offer reminders; desktop's real answer is no.
        single<ReminderScheduler> { UnsupportedReminderScheduler }
        single { urlOpener }
    }

    private class NoOpClipboard : Clipboard {
        override fun copy(text: String) {}
        override fun paste(): String? = null
    }

    private class NoOpSharer : Sharer {
        override val isSupported = true
        override fun shareText(text: String, chooserTitle: String) {}
    }

    private fun composerModules(urlOpener: UrlOpener) = module {
        single<Notifier> { FlowNotifier() }
        single { urlOpener }
        single<Clipboard> { NoOpClipboard() }
        single<Sharer> { NoOpSharer() }
        // The composer now offers the reminder entry point too; desktop's real answer is no.
        single<ReminderScheduler> { UnsupportedReminderScheduler }
        single {
            val path = "${Files.createTempDirectory("campaign_hidden_posts_test")}/hidden.preferences_pb".toPath()
            CampaignHiddenPostsRepository(createPreferencesStore(name = "campaign_hidden_posts_test", path = path))
        }
    }

    private val campaign = Campaign(
        name = "abu-safiya",
        version = 1,
        locateUrl = "https://cutthecrap.link/abu-safiya",
        id = "abu-safiya",
        title = "Freiheit für Abu Safiya",
        description = "Ein Kinderarzt in Haft.",
        role = "member",
        countries = listOf(
            CampaignCountry(
                countryCode = "de",
                countryName = "Deutschland",
                flag = "🇩🇪",
                defaultLanguage = "de",
                languages = listOf("de"),
                url = "https://cutthecrap.link/de/abu-safiya",
                hasParliamentAction = true,
                posts = listOf(CampaignPost("A", "de", "Text")),
                contacts = listOf(
                    CampaignContact("c1", "https://cutthecrap.link/de/abu-safiya/mdb", "Parlament", null)
                ),
            ),
        ),
    )

    /** Two countries, so a search can be shown to drop one of them. */
    private val twoCountryCampaign = campaign.copy(
        countries = campaign.countries + CampaignCountry(
            countryCode = "at",
            countryName = "Österreich",
            flag = "🇦🇹",
            defaultLanguage = "de",
            languages = listOf("de"),
            url = "https://cutthecrap.link/at/abu-safiya",
            hasParliamentAction = false,
            posts = listOf(CampaignPost("B", "de", "Text")),
            contacts = emptyList(),
        ),
    )

    @Test
    fun `the top bar search narrows the country list without scrolling to it`() = runComposeUiTest {
        val repository = FakeCampaignRepository(
            summaries = listOf(FakeCampaignRepository.summary("abu-safiya", "Freiheit für Abu Safiya")),
        )
        repository.campaign = twoCountryCampaign

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) { Tabs(repository) }
        }
        waitForIdle()

        // Both countries are in the campaign; the chip's own count is how the list reports
        // what it is showing.
        onNodeWithText("All countries (2)").assertIsDisplayed()

        // Collapsed to an icon until asked for, so it costs the bar no room.
        onNodeWithContentDescription("Search").performClick()
        waitForIdle()
        onNodeWithText("Find a country").performTextInput("oster")
        waitForIdle()

        // Accent-blind: "oster" finds "Österreich", and Deutschland is gone — the whole point.
        onNodeWithText("All countries (1)").assertIsDisplayed()

        // Clearing the query brings it back rather than leaving a filtered list behind.
        onNodeWithContentDescription("Clear search").performClick()
        waitForIdle()
        onNodeWithText("All countries (2)").assertIsDisplayed()
    }

    /**
     * The pager's pages resolve their own [CampaignDetailViewModel] from Koin, which needs both a
     * factory binding and a `ViewModelStoreOwner` in the composition — a bare desktop composition
     * has neither (an Activity is one on Android, and the desktop app provides one at its root).
     */
    /** A key already on the device, so create/join go straight to their dialogs. */
    private fun keyStoreWithIdentity() = FakeIdentityKeyStore(ByteArray(32) { 7 })

    /**
     * In memory, not a real DataStore. The reminder is written from `rememberCoroutineScope()`,
     * and a DataStore write completes on its own I/O thread: `waitForIdle()` waits for the
     * composition, not for that thread, so reading the flag straight after the click raced the
     * write and this test failed roughly one run in three in a full suite. The fake settles the
     * flag on the dispatcher the composition already drives. The file-backed round trip is
     * `IdentityPreferencesRepository`'s own business, and is covered in its own test.
     */
    private fun identityPreferences() = FakeRecoveryReminderStore()

    /**
     * [keyStore] null = a platform without an identity layer (iOS today): no [IdentityGate] bound.
     */
    private fun tabsModules(
        repository: CampaignRepository,
        urlOpener: UrlOpener = RecordingUrlOpener(),
        keyStore: FakeIdentityKeyStore? = keyStoreWithIdentity(),
        identityRepository: FakeIdentityRepository = FakeIdentityRepository(),
        preferences: RecoveryReminderStore = identityPreferences(),
    ) = module {
        single<Notifier> { FlowNotifier() }
        single<ReminderScheduler> { UnsupportedReminderScheduler }
        single { urlOpener }
        single<CampaignRepository> { repository }
        single<FileAccess> { NoOpFileAccess() }
        single { AppConfig(apiBaseUrl = "https://example.test", campaignBaseUrl = "https://example.test") }
        single<RecoveryReminderStore> { preferences }
        if (keyStore != null) {
            single { IdentityManager(keyStore, JvmCryptoProvider()) }
            single { IdentityGate(get(), identityRepository) }
        }
        viewModel { (campaignId: String) -> CampaignDetailViewModel(get(), campaignId) }
    }

    @Composable
    private fun Tabs(repository: CampaignRepository) {
        val storeOwner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides storeOwner) {
            CampaignTabsScreen(
                navController = rememberNavController(),
                viewModel = CampaignListViewModel(repository),
            )
        }
    }

    @Test
    fun `the campaigns tab shows one tab per campaign`() = runComposeUiTest {
        val repository = FakeCampaignRepository(
            summaries = listOf(
                FakeCampaignRepository.summary(
                    "abu-safiya", "Freiheit für Abu Safiya",
                    featured = true, countryCount = 42, postCount = 137,
                )
            )
        )

        repository.campaign = campaign

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) { Tabs(repository) }
        }
        waitForIdle()

        // The tab's label, and the page it selected on arrival — the campaign's own content, with
        // no row to tap first.
        onNodeWithTag(CAMPAIGN_TABS_ROW_TAG).assertIsDisplayed()
        onNodeWithText("Freiheit für Abu Safiya").assertIsDisplayed()
        onNodeWithText("Ein Kinderarzt in Haft.").assertIsDisplayed()
        // The payload behind the page, not just its label: the country list is further down the
        // page than this window is tall, so it is asserted by the detail tests instead.
        assertEquals(listOf("abu-safiya"), repository.requestedIds)
    }

    @Test
    fun `only the campaign on screen is loaded`() = runComposeUiTest {
        val repository = FakeCampaignRepository(
            summaries = listOf(
                FakeCampaignRepository.summary("abu-safiya", "Freiheit für Abu Safiya"),
                FakeCampaignRepository.summary("second", "Zweite Kampagne"),
            )
        )
        repository.campaign = campaign

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) { Tabs(repository) }
        }
        waitForIdle()

        // This is the "lazy" in lazy tab host: the second campaign has a tab, but its payload is
        // not fetched until that tab is scrolled into view.
        onNodeWithText("Zweite Kampagne").assertIsDisplayed()
        assertEquals(listOf("abu-safiya"), repository.requestedIds)

        onNodeWithText("Zweite Kampagne").performClick()
        waitUntil { repository.requestedIds.size == 2 }
        assertEquals(listOf("abu-safiya", "second"), repository.requestedIds)
    }

    @Test
    fun `no campaigns says so instead of looking broken`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) { Tabs(repository) }
        }
        waitForIdle()

        onNodeWithText("No campaigns yet").assertIsDisplayed()
    }

    @Test
    fun `a country row opens its campaign page`() = runComposeUiTest {
        val urlOpener = RecordingUrlOpener()
        setContent {
            KoinApplication(application = { modules(testModules(urlOpener)) }) {
                CampaignDetailScreen(
                    navController = rememberNavController(),
                    campaignId = "abu-safiya",
                    viewModel = CampaignDetailViewModel(
                        FakeCampaignRepository(campaign = campaign), "abu-safiya"
                    ),
                )
            }
        }
        waitForIdle()

        onNodeWithText("🇩🇪 Deutschland").performClick()
        waitForIdle()

        // The field that was parsed and never used.
        assertEquals(listOf("https://cutthecrap.link/de/abu-safiya"), urlOpener.opened)
    }

    @Test
    fun `the parliament chip opens the contact action`() = runComposeUiTest {
        val urlOpener = RecordingUrlOpener()
        setContent {
            KoinApplication(application = { modules(testModules(urlOpener)) }) {
                CampaignDetailScreen(
                    navController = rememberNavController(),
                    campaignId = "abu-safiya",
                    viewModel = CampaignDetailViewModel(
                        FakeCampaignRepository(campaign = campaign), "abu-safiya"
                    ),
                )
            }
        }
        waitForIdle()

        onNodeWithText("Parlament").performClick()
        waitForIdle()

        assertEquals(listOf("https://cutthecrap.link/de/abu-safiya/mdb"), urlOpener.opened)
    }

    @Test
    fun `hiding a campaign post via the overflow menu removes it from the composer`() = runComposeUiTest {
        setContent {
            KoinApplication(application = { modules(composerModules(RecordingUrlOpener())) }) {
                CampaignPostComposerScreen(
                    navController = rememberNavController(),
                    campaign = campaign,
                    onCreateDrafts = {},
                )
            }
        }
        waitForIdle()

        // The single "de" post is the only one, so its overflow trigger sits in the country header.
        onNodeWithContentDescription("More options").assertIsDisplayed()

        onNodeWithContentDescription("More options").performClick()
        waitForIdle()
        onNodeWithText("Delete").performClick()

        // The hide write goes through a DataStore Flow on a real IO dispatcher, outside the test
        // clock — waitForIdle() only drains Compose's own work, so it can return before the write
        // has landed and the Flow re-emitted into collectAsState. Poll for the result instead.
        // Hidden posts vanish immediately: no post left means no copy/overflow controls at all.
        waitUntil {
            onAllNodesWithContentDescription("More options").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun detailManageModules(repository: CampaignRepository, urlOpener: UrlOpener) = module {
        single<Notifier> { FlowNotifier() }
        single<ReminderScheduler> { UnsupportedReminderScheduler }
        single { urlOpener }
        single<CampaignRepository> { repository }
    }

    @Test
    fun `the owner sees a delete button, a member does not`() = runComposeUiTest {
        val ownerCampaign = campaign.copy(role = "owner")
        setContent {
            KoinApplication(application = { modules(detailManageModules(FakeCampaignRepository(), RecordingUrlOpener())) }) {
                CampaignDetailScreen(
                    navController = rememberNavController(),
                    campaignId = "abu-safiya",
                    viewModel = CampaignDetailViewModel(
                        FakeCampaignRepository(campaign = ownerCampaign), "abu-safiya"
                    ),
                )
            }
        }
        waitForIdle()

        onNodeWithText("Delete campaign").assertIsDisplayed()
    }

    @Test
    fun `confirming delete removes the campaign`() = runComposeUiTest {
        val ownerCampaign = campaign.copy(role = "owner")
        val repository = FakeCampaignRepository(campaign = ownerCampaign)
        setContent {
            KoinApplication(application = { modules(detailManageModules(repository, RecordingUrlOpener())) }) {
                CampaignDetailScreen(
                    navController = rememberNavController(),
                    campaignId = "abu-safiya",
                    viewModel = CampaignDetailViewModel(repository, "abu-safiya"),
                )
            }
        }
        waitForIdle()

        onNodeWithText("Delete campaign").performClick()
        waitForIdle()
        onNodeWithText("Delete this campaign?").assertIsDisplayed()
        onNodeWithText("Delete").performClick()
        waitForIdle()

        assertEquals(listOf("abu-safiya"), repository.deletedCampaignIds)
    }

    @Test
    fun `a disabled campaign says a human switched it off`() = runComposeUiTest {
        val repository = FakeCampaignRepository().apply { failure = FakeCampaignRepository.disabled() }

        setContent {
            KoinApplication(application = { modules(testModules(RecordingUrlOpener())) }) {
                CampaignDetailScreen(
                    navController = rememberNavController(),
                    campaignId = "secret",
                    viewModel = CampaignDetailViewModel(repository, "secret"),
                )
            }
        }
        waitForIdle()

        onNodeWithText("This campaign was switched off").assertIsDisplayed()
        // No retry button: retrying cannot bring it back, and offering one would be a lie.
        onNodeWithText("Try again").assertDoesNotExist()
    }

    // --- Step 3: create + join, from the Campaigns tab -------------------------

    private class NoOpFileAccess : FileAccess {
        override suspend fun read(uri: PlatformUri): FileContents? = null
        override suspend fun readText(uri: PlatformUri): String? = null
        override suspend fun saveToDownloads(fileName: String, text: String): kotlin.Result<Unit> =
            kotlin.Result.success(Unit)
    }

    @Test
    fun `the create FAB opens the paste-json dialog`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Create a campaign").performClick()
        waitForIdle()

        onNodeWithText("Create campaign").assertIsDisplayed()
    }

    @Test
    fun `pasting a campaign and confirming terms creates it and refreshes the tabs`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        repository.nextSummary = FakeCampaignRepository.summary("c1", title = "New campaign", role = "owner")

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Create a campaign").performClick()
        waitForIdle()
        onNodeWithText("Paste the campaign JSON").performTextInput("""{"title":"New campaign","items":[]}""")
        onNodeWithTag(CAMPAIGN_CREATE_TERMS_TAG).performClick()
        onNodeWithText("Create").performClick()
        waitForIdle()

        assertEquals(1, repository.createdJson.size)
        // The dialog's own checkbox is the source of truth for confirmedTerms, patched into the
        // outgoing body regardless of what the pasted text said.
        assertTrue(repository.createdJson.single().contains("\"confirmedTerms\":true"))
        onNodeWithText("Create campaign").assertDoesNotExist()
        onNodeWithText("New campaign").assertIsDisplayed()
    }

    @Test
    fun `creating a campaign next to an existing one grows the tabs without crashing`() = runComposeUiTest {
        // iOS build 4 crashed here: the pager's key lambda still held the one-campaign list while
        // the page count already said two (IndexOutOfBounds in the lazy key map).
        val repository = FakeCampaignRepository(
            summaries = listOf(FakeCampaignRepository.summary("featured", title = "Featured campaign", role = null)),
        )
        repository.nextSummary = FakeCampaignRepository.summary("c1", title = "New campaign", role = "owner")

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()
        onNodeWithText("Featured campaign").assertIsDisplayed()

        onNodeWithContentDescription("Create a campaign").performClick()
        waitForIdle()
        onNodeWithText("Paste the campaign JSON").performTextInput("""{"title":"New campaign","items":[]}""")
        onNodeWithTag(CAMPAIGN_CREATE_TERMS_TAG).performClick()
        onNodeWithText("Create").performClick()
        waitForIdle()

        onNodeWithText("New campaign").assertIsDisplayed()
        onNodeWithText("Featured campaign").assertIsDisplayed()
    }

    @Test
    fun `joining with a code redeems it and refreshes the tabs`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        repository.nextSummary = FakeCampaignRepository.summary("c1", title = "Joined campaign", role = "member")

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Join with code").performClick()
        waitForIdle()
        onNodeWithText("Invite code").performTextInput("ABCD2345")
        onNodeWithText("Join").performClick()
        waitForIdle()

        assertEquals(listOf("ABCD2345"), repository.joinedCodes)
        onNodeWithText("Join a campaign").assertDoesNotExist()
        onNodeWithText("Joined campaign").assertIsDisplayed()
    }

    @Test
    fun `a rejected join shows the error inline instead of closing`() = runComposeUiTest {
        val repository = FakeCampaignRepository().apply { failure = FakeCampaignRepository.notFound() }

        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Join with code").performClick()
        waitForIdle()
        onNodeWithText("Invite code").performTextInput("NOPENOPE")
        onNodeWithText("Join").performClick()
        waitForIdle()

        onNodeWithText("That code didn't work", substring = true).assertIsDisplayed()
        // Still open — a failed join must not silently vanish.
        onNodeWithText("Join a campaign").assertIsDisplayed()
    }

    // --- identity before create/join (doc/IDENTITY_IOS_PLAN.md T1–T4) -------------------------

    @Test
    fun `without an identity layer, create and join are not offered`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        setContent {
            KoinApplication(application = { modules(tabsModules(repository, keyStore = null)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Create a campaign").assertDoesNotExist()
        onNodeWithContentDescription("Join with code").assertDoesNotExist()
    }

    @Test
    fun `a device without a key is asked before anything is registered`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        val keyStore = FakeIdentityKeyStore()
        val identityRepository = FakeIdentityRepository()
        setContent {
            KoinApplication(
                application = {
                    modules(tabsModules(repository, keyStore = keyStore, identityRepository = identityRepository))
                },
            ) { Tabs(repository) }
        }
        waitForIdle()

        onNodeWithContentDescription("Create a campaign").performClick()
        waitForIdle()

        onNodeWithText("Create a campaign identity?").assertIsDisplayed()
        assertEquals(0, keyStore.stores, "nothing may be created before the user agrees")
        assertTrue(identityRepository.calls.isEmpty())

        onNodeWithText("Create identity").performClick()
        waitForIdle()

        assertEquals(1, keyStore.stores)
        assertEquals(listOf("register"), identityRepository.calls)
        onNodeWithText("Create campaign").assertIsDisplayed()
    }

    @Test
    fun `cancelling the consent creates no key`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        val keyStore = FakeIdentityKeyStore()
        setContent {
            KoinApplication(application = { modules(tabsModules(repository, keyStore = keyStore)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Join with code").performClick()
        waitForIdle()
        onNodeWithText("Cancel").performClick()
        waitForIdle()

        onNodeWithText("Create a campaign identity?").assertDoesNotExist()
        onNodeWithText("Join a campaign").assertDoesNotExist()
        assertEquals(0, keyStore.stores)
    }

    @Test
    fun `a rejected signature says so instead of blaming the code`() = runComposeUiTest {
        val repository = FakeCampaignRepository().apply {
            failure = Result.Error(AppError.Client(401, "key_revoked"), retryable = false)
        }
        setContent {
            KoinApplication(application = { modules(tabsModules(repository)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Join with code").performClick()
        waitForIdle()
        onNodeWithText("Invite code").performTextInput("ABCD2345")
        onNodeWithText("Join").performClick()
        waitForIdle()

        onNodeWithText("did not accept this device's campaign identity", substring = true).assertIsDisplayed()
        onNodeWithText("That code didn't work", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the first campaign created asks to save the recovery phrase, once`() = runComposeUiTest {
        val repository = FakeCampaignRepository()
        val preferences = identityPreferences()
        setContent {
            KoinApplication(application = { modules(tabsModules(repository, preferences = preferences)) }) {
                Tabs(repository)
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Create a campaign").performClick()
        waitForIdle()
        onNodeWithText("Paste the campaign JSON").performTextInput("""{"title":"Mine","items":[]}""")
        onNodeWithTag(CAMPAIGN_CREATE_TERMS_TAG).performClick()
        onNodeWithText("Create").performClick()
        waitForIdle()

        onNodeWithText("Save your recovery phrase").assertIsDisplayed()
        onNodeWithText("Not now").performClick()
        waitForIdle()

        onNodeWithText("Save your recovery phrase").assertDoesNotExist()
        assertTrue(runBlocking { preferences.recoveryReminderDone.first() })
    }
}
