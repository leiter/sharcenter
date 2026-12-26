package cut.the.crap.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import okio.IOException

/** The store backing [CampaignCountryHistoryRepository]. */
const val CAMPAIGN_COUNTRY_HISTORY_STORE = "campaign_country_history"

/**
 * Which country the user last took campaign text for, per campaign.
 *
 * Usage state, not a setting: there is no screen to change it and nothing is lost if it is wiped.
 * Its only job is to spare the user re-finding the same country on every single share — in practice
 * one person answers posts for one country over and over, so the list they are searching already
 * has a near-certain answer in it.
 *
 * Keyed by campaign because membership is plural: the country someone acts for in one campaign says
 * nothing about another. An unknown campaign simply has no remembered country, which is the same
 * state as a first run.
 */
class CampaignCountryHistoryRepository(
    private val dataStore: DataStore<Preferences>
) {
    /** Campaign id → the country code last picked in it. Empty until something is picked. */
    val lastCountryByCampaign: Flow<Map<String, String>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs.decode() }

    suspend fun remember(campaignId: String, countryCode: String) {
        if (campaignId.isBlank() || countryCode.isBlank()) return
        dataStore.edit { prefs ->
            prefs[LAST_COUNTRY_JSON] = json.encodeToString(prefs.decode() + (campaignId to countryCode))
        }
    }

    private fun Preferences.decode(): Map<String, String> {
        val raw = this[LAST_COUNTRY_JSON] ?: return emptyMap()
        // A malformed blob is treated as "nothing remembered" rather than crashing the share
        // sheet: this is a convenience, and it must never be the reason a post cannot be answered.
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    companion object {
        private val LAST_COUNTRY_JSON = stringPreferencesKey("campaign_last_country_json")
        private val json = Json { ignoreUnknownKeys = true }
    }
}
