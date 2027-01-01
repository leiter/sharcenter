package cut.the.crap.ui

import androidx.navigation.NavHostController
import cut.the.crap.data.backup.BackupManager
import cut.the.crap.intent.FacebookIntent
import cut.the.crap.intent.TwitterIntent
import cut.the.crap.platform.AppRestarter
import cut.the.crap.platform.Clipboard
import cut.the.crap.platform.NotificationDuration
import cut.the.crap.platform.Notifier
import cut.the.crap.platform.Sharer
import cut.the.crap.platform.UrlOpener
import cut.the.crap.platform.copyConfirmed
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_post_copied
import cut.the.crap.shared.resources.link_copied
import cut.the.crap.shared.resources.backup_toast_failed
import cut.the.crap.shared.resources.backup_toast_success
import cut.the.crap.shared.resources.restore_toast_failed
import cut.the.crap.shared.resources.restore_toast_success
import cut.the.crap.shared.resources.share_chooser_title
import cut.the.crap.tools.insertText
import cut.the.crap.ui.components.api.Action
import cut.the.crap.ui.components.api.ContentItemAction
import cut.the.crap.ui.components.api.ContentLinkAction
import cut.the.crap.ui.components.api.FileAction
import cut.the.crap.ui.components.api.TextAction
import cut.the.crap.ui.content.Screen
import cut.the.crap.ui.content.links.LinksViewModel
import cut.the.crap.ui.content.posts.PostsViewModel
import cut.the.crap.ui.content.posts.composePostFromLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/**
 * The app-root action router: platform-agnostic handling for the [Action]s that a single ViewModel
 * cannot serve on its own — cross-screen navigation, opening/sharing URLs, clipboard, and the
 * backup/restore flow. Everything it touches is a `commonMain` seam ([Clipboard], [UrlOpener],
 * [Sharer], [Notifier], [BackupManager], [AppRestarter]) so this compiles on every target; each
 * platform launcher (Android's `MainActivity`, later desktop/iOS) just supplies the bindings.
 *
 * @param scope a UI-scoped [CoroutineScope] for the suspending backup/restore/share work. Callers
 *   pass a `rememberCoroutineScope()` from composition.
 */
fun handleAction(
    action: Action,
    linksViewModel: LinksViewModel,
    postsViewModel: PostsViewModel,
    navController: NavHostController,
    scope: CoroutineScope,
    clipboard: Clipboard,
    urlOpener: UrlOpener,
    sharer: Sharer,
    notifier: Notifier,
    backupManager: BackupManager,
    appRestarter: AppRestarter,
) {
    when (action) {
        is ContentLinkAction.Open -> urlOpener.open(action.item.link)
        is ContentLinkAction.OpenProfile -> urlOpener.open(action.url)
        // Confirmed in-app on every platform, like the campaign screens do. Android 13+ also shows
        // its own clipboard preview, which is why the missing message went unnoticed there; iOS
        // and desktop showed nothing at all.
        is ContentLinkAction.CopyToClipboard -> {
            clipboard.copyConfirmed(action.item.link) {
                scope.launch { notifier.show(getString(Res.string.link_copied)) }
            }
        }

        is ContentLinkAction.ComposePost -> {
            // Bridge Links → Posts: seed the editor with this link's URL + saved markers,
            // then switch to the Posts tab so the draft is ready to edit and send.
            postsViewModel.composePostFromLink(action.item)
            navController.navigate(Screen.Home.route) {
                popUpTo(navController.graph.startDestinationId)
                launchSingleTop = true
            }
        }

        is ContentItemAction.CopyToClipboard -> {
            clipboard.copyConfirmed(action.contentItem.text) {
                scope.launch { notifier.show(getString(Res.string.campaign_post_copied)) }
            }
        }

        is FileAction.BackupDatabase -> {
            scope.launch {
                val result = backupManager.performManualBackup()
                result.onSuccess { fileName ->
                    notifier.show(getString(Res.string.backup_toast_success, fileName), NotificationDuration.Long)
                }
                result.onFailure { error ->
                    notifier.show(getString(Res.string.backup_toast_failed, error.message ?: ""), NotificationDuration.Long)
                }
            }
        }

        is FileAction.RestoreDatabase -> {
            scope.launch {
                val result = backupManager.restoreFromBackup(action.uri)
                result.onSuccess { name ->
                    notifier.show(getString(Res.string.restore_toast_success, name), NotificationDuration.Long)
                    // The restore replaced the database file under the open driver, so relaunch
                    // to reopen it. Platforms that cannot restart (desktop/iOS) skip this.
                    if (appRestarter.isSupported) appRestarter.restart()
                }
                result.onFailure { error ->
                    notifier.show(getString(Res.string.restore_toast_failed, error.message ?: ""), NotificationDuration.Long)
                }
            }
        }

        is TextAction.PasteFromClipboard -> {
            val pastedText = clipboard.paste()
            if (!pastedText.isNullOrEmpty()) {
                val currentText = postsViewModel.screenState.value.focusedContentText
                val updatedText = currentText.insertText(pastedText)
                postsViewModel.consumeAction(TextAction.EditContentText(updatedText))
            }
        }

        is TextAction.CopyContentText -> {
            val currentText = postsViewModel.screenState.value.focusedContentText.newText
            if (currentText.isNotEmpty()) {
                clipboard.copyConfirmed(currentText) {
                    scope.launch { notifier.show(getString(Res.string.campaign_post_copied)) }
                }
            }
        }

        is TextAction.PostContentOnTwitter -> {
            val currentText = postsViewModel.screenState.value.focusedContentText.newText
            if (currentText.isNotEmpty()) {
                urlOpener.open(TwitterIntent.PostTweet(text = currentText).url)
            }
        }

        is TextAction.PostContentOnFacebook -> {
            val currentText = postsViewModel.screenState.value.focusedContentText.newText
            if (currentText.isNotEmpty()) {
                // Facebook's web sharer does not reliably prefill the post text, so copy it to the
                // clipboard first so the user can paste it into the composer.
                clipboard.copy(currentText)
                urlOpener.open(FacebookIntent.SharePost(text = currentText).url)
            }
        }

        is TextAction.ShareContentViaSheet -> {
            val currentText = postsViewModel.screenState.value.focusedContentText.newText
            if (currentText.isNotEmpty()) {
                // The chooser title is a resource, and reading the catalogue suspends.
                scope.launch {
                    sharer.shareText(currentText, getString(Res.string.share_chooser_title))
                }
            }
        }

        is ContentItemAction.PostOnTwitter -> {
            // TwitterIntent.PostTweet automatically extracts any URLs from the content to use as link preview
            urlOpener.open(TwitterIntent.PostTweet(text = action.contentItem.text).url)
        }

        is ContentItemAction.PostOnFacebook -> {
            // Facebook's web sharer does not reliably prefill the post text, so copy it first.
            clipboard.copy(action.contentItem.text)
            urlOpener.open(FacebookIntent.SharePost(text = action.contentItem.text).url)
        }

        is ContentItemAction.ShareViaSheet -> {
            // Hand the post text to the platform share sheet. This exposes every installed app
            // that accepts plain text — WhatsApp, LinkedIn, Bluesky, Mastodon, Telegram, etc.
            scope.launch {
                sharer.shareText(
                    action.contentItem.text,
                    getString(Res.string.share_chooser_title),
                )
            }
        }

        is ContentLinkAction.CreateComment -> {
            // Close the dialog first (better UX - dialog closes before leaving screen)
            linksViewModel.consumeAction(action)

            // A native reply under the tweet when the link is one, a tweet carrying the link
            // otherwise — TwitterIntent.commentOn decides, so the share flow and this one agree.
            urlOpener.open(TwitterIntent.commentOn(action.item.link, action.comment).url)
        }

        is ContentLinkAction.CreateQuote -> {
            // Close the dialog first (better UX - dialog closes before leaving screen)
            linksViewModel.consumeAction(action)

            urlOpener.open(TwitterIntent.quote(action.item.link, action.quote).url)
        }

        // Route to appropriate ViewModel
        else -> {
            linksViewModel.consumeAction(action)
            postsViewModel.consumeAction(action)
        }
    }
}
