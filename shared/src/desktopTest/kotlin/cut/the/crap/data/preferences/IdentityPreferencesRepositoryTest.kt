package cut.the.crap.data.preferences

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The "save your recovery phrase" flag, over a real file-backed DataStore.
 *
 * `CampaignScreensTest` drives the same flag through the UI but against an in-memory fake, because
 * a DataStore write lands on its own I/O thread and raced that test. The persistence half lives
 * here instead, where `runBlocking` waits for the write.
 */
class IdentityPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun repository() = IdentityPreferencesRepository(
        createPreferencesStore(
            name = IDENTITY_PREFERENCES_STORE,
            path = "${tempFolder.newFolder().path}/identity.preferences_pb".toPath(),
        ),
    )

    @Test
    fun `a fresh device has not settled the reminder`() = runBlocking {
        assertFalse(repository().recoveryReminderDone.first())
    }

    @Test
    fun `marking it done settles it`() = runBlocking {
        val repository = repository()

        repository.markRecoveryReminderDone()

        assertTrue(repository.recoveryReminderDone.first())
    }

    @Test
    fun `a reset asks again, because a new identity is a new secret to save`() = runBlocking {
        val repository = repository()
        repository.markRecoveryReminderDone()

        repository.resetRecoveryReminder()

        assertFalse(repository.recoveryReminderDone.first())
    }

    @Test
    fun `the flag outlives the store instance that wrote it`() = runBlocking {
        // The point of persisting it at all: the reminder must not come back on the next launch.
        val path = "${tempFolder.newFolder().path}/identity.preferences_pb".toPath()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        IdentityPreferencesRepository(
            createPreferencesStore(name = IDENTITY_PREFERENCES_STORE, path = path, scope = scope),
        ).markRecoveryReminderDone()
        // DataStore refuses two live stores over one file, so the writer must go first.
        scope.cancel()

        val reopened = IdentityPreferencesRepository(
            createPreferencesStore(name = IDENTITY_PREFERENCES_STORE, path = path),
        )

        assertTrue(reopened.recoveryReminderDone.first())
    }
}
