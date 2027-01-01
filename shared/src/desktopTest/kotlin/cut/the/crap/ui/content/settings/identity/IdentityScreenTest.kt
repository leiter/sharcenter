package cut.the.crap.ui.content.settings.identity

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import cut.the.crap.fake.FakeCampaignRepository
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import cut.the.crap.fake.FakeIdentityKeyStore
import cut.the.crap.fake.FakeIdentityRepository
import cut.the.crap.identity.IdentityManager
import cut.the.crap.platform.JvmCryptoProvider
import androidx.navigation.compose.rememberNavController
import cut.the.crap.data.rest.identity.IdentityRepository
import cut.the.crap.platform.FlowNotifier
import cut.the.crap.platform.Notifier
import cut.the.crap.platform.Clipboard
import cut.the.crap.fake.FakeClipboard
import kotlinx.coroutines.runBlocking
import cut.the.crap.fake.testIdentityViewModel
import org.koin.compose.KoinApplication
import org.koin.dsl.module
import kotlin.test.Test

/**
 * Renders the identity screen for real.
 *
 * The view-model tests prove the logic; this proves the screen composes at all, which is the risk
 * with a large Compose file written without a device to try it on. It also pins the two things a
 * user would notice immediately if they broke: which sections appear in which server state, and
 * that nothing destructive happens on a single tap.
 */
@OptIn(ExperimentalTestApi::class)
class IdentityScreenTest {

    private val crypto = JvmCryptoProvider()

    // Only the Notifier goes through Koin — the view model is passed in directly, so the test
    // does not depend on a ViewModelStoreOwner being present in a bare composition.
    // The screen copies through the injected Clipboard (so Android 13+ can skip the app's message).
    private val notifierModule = module {
        single<Notifier> { FlowNotifier() }
        single<Clipboard> { FakeClipboard() }
    }

    private fun ComposeUiTest.scrollTo(text: String) {
        onNodeWithTag(IDENTITY_LIST_TAG).performScrollToNode(hasText(text))
    }

    @Test
    fun `an install with no identity offers to create one`() = runComposeUiTest {
        val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
        val repository = FakeIdentityRepository()

        setContent {
            KoinApplication(application = { modules(notifierModule) }) {
                IdentityScreen(
                    navController = rememberNavController(),
                    viewModel = testIdentityViewModel(manager, repository),
                )
            }
        }
        waitForIdle()

        onNodeWithText("No identity yet").assertIsDisplayed()
        onNodeWithText("Create identity").assertIsDisplayed()
    }

    @Test
    fun `an install with no identity can restore from the phrase, with nothing to confirm`() =
        runComposeUiTest {
            val other = IdentityManager(FakeIdentityKeyStore(), crypto)
            val otherKeyId = runBlocking { other.getOrCreate().keyId }
            val phrase = runBlocking { other.recoveryPhrase()!!.joinToString(" ") }

            val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
            val model = testIdentityViewModel(manager, FakeIdentityRepository())
            setContent {
                KoinApplication(application = { modules(notifierModule) }) {
                    IdentityScreen(
                        navController = rememberNavController(),
                        viewModel = model,
                    )
                }
            }
            waitForIdle()

            scrollTo("Enter a recovery phrase")
            onNodeWithText("24 words separated by spaces").performTextInput(phrase)
            // The button sits below the field: bring it into the window, or the tap lands elsewhere.
            scrollTo("Restore")
            onNodeWithText("Restore").performClick()
            waitForIdle()

            // Nothing to replace, so no "Replace this identity?" warning in between.
            onNodeWithText("Replace this identity?").assertDoesNotExist()
            waitUntil(timeoutMillis = 5_000) { model.state.value.keyId == otherKeyId }
        }

    @Test
    fun `a registered install shows its user, devices and recovery phrase section`() =
        runComposeUiTest {
            val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
            runBlocking { manager.getOrCreate() }
            val repository = FakeIdentityRepository.registered(
                FakeIdentityRepository.key("k1", "Phone"),
                FakeIdentityRepository.key("k2", "Laptop", revokedAt = 500),
            )

            setContent {
                KoinApplication(application = { modules(notifierModule) }) {
                    IdentityScreen(
                        navController = rememberNavController(),
                        viewModel = testIdentityViewModel(manager, repository),
                    )
                }
            }
            waitForIdle()

            onNodeWithText("user-1").assertIsDisplayed()
            onNodeWithText("Phone").assertIsDisplayed()
            // The revoked device stays listed, with its revocation shown rather than hidden.
            onNodeWithText("Laptop").assertIsDisplayed()

            // The rest is below the fold of any test window; the list is scrollable.
            scrollTo("Recovery phrase")
            onNodeWithText("Recovery phrase").assertIsDisplayed()
            scrollTo("Reset identity")
            onNodeWithText("Reset identity").assertIsDisplayed()
            scrollTo("Reset")
            onNodeWithText("Reset").assertIsDisplayed()
        }

    @Test
    fun `showing the recovery phrase takes a confirmation, not one tap`() = runComposeUiTest {
        val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
        runBlocking { manager.getOrCreate() }
        val repository = FakeIdentityRepository.registered(FakeIdentityRepository.key("k1"))

        setContent {
            KoinApplication(application = { modules(notifierModule) }) {
                IdentityScreen(
                    navController = rememberNavController(),
                    viewModel = testIdentityViewModel(manager, repository),
                )
            }
        }
        waitForIdle()

        scrollTo("Show recovery phrase")
        onNodeWithText("Show recovery phrase").performClick()
        waitForIdle()

        // The dialog, not the words. The first 24-word render must never be one tap away.
        onNodeWithText("Show your recovery phrase?").assertIsDisplayed()
    }

    @Test
    fun `resetting asks first and says what is lost`() = runComposeUiTest {
        val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
        runBlocking { manager.getOrCreate() }
        val repository = FakeIdentityRepository.registered(FakeIdentityRepository.key("k1"))

        setContent {
            KoinApplication(application = { modules(notifierModule) }) {
                IdentityScreen(
                    navController = rememberNavController(),
                    viewModel = testIdentityViewModel(manager, repository),
                )
            }
        }
        waitForIdle()

        scrollTo("Reset identity")
        // The button, not the section header — they used to share a label, which is exactly the
        // ambiguity a user faces too.
        onNodeWithText("Reset").performClick()
        waitForIdle()

        onNodeWithText("Reset your identity?").assertIsDisplayed()
        onNodeWithText("permanently unmanageable", substring = true).assertIsDisplayed()
        // Still there: confirming is a separate, deliberate tap.
        assert(runBlocking { manager.current() } != null)
    }


    // --- identity file and deletion (plan E4, DEL3) -------------------------------------------

    private fun ComposeUiTest.showRegistered(campaigns: FakeCampaignRepository = FakeCampaignRepository()) {
        val manager = IdentityManager(FakeIdentityKeyStore(), crypto)
        runBlocking { manager.getOrCreate() }
        val repository = FakeIdentityRepository.registered(FakeIdentityRepository.key("k1"))
        setContent {
            KoinApplication(application = { modules(notifierModule) }) {
                IdentityScreen(
                    navController = rememberNavController(),
                    viewModel = testIdentityViewModel(manager, repository, campaigns = campaigns),
                )
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.inDialog(text: String) = onNode(hasText(text) and hasAnyAncestor(isDialog()))

    @Test
    fun `exporting needs the same long-enough password twice`() = runComposeUiTest {
        showRegistered()

        scrollTo("Export identity file")
        onNodeWithText("Export identity file").performClick()
        waitForIdle()
        onNodeWithText("Export your identity?").assertIsDisplayed()

        onNodeWithText("Password (at least 10 characters)").performTextInput("short")
        onNodeWithText("Repeat password").performTextInput("short")
        inDialog("Export identity file").assertIsNotEnabled()

        onNodeWithText("Password (at least 10 characters)").performTextInput(" but now long")
        onNodeWithText("The passwords do not match.").assertIsDisplayed()
        inDialog("Export identity file").assertIsNotEnabled()

        onNodeWithText("Repeat password").performTextInput(" but now long")
        inDialog("Export identity file").assertIsEnabled()
    }

    @Test
    fun `importing over an existing identity warns first`() = runComposeUiTest {
        showRegistered()

        scrollTo("Import identity file")
        onNodeWithText("Import identity file").performClick()
        waitForIdle()

        onNodeWithText("Replace this identity?").assertIsDisplayed()
    }

    @Test
    fun `deleting names the owned campaigns and wants the word typed`() = runComposeUiTest {
        val campaigns = FakeCampaignRepository(
            summaries = listOf(FakeCampaignRepository.summary("mine", role = "owner")),
        )
        showRegistered(campaigns)

        scrollTo("Delete identity")
        onNodeWithText("Delete").performClick()
        waitForIdle()

        onNodeWithText("Delete your identity?").assertIsDisplayed()
        onNodeWithText("1 campaign(s) you own", substring = true).assertIsDisplayed()
        inDialog("Delete").assertIsNotEnabled()

        onNodeWithText("Type DELETE to confirm").performTextInput("delete")
        inDialog("Delete").assertIsNotEnabled()
        onNodeWithText("Type DELETE to confirm").performTextReplacement("DELETE")
        inDialog("Delete").assertIsEnabled()
    }
}
