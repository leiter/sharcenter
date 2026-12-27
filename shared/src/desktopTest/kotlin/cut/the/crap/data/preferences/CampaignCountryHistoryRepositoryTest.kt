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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * How often and how recently the user took campaign text for each country.
 *
 * The value of this is entirely in surviving the share sheet closing — the Activity is finished
 * seconds after every use — so the test that matters is the one that reads it back through a
 * second store over the same file.
 */
class CampaignCountryHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun path() = "${tempFolder.newFolder().path}/campaign_country_history.preferences_pb".toPath()

    /** A clock that stands still unless a test moves it, so counts and stamps are assertable. */
    private class FakeClock(var now: Long = 1_700_000_000_000L) : () -> Long {
        override fun invoke(): Long = now
        fun advanceDays(days: Int) { now += days * 86_400_000L }
    }

    @Test
    fun `nothing is remembered to begin with`() = runBlocking {
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))
        assertEquals(emptyMap<String, Map<String, CountryUse>>(), repository.usageByCampaign.first())
    }

    @Test
    fun `a remembered country survives the share sheet closing`() = runBlocking {
        val file = path()
        val clock = FakeClock()

        val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        CampaignCountryHistoryRepository(createPreferencesStore("unused", file, scope = firstScope), clock)
            .remember("abu-safiya", "de")
        firstScope.cancel()

        val reopened = CampaignCountryHistoryRepository(createPreferencesStore("unused", file), clock)
        assertEquals(
            mapOf("abu-safiya" to mapOf("de" to CountryUse(count = 1, lastUsedAtMillis = clock.now))),
            reopened.usageByCampaign.first(),
        )
    }

    @Test
    fun `picking the same country again counts up and re-stamps it`() = runBlocking {
        val clock = FakeClock()
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()), clock)

        repository.remember("abu-safiya", "de")
        val firstUse = clock.now
        clock.advanceDays(3)
        repository.remember("abu-safiya", "de")

        val use = repository.usageByCampaign.first().getValue("abu-safiya").getValue("de")
        assertEquals(2, use.count)
        assertEquals(clock.now, use.lastUsedAtMillis)
        assertTrue("the stamp must move with the latest use", use.lastUsedAtMillis > firstUse)
    }

    @Test
    fun `a detour keeps the history of the country used before it`() = runBlocking {
        // The whole reason for a counter: one share for Austria must not erase forty for Germany.
        val clock = FakeClock()
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()), clock)

        repeat(40) { repository.remember("abu-safiya", "de") }
        clock.advanceDays(1)
        repository.remember("abu-safiya", "at")

        val usage = repository.usageByCampaign.first().getValue("abu-safiya")
        assertEquals(40, usage.getValue("de").count)
        assertEquals(1, usage.getValue("at").count)
    }

    @Test
    fun `each campaign keeps its own history`() = runBlocking {
        val clock = FakeClock()
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()), clock)

        repository.remember("abu-safiya", "de")
        repository.remember("gaza-politik", "it")

        val usage = repository.usageByCampaign.first()
        assertEquals(setOf("de"), usage.getValue("abu-safiya").keys)
        assertEquals(setOf("it"), usage.getValue("gaza-politik").keys)
    }

    @Test
    fun `a blank id or code is not recorded`() = runBlocking {
        // The legacy /api/abu-safiya alias predates campaign ids and yields an empty one; an
        // entry keyed on "" would be offered to every campaign that also lacks an id.
        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", path()))

        repository.remember("", "de")
        repository.remember("abu-safiya", "")

        assertEquals(emptyMap<String, Map<String, CountryUse>>(), repository.usageByCampaign.first())
    }

    @Test
    fun `a corrupt blob reads as nothing remembered rather than throwing`() = runBlocking {
        // This is a convenience; it must never be the reason a post cannot be answered.
        val file = path()

        val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        createPreferencesStore("unused", file, scope = firstScope).edit {
            it[stringPreferencesKey("campaign_country_usage_json")] = "{not json"
        }
        firstScope.cancel()

        val repository = CampaignCountryHistoryRepository(createPreferencesStore("unused", file))
        assertEquals(emptyMap<String, Map<String, CountryUse>>(), repository.usageByCampaign.first())
    }

    @Test
    fun `a record from the single-country format is read as one recent use`() = runBlocking {
        // Nobody loses the country they had pinned when the app updates: it was genuinely the last
        // one used, so it stays on top until a real pick replaces the guess with a fact.
        val file = path()
        val clock = FakeClock()

        val firstScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        createPreferencesStore("unused", file, scope = firstScope).edit {
            it[stringPreferencesKey("campaign_last_country_json")] = """{"abu-safiya":"de"}"""
        }
        firstScope.cancel()

        // One store for the rest of the test: DataStore refuses two live handles on one file.
        val store = createPreferencesStore("unused", file)
        val repository = CampaignCountryHistoryRepository(store, clock)
        assertEquals(
            mapOf("abu-safiya" to mapOf("de" to CountryUse(count = 1, lastUsedAtMillis = clock.now))),
            repository.usageByCampaign.first(),
        )

        // And once a real pick lands, the legacy key is gone for good rather than being re-read
        // (and re-stamped as "just now") on every subsequent read.
        repository.remember("abu-safiya", "at")
        assertNull(store.data.first()[stringPreferencesKey("campaign_last_country_json")])
        assertEquals(setOf("de", "at"), repository.usageByCampaign.first().getValue("abu-safiya").keys)
    }
}
