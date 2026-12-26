package cut.the.crap.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import okio.IOException

const val IDENTITY_PREFERENCES_STORE = "identity_preferences"

/**
 * Device-local facts about the identity that are not key material.
 *
 * Only one so far: whether the "save your recovery phrase" reminder is settled — because the user
 * revealed the phrase, exported an identity file, or said "not now" once
 * (`doc/IDENTITY_IOS_PLAN.md` T4). Never the seed, never the phrase: those live in
 * `IdentityKeyStore` only (`IDENTITY_SPEC.md` D6).
 */
class IdentityPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val recoveryReminderDone: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs[RECOVERY_REMINDER_DONE] ?: false }

    suspend fun markRecoveryReminderDone() {
        dataStore.edit { it[RECOVERY_REMINDER_DONE] = true }
    }

    /** A new identity is a new secret to save: ask again after a reset, restore or import. */
    suspend fun resetRecoveryReminder() {
        dataStore.edit { it.remove(RECOVERY_REMINDER_DONE) }
    }

    private companion object {
        val RECOVERY_REMINDER_DONE = booleanPreferencesKey("recovery_reminder_done")
    }
}
