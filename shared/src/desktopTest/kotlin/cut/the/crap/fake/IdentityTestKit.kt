package cut.the.crap.fake

import cut.the.crap.data.preferences.RecoveryReminderStore
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.identity.IdentityFileCodec
import cut.the.crap.identity.IdentityFiles
import cut.the.crap.identity.IdentityManager
import cut.the.crap.platform.FileAccess
import cut.the.crap.platform.JvmCryptoProvider
import cut.the.crap.platform.JvmSymmetricCrypto
import cut.the.crap.ui.content.settings.identity.IdentityViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In memory, so view-model tests stay on the test scheduler (DataStore completes on its own thread). */
class FakeRecoveryReminderStore : RecoveryReminderStore {
    private val done = MutableStateFlow(false)
    override val recoveryReminderDone: Flow<Boolean> = done
    override suspend fun markRecoveryReminderDone() { done.value = true }
    override suspend fun resetRecoveryReminder() { done.value = false }
}

fun testIdentityPreferences(): FakeRecoveryReminderStore = FakeRecoveryReminderStore()

/** The real file codec at a test-friendly iteration count; the format is pinned in `IdentityFileTest`. */
fun testIdentityFiles(manager: IdentityManager, iterations: Int = 1000): IdentityFiles =
    IdentityFiles(
        manager,
        IdentityFileCodec(JvmSymmetricCrypto(), JvmCryptoProvider(), iterations),
    )

fun testIdentityViewModel(
    manager: IdentityManager,
    repository: FakeIdentityRepository,
    fileAccess: FileAccess = FakeFileAccess(),
    preferences: RecoveryReminderStore = testIdentityPreferences(),
    campaigns: CampaignRepository = FakeCampaignRepository(),
    cpu: CoroutineDispatcher = Dispatchers.Default,
): IdentityViewModel =
    IdentityViewModel(manager, repository, testIdentityFiles(manager), fileAccess, preferences, campaigns, cpu)
