package cut.the.crap.share

import cut.the.crap.data.domain.ContentItem
import cut.the.crap.data.domain.ContentItemRepository
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import kotlinx.serialization.Serializable

/**
 * One share as the iOS Share Extension hands it over: the link plus whatever its edit form
 * collected, including what to do on X once it is saved ([finish]) — the extension may not open
 * another app, so the app does that part when it drains the inbox ([drainPlan]).
 *
 * This is a **file format shared with Swift**: the extension writes it as `<uuid>.json` into the
 * App Group inbox (`iosApp/ShareExtension/ShareModels.swift`, `InboxEntry`). Field names are the
 * contract; add fields only with defaults so an entry written by an older extension still decodes.
 */
@Serializable
data class SharedDraftEntry(
    val url: String,
    val keywords: List<String> = emptyList(),
    /** The comment / quote, or null when none was written. */
    val comment: String? = null,
    /** Also store [comment] as a Posts draft. */
    val saveAsPost: Boolean = false,
    /** Also attach [comment] to the saved link. */
    val saveToLink: Boolean = false,
    /** Set only when [comment] is a campaign post taken unchanged, so the picker learns from it. */
    val campaignId: String? = null,
    val countryCode: String? = null,
    /**
     * The X action chosen in the extension's form. Only the inbox drain reads it: a dialog running
     * inside the app passes its [ShareFinish] to [ShareCompleter] directly and leaves this alone.
     */
    val finish: ShareFinish = ShareFinish.SaveOnly,
)

/**
 * Whether the link in a [SharedDraftEntry] still has to be resolved.
 *
 * Resolving can need interactive sign-in, and nothing below the UI can run that, so a platform
 * with an X login flow does it before the dialog and says so here. Without this, Android would
 * resolve once for the login prompt and a second time on save — one needless network round trip
 * per share, and a second chance to come back [ResolveResult.AuthRequired].
 */
sealed interface LinkResolution {
    /** Not resolved yet: the saver does it, and saves unresolved if auth stands in the way. */
    data object Pending : LinkResolution

    /**
     * Already done by the caller. The entry's url is used exactly as it stands — which matters
     * because the user may have edited it in the dialog *after* it was resolved, and the edit is
     * what they meant to save.
     *
     * @property wasResolved only selects the feedback shown, as in [SharedUrlProcessor.insertLink].
     */
    data class Done(val wasResolved: Boolean) : LinkResolution
}

/** What saving a [SharedDraftEntry] ended up doing — the caller picks the feedback from it. */
sealed interface SharedDraftOutcome {
    data class LinkSaved(val result: SaveResult) : SharedDraftOutcome
    data class HandleSaved(val result: HandleResult) : SharedDraftOutcome
    /** Nothing to save: the link was blank. */
    data object Skipped : SharedDraftOutcome
}

/**
 * Saves a [SharedDraftEntry] the way Android's share dialog saves its draft: resolve, then either
 * the handle pool or a link (with keywords and, if asked, the comment), plus the optional Posts
 * draft and the campaign-country usage.
 *
 * Differs from Android in one place, deliberately: a link that turns out to be a profile is saved
 * as a handle *after* the form, because the extension cannot tell — so a comment typed for it is
 * still kept as a Posts draft when asked, rather than silently dropped.
 */
class SharedDraftSaver(
    private val processor: SharedUrlProcessor,
    private val contentItems: ContentItemRepository,
    private val countryHistory: CampaignCountryHistoryRepository,
) {
    /**
     * @param resolution whether the link still needs resolving — see [LinkResolution].
     * @param onSaved run once the link is stored and before the networked enrichment, so a caller
     *  can say "saved" immediately instead of after a round trip. Android's share sheet has always
     *  done this; it is a no-op by default.
     */
    suspend fun save(
        entry: SharedDraftEntry,
        resolution: LinkResolution = LinkResolution.Pending,
        onSaved: suspend (SharedDraftOutcome) -> Unit = {},
    ): SharedDraftOutcome {
        val rawUrl = entry.url.trim()
        if (rawUrl.isEmpty()) return SharedDraftOutcome.Skipped

        val (url, wasResolved) = when (resolution) {
            is LinkResolution.Done -> rawUrl to resolution.wasResolved
            // iOS has no interactive X sign-in, so an auth-gated URL is saved unresolved.
            LinkResolution.Pending -> when (val resolved = processor.resolve(rawUrl)) {
                is ResolveResult.Ready -> resolved.url to resolved.wasResolved
                is ResolveResult.AuthRequired -> resolved.url to false
            }
        }
        val comment = entry.comment?.trim()?.ifEmpty { null }

        val handle = processor.handleToSaveInstead(url)
        val outcome = if (handle != null) {
            SharedDraftOutcome.HandleSaved(processor.saveHandle(handle))
        } else {
            val result = processor.insertLink(
                url,
                keywords = entry.keywords.map { it.trim() }.filter { it.isNotEmpty() },
                wasResolved = wasResolved,
                comment = comment.takeIf { entry.saveToLink },
            )
            SharedDraftOutcome.LinkSaved(result)
        }

        if (entry.saveAsPost && comment != null) {
            contentItems.insert(ContentItem(text = comment, isActive = false))
        }
        val campaignId = entry.campaignId
        val countryCode = entry.countryCode
        if (comment != null && campaignId != null && countryCode != null) {
            countryHistory.remember(campaignId, countryCode)
        }

        onSaved(outcome)

        // Last, as on Android: enrichment is networked, and the link is already stored.
        if (outcome is SharedDraftOutcome.LinkSaved) {
            processor.enrichSaved(url, outcome.result.savedAt)
        }
        return outcome
    }
}
