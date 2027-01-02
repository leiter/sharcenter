package cut.the.crap.share

import cut.the.crap.intent.TwitterIntent
import cut.the.crap.platform.UrlOpener

/**
 * Finishes a share: saves what the dialog collected, then hands the text to X if that is what the
 * user asked for.
 *
 * [SharedDraftSaver] deliberately stops at saving; this adds the hand-off. Android's share dialog,
 * the desktop link entry and the iOS inbox drain all finish through here, so the order of
 * operations exists once.
 *
 * No strings and no UI: the [SharedDraftOutcome] comes back for the caller to turn into whatever
 * its platform shows, exactly as [SharedDraftSaver] leaves it.
 */
class ShareCompleter(
    private val saver: SharedDraftSaver,
    private val urlOpener: UrlOpener,
) {
    /**
     * Saves [draft], then opens the X intent for [then] when there is a comment to post with.
     *
     * [resolution] and [onSaved] are passed straight to [SharedDraftSaver.save]: a platform that
     * resolved the link itself says so, and one that wants to report "saved" before the networked
     * enrichment runs hands in the report.
     *
     * Saving comes first on purpose: if no browser or X client can be found, the link and the
     * drafted text are already stored rather than lost.
     *
     * The hand-off uses the link as typed, not the resolved form the save may have stored. That
     * only matters for a URL whose id changes on resolution, and such a URL never reaches here:
     * the dialog offers the X actions only when the link already carries a tweet id.
     */
    suspend fun complete(
        draft: SharedDraftEntry,
        then: ShareFinish,
        resolution: LinkResolution = LinkResolution.Pending,
        onSaved: suspend (SharedDraftOutcome) -> Unit = {},
    ): SharedDraftOutcome {
        val outcome = saver.save(draft, resolution, onSaved)

        val comment = draft.comment?.trim()
        if (then != ShareFinish.SaveOnly && !comment.isNullOrEmpty()) {
            val link = draft.url.trim()
            val intent = when (then) {
                ShareFinish.CommentOnX -> TwitterIntent.commentOn(link, comment)
                ShareFinish.QuoteOnX -> TwitterIntent.quote(link, comment)
                ShareFinish.SaveOnly -> error("unreachable")
            }
            urlOpener.open(intent.url)
        }
        return outcome
    }
}
