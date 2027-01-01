package cut.the.crap.share

/**
 * What to do once the shared link has been saved.
 *
 * The point of the two X options: the link being shared *is* the post being answered, so the
 * tweet id is already in hand here. Composing the reply in a later visit to the Links screen
 * meant leaving X, saving, coming back, finding the post again — the round trip this removes.
 *
 * Kept beside [SharedDraftEntry] rather than in the UI package because both halves of the share
 * need it: the dialog produces it, and each platform's save path branches on it. It is
 * deliberately *not* a field of [SharedDraftEntry] — that type is a file format shared with
 * Swift, and a share extension cannot open another app, so the hand-off has no meaning there.
 */
enum class ShareFinish {
    SaveOnly,
    CommentOnX,
    QuoteOnX,
}
