package cut.the.crap.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import cut.the.crap.tools.currentTimeMillis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.IOException

/** The store backing [CampaignCountryHistoryRepository]. */
const val CAMPAIGN_COUNTRY_HISTORY_STORE = "campaign_country_history"

/**
 * How often, and how recently, campaign text was taken for one country.
 *
 * Both halves are stored rather than one pre-combined score, for two reasons: the row can then say
 * *why* it is near the top ("Used 12 times"), and the ranking rule can be changed later without a
 * migration, because nothing derived has been written down.
 */
@Serializable
data class CountryUse(
    /** How many times text was taken for this country in this campaign. Never zero. */
    val count: Int,
    /** When it last happened, epoch millis. */
    val lastUsedAtMillis: Long,
)

/**
 * Which countries the user takes campaign text for, per campaign — a count and a date each.
 *
 * Usage state, not a setting: there is no screen to change it and nothing is lost if it is wiped.
 * Its only job is to spare the user re-finding the same country on every single share — in practice
 * one person answers posts for one country over and over, so the list they are searching already
 * has a near-certain answer in it.
 *
 * Replaces a single remembered country per campaign. One entry could not survive a detour: using
 * Austria once erased the fact that Germany had been used forty times, and the list went back to
 * payload order for a country that was still the obvious answer. A count plus a date keeps both
 * facts, and lets the order recover by itself instead of needing anything to expire it.
 *
 * Keyed by campaign because membership is plural: the country someone acts for in one campaign says
 * nothing about another. An unknown campaign simply has no history, which is the same state as a
 * first run.
 */
class CampaignCountryHistoryRepository(
    private val dataStore: DataStore<Preferences>,
    private val clock: () -> Long = ::currentTimeMillis,
) {
    /**
     * Campaign id → country code → how it has been used. Empty until something is picked.
     *
     * A record left by the previous single-country format is read as "used once, just now": that
     * country genuinely *was* the last one used, so putting it on top is right, and the first real
     * pick replaces the guess with a fact.
     */
    val usageByCampaign: Flow<Map<String, Map<String, CountryUse>>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs.decode() }

    /** Records one use of [countryCode] in [campaignId]: count + 1, stamped now. */
    suspend fun remember(campaignId: String, countryCode: String) {
        if (campaignId.isBlank() || countryCode.isBlank()) return
        val now = clock()
        dataStore.edit { prefs ->
            val byCampaign = prefs.decode()
            val forCampaign = byCampaign[campaignId].orEmpty()
            val updated = forCampaign + (countryCode to CountryUse(
                count = (forCampaign[countryCode]?.count ?: 0) + 1,
                lastUsedAtMillis = now,
            ))
            prefs[USAGE_JSON] = json.encodeToString(byCampaign + (campaignId to updated))
            // The guess from the old format has served its purpose: whatever it said, the real
            // history now covers it, and leaving it behind would re-stamp it as "just now" on
            // every read for the rest of the install's life.
            prefs.remove(LEGACY_LAST_COUNTRY_JSON)
        }
    }

    private fun Preferences.decode(): Map<String, Map<String, CountryUse>> {
        // A malformed blob is treated as "nothing remembered" rather than crashing the share
        // sheet: this is a convenience, and it must never be the reason a post cannot be answered.
        val current = this[USAGE_JSON]?.let { raw ->
            runCatching { json.decodeFromString<Map<String, Map<String, CountryUse>>>(raw) }.getOrNull()
        }
        if (current != null) return current

        val legacy = this[LEGACY_LAST_COUNTRY_JSON] ?: return emptyMap()
        val now = clock()
        return runCatching { json.decodeFromString<Map<String, String>>(legacy) }
            .getOrDefault(emptyMap())
            .mapValues { (_, countryCode) -> mapOf(countryCode to CountryUse(1, now)) }
    }

    companion object {
        private val USAGE_JSON = stringPreferencesKey("campaign_country_usage_json")

        /** The single-country format this replaced; read once, then dropped. */
        private val LEGACY_LAST_COUNTRY_JSON = stringPreferencesKey("campaign_last_country_json")

        private val json = Json { ignoreUnknownKeys = true }
    }
}
