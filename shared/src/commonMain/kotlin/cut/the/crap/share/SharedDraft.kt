package cut.the.crap.share

import cut.the.crap.data.domain.ContentItem
import cut.the.crap.data.domain.ContentItemRepository
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import kotlinx.serialization.Serializable

/**
 * One share as the iOS Share Extension hands it over: the link plus whatever its edit form
 * collected. The same fields Android's `ShareDraft` carries, minus the X hand-off, which a share
 * extension cannot do (it may not open another app).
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
)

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
    suspend fun save(entry: SharedDraftEntry): SharedDraftOutcome {
        val rawUrl = entry.url.trim()
        if (rawUrl.isEmpty()) return SharedDraftOutcome.Skipped

        // iOS has no interactive X sign-in, so an auth-gated URL is saved unresolved.
        val (url, wasResolved) = when (val resolution = processor.resolve(rawUrl)) {
            is ResolveResult.Ready -> resolution.url to resolution.wasResolved
            is ResolveResult.AuthRequired -> resolution.url to false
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

        // Last, as on Android: enrichment is networked, and the link is already stored.
        if (outcome is SharedDraftOutcome.LinkSaved) {
            processor.enrichSaved(url, outcome.result.savedAt)
        }
        return outcome
    }
}
