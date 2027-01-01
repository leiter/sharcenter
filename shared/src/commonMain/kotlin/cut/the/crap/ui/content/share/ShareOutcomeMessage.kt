package cut.the.crap.ui.content.share

import cut.the.crap.share.SharedDraftOutcome
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_toast_handle_exists
import cut.the.crap.shared.resources.share_toast_handle_saved
import cut.the.crap.shared.resources.share_toast_link_resolved_saved
import cut.the.crap.shared.resources.share_toast_link_saved
import cut.the.crap.shared.resources.share_toast_nothing_to_save
import org.jetbrains.compose.resources.getString

/**
 * What a finished share says to the user.
 *
 * Shared so the wording cannot drift between the platforms: Android shows it as a toast, desktop
 * as a snackbar, and the sentence should not depend on which. How it is shown stays with the
 * platform — only the string is decided here.
 */
suspend fun SharedDraftOutcome.shareMessage(): String = when (this) {
    is SharedDraftOutcome.LinkSaved -> if (result.wasResolved) {
        getString(Res.string.share_toast_link_resolved_saved)
    } else {
        getString(Res.string.share_toast_link_saved)
    }

    is SharedDraftOutcome.HandleSaved -> if (result.alreadyExisted) {
        getString(Res.string.share_toast_handle_exists, result.handle)
    } else {
        getString(Res.string.share_toast_handle_saved, result.handle)
    }

    // Reachable only from a link that is blank once trimmed: the dialog's Save is disabled on one,
    // but a drop can deliver whitespace.
    SharedDraftOutcome.Skipped -> getString(Res.string.share_toast_nothing_to_save)
}
