package cut.the.crap.desktop

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.unit.dp
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.intent.extractUrls
import cut.the.crap.platform.Clipboard
import cut.the.crap.platform.Log
import cut.the.crap.platform.Notifier
import cut.the.crap.share.ShareCompleter
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_desktop_drop_hint
import cut.the.crap.shared.resources.share_desktop_paste_action
import cut.the.crap.shared.resources.share_desktop_paste_link
import cut.the.crap.ui.content.share.ShareEditDialog
import cut.the.crap.ui.content.share.shareMessage
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import java.awt.datatransfer.DataFlavor

private const val TAG = "ShareLinkEntry"

/**
 * The desktop stand-in for Android's share sheet.
 *
 * A desktop has no share sheet and no `ACTION_SEND`, so a link cannot arrive from outside the way
 * it does on a phone — it has to be brought in. Four ways in, all ending at the same shared
 * [ShareEditDialog], which is where the managing happens: drop a link anywhere on the window; use
 * Share → "Share a link…" (Ctrl+L), which pre-fills whatever URL the clipboard is holding, so the
 * usual path is copy the post's link in the browser and press one shortcut; press the same action's
 * button in this window's own toolbar, for anyone who does not read menus; or, failing all three,
 * paste into the dialog's own Link field, which is an ordinary editable field.
 *
 * Note what is *not* here: `Sharer` stays unsupported on desktop. This is the inbound half, and
 * the outbound half — replying or quoting — is a plain web URL opened in the browser, where the
 * user's x.com session already is. Neither needs a share sheet.
 */
@Composable
fun ShareLinkEntry(
    state: ShareLinkState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val clipboard = koinInject<Clipboard>()
    val notifier = koinInject<Notifier>()
    val completer = koinInject<ShareCompleter>()
    val campaignRepository = koinInject<CampaignRepository>()
    val countryHistoryRepository = koinInject<CampaignCountryHistoryRepository>()
    val scope = rememberCoroutineScope()

    // Highlights the window while something is being dragged over it, so a drop does not feel
    // like a guess.
    var dragOver by remember { mutableStateOf(false) }

    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dragOver = true }
            override fun onExited(event: DragAndDropEvent) { dragOver = false }
            override fun onEnded(event: DragAndDropEvent) { dragOver = false }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                dragOver = false
                val dropped = event.droppedText()
                if (dropped.isNullOrBlank()) {
                    Log.d(TAG, "Dropped item carried no text.")
                    return false
                }
                // A browser hands over the URL plus, sometimes, the page title; the link is the
                // part that matters and extractUrls already knows how to find it.
                state.open(dropped.firstUrlOrWhole())
                return true
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)
    ) {
        // A row of its own above the graph, not a button floating on top of it. Two earlier
        // attempts overlaid the window — bottom-right covered the Profile tab, top-left covered
        // the back arrow that twelve screens put there — because an overlay spanning the whole
        // window cannot ask the screen underneath what it has already placed where. A toolbar
        // occupies real layout space instead, so it cannot collide with anything by construction,
        // and a toolbar is what a desktop window is expected to have anyway.
        Column(Modifier.fillMaxSize()) {
            ShareToolbar(onPasteLink = { state.openFromClipboard(clipboard) })
            Box(Modifier.fillMaxWidth().weight(1f)) {
                content()
            }
        }

        if (dragOver) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            ) {
                Column(
                    Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.AddLink, contentDescription = null)
                    Text(
                        stringResource(Res.string.share_desktop_drop_hint),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    state.pendingLink?.let { link ->
        // Keyed on the link so a second share starts from that link rather than from whatever the
        // last one left in the field: the dialog holds its own rememberSaveable state.
        key(link) {
            ShareEditDialog(
                initialUrl = link,
                campaignRepository = campaignRepository,
                countryHistoryRepository = countryHistoryRepository,
                onSave = { draft, then ->
                    state.close()
                    scope.launch {
                        val outcome = completer.complete(draft, then)
                        notifier.show(outcome.shareMessage())
                    }
                },
                onCancel = { state.close() },
            )
        }
    }
}

/**
 * The window's own toolbar: one visible way in for a link.
 *
 * Duplicates Share → "Share a link…" (Ctrl+L) on purpose. The menu item is the idiomatic desktop
 * home for the action, but a feature reachable only from a menu is one most people never find.
 */
@Composable
private fun ShareToolbar(onPasteLink: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onPasteLink) {
                Icon(
                    Icons.Default.ContentPaste,
                    // The long form is the accessible description; the label beside it is short
                    // enough to read as a button.
                    contentDescription = stringResource(Res.string.share_desktop_paste_link),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.share_desktop_paste_action))
            }
        }
    }
}

/** The text of a drop, whatever flavour the source offered it in. */
@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.droppedText(): String? = runCatching {
    val transferable = awtTransferable
    when {
        transferable.isDataFlavorSupported(DataFlavor.stringFlavor) ->
            transferable.getTransferData(DataFlavor.stringFlavor) as? String

        else -> null
    }
}.onFailure { Log.d(TAG, "Could not read the drop: ${it.message}") }.getOrNull()

/** The first URL in this text, or null when it holds none. */
private fun String.firstUrlOrNull(): String? = extractUrls().firstOrNull()

/**
 * The first URL in this text, or the whole of it when it holds none — a drop the user meant as a
 * link is better shown in the dialog's editable Link field than silently discarded.
 */
private fun String.firstUrlOrWhole(): String = firstUrlOrNull() ?: trim()

/**
 * Whether the share dialog is open, and for which link.
 *
 * Hoisted out of [ShareLinkEntry] because the menu bar that opens it is a `FrameWindowScope`
 * thing, declared beside the window rather than inside the app's content — so the trigger and the
 * dialog live in different composables and need something to share.
 */
@Stable
class ShareLinkState {
    /** The link the dialog is open for; null when it is closed. */
    internal var pendingLink: String? by mutableStateOf(null)
        private set

    /**
     * Opens the dialog on [link]. An empty string is a real argument — "open with nothing, I will
     * paste it into the Link field myself".
     */
    fun open(link: String = "") {
        pendingLink = link
    }

    /**
     * Opens the dialog on whatever URL [clipboard] is holding, or empty when it holds none. The
     * overwhelmingly common case is having just copied the post's link in the browser.
     */
    fun openFromClipboard(clipboard: Clipboard) {
        open(clipboard.paste()?.firstUrlOrNull().orEmpty())
    }

    fun close() {
        pendingLink = null
    }
}

@Composable
fun rememberShareLinkState(): ShareLinkState = remember { ShareLinkState() }
