package cut.the.crap.ui.content.campaign

import cut.the.crap.data.rest.AppError
import cut.the.crap.data.rest.Result

/**
 * Why creating or joining a campaign failed, in the terms the user can act on.
 *
 * Both dialogs used to turn every error into their own "your input was wrong" sentence. That was
 * false for most failures: a device without an accepted identity got "Check the JSON", and a
 * dropped connection got "That code didn't work". The input is only to blame for [INVALID_INPUT].
 */
enum class CampaignActionFailure {
    /** The server refused this device's signature (`401`): no identity, or one it does not accept. */
    IDENTITY_REJECTED,

    /** The pasted JSON or the invite code was refused — the one case the user's input is at fault. */
    INVALID_INPUT,

    /** `429` — invite codes and campaign creation are rate limited per IP. */
    RATE_LIMITED,

    /** No answer: offline, timed out. Retrying may help. */
    NETWORK,

    /** The server answered, but with something the user cannot fix (5xx, unreadable body). */
    SERVER,
}

/**
 * Classifies a failed create/join.
 *
 * A `404` is invalid input, not a server fault: an invite code that does not exist and one that
 * expired look the same from here, and both are the user's to fix.
 */
fun Result.Error.toCampaignActionFailure(): CampaignActionFailure = when (val e = error) {
    is AppError.Client -> when (e.status) {
        401 -> CampaignActionFailure.IDENTITY_REJECTED
        429 -> CampaignActionFailure.RATE_LIMITED
        in 400..499 -> CampaignActionFailure.INVALID_INPUT
        else -> CampaignActionFailure.SERVER
    }
    is AppError.NotFound -> CampaignActionFailure.INVALID_INPUT
    is AppError.Network, AppError.Timeout, is AppError.SourceTimeout -> CampaignActionFailure.NETWORK
    else -> CampaignActionFailure.SERVER
}
