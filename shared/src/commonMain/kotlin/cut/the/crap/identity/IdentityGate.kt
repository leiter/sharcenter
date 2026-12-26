package cut.the.crap.identity

import cut.the.crap.data.rest.AppError
import cut.the.crap.data.rest.Result
import cut.the.crap.data.rest.identity.IdentityRepository

/**
 * What stands between "tap Create / Join" and a signed request the server will accept
 * (`doc/IDENTITY_IOS_PLAN.md` T2).
 *
 * Three states, and only the first needs the user:
 * - **no key** — the caller asks for consent first ([hasIdentity] is false), then calls
 *   [createAndRegister];
 * - **key the server has never seen** — e.g. created while offline, or registration failed after
 *   the key was made. [runSigned] notices the `401 unknown_key`, registers once and retries;
 * - **registered** — [runSigned] is a plain call.
 *
 * Registration state is deliberately not cached locally: `POST /api/users` is idempotent for a
 * known key (`IDENTITY_SPEC.md` §5.1), so asking the server is always correct, and a cached flag
 * could only ever be wrong (after a reset, a restore, an import, or a deletion elsewhere).
 *
 * Bound in `identityModule`, so it exists exactly where an identity can — callers resolve it
 * optionally and hide what needs it when it is absent.
 */
class IdentityGate(
    private val manager: IdentityManager,
    private val repository: IdentityRepository,
) {

    /** Whether this device holds a key. Says nothing about the server. */
    suspend fun hasIdentity(): Boolean = manager.current() != null

    /**
     * Creates the key if there is none and registers it. Only call after the user agreed.
     *
     * On failure the key stays: it is harmless unregistered, and [runSigned] registers it the next
     * time. Deleting it would make a flaky connection cost the user their consent step again.
     */
    suspend fun createAndRegister(displayName: String?): Result<Unit> {
        manager.getOrCreate()
        return when (val result = repository.register(displayName?.trim()?.ifEmpty { null }, null)) {
            is Result.Success -> Result.Success(Unit)
            is Result.Error -> result
        }
    }

    /**
     * Runs a signed [action]. If the server does not know this device's key yet, registers it and
     * runs [action] once more; any other outcome is returned as is.
     *
     * Retrying once is safe: the first attempt was rejected before the server did anything, which
     * is what `unknown_key` means.
     */
    suspend fun <T> runSigned(action: suspend () -> Result<T>): Result<T> {
        val first = action()
        if (first !is Result.Error || !first.error.isUnknownKey() || !hasIdentity()) return first
        return when (repository.register(null, null)) {
            is Result.Success -> action()
            is Result.Error -> first
        }
    }
}

private fun AppError.isUnknownKey(): Boolean =
    this is AppError.Client && status == 401 && description == "unknown_key"
