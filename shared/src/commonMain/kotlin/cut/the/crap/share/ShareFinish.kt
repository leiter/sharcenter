package cut.the.crap.share

import kotlinx.serialization.Serializable

/**
 * What to do once the shared link has been saved.
 *
 * The point of the two X options: the link being shared *is* the post being answered, so the
 * tweet id is already in hand here. Composing the reply in a later visit to the Links screen
 * meant leaving X, saving, coming back, finding the post again — the round trip this removes.
 *
 * Kept beside [SharedDraftEntry] rather than in the UI package because both halves of the share
 * need it: the dialog produces it, and each platform's save path branches on it.
 *
 * Also the value of [SharedDraftEntry.finish]: the iOS Share Extension cannot open X itself, so it
 * records the choice and the app acts on it. The constant names are therefore part of that file
 * format (`InboxEntry.Finish` in `ShareModels.swift`) — renaming one breaks the extension.
 */
@Serializable
enum class ShareFinish {
    SaveOnly,
    CommentOnX,
    QuoteOnX,
}
