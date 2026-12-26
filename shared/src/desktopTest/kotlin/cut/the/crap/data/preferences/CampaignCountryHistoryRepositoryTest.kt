package cut.the.crap.data.preferences

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Which country the user last took campaign text for.
 *
 * The value of this is entirely in surviving the share sheet closing — the Activity is finished
 * seconds after every use — so the test that matters is the one that reads it back through a
 * second store over the same file.
 */
class CampaignCountryHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun path() = "${tempFolder.newFolder().path}/campaign_country_history.preferences_pb".toPath()

    @Test
    fun `nothing is remembered to begin with`() = runBlocking {
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))
        assertEquals(emptyMap<String, String>(), repository.lastCountryByCampaign.first())
    }

    @Test
    fun `a remembered country survives the share sheet closing`() = runBlocking {
        val file = path()

        val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        CampaignCountryHistoryRepository(createPreferencesStore("unused", file, scope = firstScope))
            .remember("abu-safiya", "de")
        firstScope.cancel()

        val reopened = CampaignCountryHistoryRepository(createPreferencesStore("unused", file))
        assertEquals(mapOf("abu-safiya" to "de"), reopened.lastCountryByCampaign.first())
    }

    @Test
    fun `each campaign remembers its own country`() = runBlocking {
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))

        repository.remember("abu-safiya", "de")
        repository.remember("gaza-politik", "it")

        assertEquals(
            mapOf("abu-safiya" to "de", "gaza-politik" to "it"),
            repository.lastCountryByCampaign.first(),
        )
    }

    @Test
    fun `picking again replaces that campaign's country and leaves the others`() = runBlocking {
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))

        repository.remember("abu-safiya", "de")
        repository.remember("gaza-politik", "it")
        repository.remember("abu-safiya", "at")

        assertEquals(
            mapOf("abu-safiya" to "at", "gaza-politik" to "it"),
            repository.lastCountryByCampaign.first(),
        )
    }

    @Test
    fun `a blank id or code is not recorded`() = runBlocking {
        // The legacy /api/abu-safiya alias predates campaign ids and yields an empty one; an
        // entry keyed on "" would be offered to every campaign that also lacks an id.
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))

        repository.remember("", "de")
        repository.remember("abu-safiya", "")

        assertEquals(emptyMap<String, String>(), repository.lastCountryByCampaign.first())
    }

    @Test
    fun `a corrupt blob reads as nothing remembered rather than throwing`() = runBlocking {
        // This is a convenience; it must never be the reason a post cannot be answered.
        val file = path()

        val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        createPreferencesStore("unused", file, scope = firstScope).edit {
            it[stringPreferencesKey("campaign_last_country_json")] = "{not json"
        }
        firstScope.cancel()

        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", file))
        assertEquals(emptyMap<String, String>(), repository.lastCountryByCampaign.first())
    }
}
