package cut.the.crap.ui.content.settings.identity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cut.the.crap.data.rest.AppError
import cut.the.crap.data.rest.Result
import cut.the.crap.data.rest.identity.DeviceKey
import cut.the.crap.data.rest.identity.IdentityRepository
import cut.the.crap.data.preferences.RecoveryReminderStore
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.identity.IDENTITY_FILE_EXTENSION
import cut.the.crap.identity.IdentityFiles
import cut.the.crap.identity.IdentityImportResult
import cut.the.crap.identity.IdentityManager
import cut.the.crap.platform.FileAccess
import cut.the.crap.platform.PlatformUri
import cut.the.crap.tools.currentTimeMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import cut.the.crap.identity.MnemonicResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * What the server currently says about this install's key.
 *
 * Modelled as states rather than a `registered: Boolean` because the interesting ones are not
 * opposites: [Unregistered] wants a "create" button, [Revoked] wants "this device was locked out,
 * restore a phrase or start over", and [Unreachable] must not be shown as either — a flaky
 * connection is not a lost identity.
 */
sealed interface ServerState {
    /** Not asked yet, or there is no local key to ask about. */
    data object Unknown : ServerState

    /** A key exists on this device, but the server has never seen it. */
    data object Unregistered : ServerState

    data class Registered(
        val userId: String,
        val displayName: String?,
        val devices: List<DeviceKey>,
    ) : ServerState {
        val activeDevices: List<DeviceKey> get() = devices.filter { it.isActive }
    }

    /** This device's key was revoked — by this user, from another device. */
    data object Revoked : ServerState

    data object Unreachable : ServerState
}

/**
 * One-shot outcomes the screen turns into text.
 *
 * The view model deliberately holds no strings: it runs in `commonMain` and must not reach for
 * Compose resources, and a test that asserts [LAST_KEY] keeps passing when the wording changes.
 */
enum class IdentityNotice {
    REGISTERED,
    RENAMED,
    DEVICE_LINKED,
    DEVICE_REVOKED,
    LAST_KEY,
    KEY_TAKEN,
    KEY_ALREADY_REVOKED,
    INVALID_PROOF,
    INVALID_CODE,
    PHRASE_RESTORED,
    PHRASE_WRONG_LENGTH,
    PHRASE_UNKNOWN_WORD,
    PHRASE_CHECKSUM,
    IDENTITY_RESET,
    NO_IDENTITY,
    NOT_AUTHENTICATED,
    NETWORK_ERROR,
    SERVER_ERROR,
    FILE_EXPORTED,
    FILE_EXPORT_FAILED,
    FILE_IMPORTED,
    FILE_UNREADABLE,
    FILE_WRONG_PASSWORD,
    FILE_NOT_IDENTITY,
    FILE_UNSUPPORTED_VERSION,
    FILE_CORRUPT,
    IDENTITY_DELETED,
    /** `409 featured_campaign`: this identity owns a curated campaign, so the server refuses. */
    OWNS_FEATURED_CAMPAIGN,
}

/**
 * What deleting this identity will take with it, shown in the confirmation before anything happens
 * (`doc/IDENTITY_IOS_PLAN.md` DEL3).
 *
 * @property ownedCampaigns How many campaigns this identity owns and will delete; null when the
 *   campaign list could not be loaded — the dialog then says "any campaigns you own" instead of a
 *   number that might be wrong.
 */
data class DeletionPreview(val ownedCampaigns: Int?)

data class IdentityUiState(
    val busy: Boolean = true,
    /** This install's public key, or null when it has no identity yet. */
    val keyId: String? = null,
    val server: ServerState = ServerState.Unknown,
    /** The 24 words, non-null only while the user has explicitly asked to see them. */
    val recoveryPhrase: List<String>? = null,
    /** `<pubkey>:<proof>` for this device to be pasted into an already-registered one. */
    val linkCode: String? = null,
    /** Non-null while the delete confirmation is open. */
    val deletion: DeletionPreview? = null,
    val notice: IdentityNotice? = null,
) {
    val hasIdentity: Boolean get() = keyId != null
}

/**
 * Backs the identity section of Settings (`doc/IDENTITY_SPEC.md` §5, §6).
 *
 * Every mutation goes through [IdentityManager] or [IdentityRepository]; nothing here touches key
 * material directly, and the seed never enters the UI state except as the recovery phrase the user
 * explicitly asked to see.
 */
class IdentityViewModel(
    private val identityManager: IdentityManager,
    private val repository: IdentityRepository,
    private val files: IdentityFiles,
    private val fileAccess: FileAccess,
    private val preferences: RecoveryReminderStore,
    private val campaigns: CampaignRepository,
    /** PBKDF2 at 600 000 iterations is about a second of CPU — never on the main thread. */
    private val cpu: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(IdentityUiState())
    val state: StateFlow<IdentityUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    private var resumedBefore = false

    /**
     * The screen came (back) into view: the app returned to the foreground, or its window regained
     * focus. Re-asks the server, because what it knows can change elsewhere — this identity deleted
     * or this device revoked on another device, a link completed there. Without this the screen
     * showed the old state until it was left and opened again. The first call is skipped: [init]
     * has just asked.
     */
    fun onScreenResumed() {
        if (resumedBefore) refresh() else resumedBefore = true
    }

    /** Re-reads the local key and asks the server what it knows about it. */
    fun refresh() = launch {
        val keyId = identityManager.current()?.keyId
        if (keyId == null) {
            _state.value = IdentityUiState(busy = false, keyId = null, server = ServerState.Unknown)
            return@launch
        }
        _state.value = _state.value.copy(keyId = keyId, server = serverState())
    }

    /** Creates the identity if needed and registers it (trust on first use). */
    fun createIdentity(displayName: String?, deviceLabel: String?) = launch {
        // Explicitly, rather than leaving it to the repository: registration is signed by the key
        // it registers, so the key has to exist first, and that ordering is this screen's
        // business — not a detail of whichever IdentityRepository happens to be bound.
        identityManager.getOrCreate()
        when (val result = repository.register(displayName?.trim(), deviceLabel?.trim())) {
            is Result.Success -> _state.value = _state.value.copy(
                keyId = identityManager.current()?.keyId,
                server = serverState(),
                notice = IdentityNotice.REGISTERED,
            )
            is Result.Error -> _state.value = _state.value.copy(
                keyId = identityManager.current()?.keyId,
                notice = result.notice(),
            )
        }
    }

    fun rename(displayName: String) = launch {
        when (val result = repository.setDisplayName(displayName.trim().ifEmpty { null })) {
            is Result.Success -> _state.value = _state.value.copy(
                server = result.data.toRegistered(),
                notice = IdentityNotice.RENAMED,
            )
            is Result.Error -> _state.value = _state.value.copy(notice = result.notice())
        }
    }

    /**
     * Produces the code this (new) device hands to an already-registered one.
     *
     * [userId] is read off the other device by the user. It is part of the signed challenge, so a
     * typo produces a code the server rejects rather than one that works against someone else.
     */
    fun createLinkCode(userId: String) = launch {
        val trimmed = userId.trim()
        // A device that has never registered still has no key; make one, then prove we hold it.
        identityManager.getOrCreate()
        val claim = identityManager.addKeyProof(trimmed)
        _state.value = _state.value.copy(
            keyId = identityManager.current()?.keyId,
            linkCode = claim?.let { "${it.pubkey}$LINK_CODE_SEPARATOR${it.proof}" },
            notice = if (claim == null) IdentityNotice.NO_IDENTITY else null,
        )
    }

    fun clearLinkCode() {
        _state.value = _state.value.copy(linkCode = null)
    }

    /** Accepts the code produced by [createLinkCode] on another device and binds its key here. */
    fun linkDevice(code: String, label: String?) = launch {
        val parts = code.trim().split(LINK_CODE_SEPARATOR)
        if (parts.size != 2 || parts.any { it.isEmpty() }) {
            _state.value = _state.value.copy(notice = IdentityNotice.INVALID_CODE)
            return@launch
        }
        when (val result = repository.addKey(parts[0], parts[1], label?.trim()?.ifEmpty { null })) {
            is Result.Success -> _state.value = _state.value.copy(
                server = serverState(),
                notice = IdentityNotice.DEVICE_LINKED,
            )
            is Result.Error -> _state.value = _state.value.copy(notice = result.notice())
        }
    }

    fun revokeDevice(pubkey: String) = launch {
        when (val result = repository.revokeKey(pubkey)) {
            is Result.Success -> _state.value = _state.value.copy(
                server = serverState(),
                notice = IdentityNotice.DEVICE_REVOKED,
            )
            is Result.Error -> _state.value = _state.value.copy(notice = result.notice())
        }
    }

    /** Reveals the 24 words. The caller is expected to have confirmed with the user first. */
    fun revealRecoveryPhrase() = launch {
        val phrase = identityManager.recoveryPhrase()
        // Seeing the phrase is the point of the campaign reminder (T4); it need not ask again.
        if (phrase != null) preferences.markRecoveryReminderDone()
        _state.value = _state.value.copy(
            recoveryPhrase = phrase,
            notice = if (phrase == null) IdentityNotice.NO_IDENTITY else null,
        )
    }

    fun hideRecoveryPhrase() {
        _state.value = _state.value.copy(recoveryPhrase = null)
    }

    /**
     * Replaces this install's identity with the one behind [phrase].
     *
     * Destructive: the caller must confirm first. A phrase that does not decode leaves the
     * existing identity untouched, which is why the failure notices are specific — "wrong length"
     * and "that is not a word" are things the user can act on.
     */
    fun restore(phrase: String) = launch {
        when (val result = identityManager.restore(phrase)) {
            is MnemonicResult.Valid -> {
                preferences.resetRecoveryReminder()
                _state.value = IdentityUiState(
                    busy = false,
                    keyId = identityManager.current()?.keyId,
                    server = serverState(),
                    notice = IdentityNotice.PHRASE_RESTORED,
                )
            }
            is MnemonicResult.WrongLength ->
                _state.value = _state.value.copy(notice = IdentityNotice.PHRASE_WRONG_LENGTH)
            is MnemonicResult.UnknownWord ->
                _state.value = _state.value.copy(notice = IdentityNotice.PHRASE_UNKNOWN_WORD)
            MnemonicResult.ChecksumMismatch ->
                _state.value = _state.value.copy(notice = IdentityNotice.PHRASE_CHECKSUM)
        }
    }

    /**
     * Erases this install's identity (§6.3). The server-side user survives and keeps its
     * campaigns — they simply become unmanageable, which the screen says before asking.
     */
    fun resetIdentity() = launch {
        identityManager.reset()
        preferences.resetRecoveryReminder()
        _state.value = IdentityUiState(busy = false, notice = IdentityNotice.IDENTITY_RESET)
    }

    // --- identity file (§6.4, plan E4) ---------------------------------------------------------

    /**
     * Encrypts this identity under [password] and saves it as `sharecenter-identity-<date>.ctcid`.
     * The screen has already shown the warning and checked the password twice.
     */
    fun exportFile(password: String) = launch {
        val registered = _state.value.server as? ServerState.Registered
        val nowMillis = currentTimeMillis()
        val text = withContext(cpu) {
            files.export(password, registered?.userId, registered?.displayName, nowMillis / 1000)
        }
        if (text == null) {
            _state.value = _state.value.copy(notice = IdentityNotice.NO_IDENTITY)
            return@launch
        }
        val saved = fileAccess.saveToDownloads(identityFileName(nowMillis), text)
        if (saved.isSuccess) preferences.markRecoveryReminderDone()
        _state.value = _state.value.copy(
            notice = if (saved.isSuccess) IdentityNotice.FILE_EXPORTED else IdentityNotice.FILE_EXPORT_FAILED,
        )
    }

    /**
     * Reads the picked file and, if [password] opens it, **replaces** this install's identity.
     * Destructive when an identity exists — the screen confirms that first.
     */
    fun importFile(uri: PlatformUri, password: String) = launch {
        val text = fileAccess.readText(uri)
        if (text == null) {
            _state.value = _state.value.copy(notice = IdentityNotice.FILE_UNREADABLE)
            return@launch
        }
        val notice = when (withContext(cpu) { files.import(text, password) }) {
            is IdentityImportResult.Imported -> {
                preferences.resetRecoveryReminder()
                _state.value = IdentityUiState(
                    busy = false,
                    keyId = identityManager.current()?.keyId,
                    // Asked, not taken from the file: the file's user id is only a label.
                    server = serverState(),
                )
                IdentityNotice.FILE_IMPORTED
            }
            IdentityImportResult.WrongPassword -> IdentityNotice.FILE_WRONG_PASSWORD
            IdentityImportResult.NotAnIdentityFile -> IdentityNotice.FILE_NOT_IDENTITY
            IdentityImportResult.UnsupportedVersion -> IdentityNotice.FILE_UNSUPPORTED_VERSION
            IdentityImportResult.Corrupt -> IdentityNotice.FILE_CORRUPT
        }
        _state.value = _state.value.copy(notice = notice)
    }

    // --- deletion (plan DEL2, DEL3) ------------------------------------------------------------

    /** Opens the confirmation with what will be lost. Nothing is deleted yet. */
    fun prepareDeletion() = launch {
        val owned = when (val result = campaigns.list()) {
            is Result.Success -> result.data.count { it.role == OWNER_ROLE }
            is Result.Error -> null
        }
        _state.value = _state.value.copy(deletion = DeletionPreview(owned))
    }

    fun cancelDeletion() {
        _state.value = _state.value.copy(deletion = null)
    }

    /**
     * Deletes the identity on the server, then forgets the key here — in that order. If the server
     * cannot be reached, nothing is deleted anywhere and the key stays.
     *
     * `401 unknown_key` counts as success: the server has no such identity (deleted from another
     * device, or never registered), so there is nothing left to delete but the local key.
     */
    fun deleteIdentity() = launch {
        val result = repository.deleteAccount()
        val gone = result is Result.Success || (result is Result.Error && result.error.isCode("unknown_key"))
        if (!gone) {
            _state.value = _state.value.copy(deletion = null, notice = (result as Result.Error).notice())
            return@launch
        }
        identityManager.reset()
        preferences.resetRecoveryReminder()
        _state.value = IdentityUiState(busy = false, notice = IdentityNotice.IDENTITY_DELETED)
    }

    fun consumeNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    // --- internals ----------------------------------------------------------

    private suspend fun serverState(): ServerState = when (val result = repository.me()) {
        is Result.Success -> result.data.toRegistered()
        is Result.Error -> when {
            result.error.isCode("unknown_key") -> ServerState.Unregistered
            result.error.isCode("key_revoked") -> ServerState.Revoked
            else -> ServerState.Unreachable
        }
    }

    private fun cut.the.crap.data.rest.identity.UserProfile.toRegistered() =
        ServerState.Registered(userId, displayName, keys)

    /**
     * Every entry point sets [IdentityUiState.busy] and clears it again, so a slow round trip
     * cannot be double-submitted from the UI.
     */
    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, notice = null)
            try {
                block()
            } finally {
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    private companion object {
        const val LINK_CODE_SEPARATOR = ":"
        const val OWNER_ROLE = "owner"
    }
}

/** The server's machine-readable `error` code, which the repository puts in [AppError.Client]. */
private fun AppError.isCode(code: String): Boolean =
    this is AppError.Client && description == code

/**
 * Status *and* code, not code alone: `key_revoked` means two different things depending on where
 * it comes from. As a 401 it means this device was locked out; as a 409 it means the key someone
 * is trying to link was revoked earlier and will not be revived.
 */
private fun Result.Error.notice(): IdentityNotice {
    val client = error as? AppError.Client ?: return when {
        error is AppError.SourceServer -> IdentityNotice.SERVER_ERROR
        retryable -> IdentityNotice.NETWORK_ERROR
        else -> IdentityNotice.SERVER_ERROR
    }
    return when {
        client.status == 409 && client.description == "last_key" -> IdentityNotice.LAST_KEY
        client.status == 409 && client.description == "key_taken" -> IdentityNotice.KEY_TAKEN
        client.status == 409 && client.description == "key_revoked" ->
            IdentityNotice.KEY_ALREADY_REVOKED
        client.status == 409 && client.description == "featured_campaign" ->
            IdentityNotice.OWNS_FEATURED_CAMPAIGN
        client.status == 400 && client.description == "invalid_proof" ->
            IdentityNotice.INVALID_PROOF
        client.status == 401 -> IdentityNotice.NOT_AUTHENTICATED
        else -> IdentityNotice.SERVER_ERROR
    }
}

/**
 * `sharecenter-identity-2026-12-26.ctcid`. Dated, so exports from different days sit side by side;
 * a second export on the same day replaces the first, which is the newer copy of the same identity.
 */
@OptIn(ExperimentalTime::class)
internal fun identityFileName(epochMillis: Long): String {
    val date = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault()).date
    return "sharecenter-identity-$date.$IDENTITY_FILE_EXTENSION"
}
