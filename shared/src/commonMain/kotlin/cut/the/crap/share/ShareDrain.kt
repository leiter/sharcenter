package cut.the.crap.share

import kotlinx.serialization.json.Json

/**
 * One captured share awaiting processing: [id] is the inbox file name, [entry] what it holds —
 * null when the file could not be read, so the drain can drop it instead of retrying it forever.
 */
data class PendingShare(val id: String, val entry: SharedDraftEntry?)

/** One step of a drain: save [share], then do [then]. */
data class DrainStep(val share: PendingShare, val then: ShareFinish)

/**
 * Reads inbox entries. Lenient in both directions of a version mismatch: unknown fields are
 * ignored, and an unknown [ShareFinish] falls back to saving only rather than losing the share.
 */
val shareInboxJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/**
 * The order in which to process [pending] (oldest first), and which share goes on to X.
 *
 * X can show one composer, so only the newest share that asked for it is handed off. It comes
 * last, because opening X sends the app to the background, where iOS may suspend whatever is still
 * unsaved. An older reply or quote is only saved — with its text attached to the link even if that
 * was switched off, since the user expected to post it and would otherwise find it nowhere.
 */
fun drainPlan(pending: List<PendingShare>): List<DrainStep> {
    val handOff = pending.lastOrNull { it.entry?.wantsX() == true }
    val saves = pending.filter { it !== handOff }.map { share ->
        val entry = share.entry
        val kept = if (entry != null && entry.wantsX()) share.copy(entry = entry.copy(saveToLink = true)) else share
        DrainStep(kept, ShareFinish.SaveOnly)
    }
    val last = handOff?.entry?.let { DrainStep(handOff, it.finish) }
    return saves + listOfNotNull(last)
}

private fun SharedDraftEntry.wantsX(): Boolean =
    finish != ShareFinish.SaveOnly && !comment.isNullOrBlank()
