package cut.the.crap.reminder

import android.app.Activity
import android.os.Bundle
import cut.the.crap.platform.Clipboard
import cut.the.crap.platform.ExternalApp
import cut.the.crap.platform.Notifier
import cut.the.crap.platform.ReminderNotifier
import cut.the.crap.platform.UrlOpener
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_post_copied
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Target of a reminder notification's "Post on X" / "Post on Facebook" / "Copy text" buttons.
 * Draws nothing: copies the post when asked to, opens the prepared URL (in the native app when
 * installed), dismisses the notification, and finishes.
 *
 * Each step is independent of the others, so the plain "Copy text" button is just this intent
 * without a URL and without a reminder id — it copies and leaves the notification standing.
 *
 * An activity rather than a `PendingIntent` straight to the URL because a notification action does
 * not dismiss its notification — only this hop can. An activity rather than a receiver because
 * Android 12+ forbids notification trampolines: a receiver may not start the X or Facebook app.
 */
class ReminderActionActivity : Activity(), KoinComponent {

    private val clipboard: Clipboard by inject()
    private val urlOpener: UrlOpener by inject()
    private val reminderNotifier: ReminderNotifier by inject()
    private val notifier: Notifier by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        // Facebook's sharer does not reliably prefill the text — same workaround as the composer —
        // and the "Copy text" button asks for nothing else.
        intent.getStringExtra(EXTRA_COPY_TEXT)?.let { text ->
            clipboard.copy(text)
            // Only the bare copy needs saying out loud; alongside an app launch it would be noise.
            if (url == null) confirmCopy()
        }
        if (url != null) {
            val app = intent.getStringExtra(EXTRA_APP)?.let { name ->
                ExternalApp.entries.firstOrNull { it.name == name }
            }
            urlOpener.open(url, app)
        }
        intent.getIntExtra(EXTRA_REMINDER_ID, NO_REMINDER).takeIf { it != NO_REMINDER }
            ?.let(reminderNotifier::cancel)
        finish()
    }

    /**
     * The message is a Compose resource, so reading it suspends; the toast outlives this activity,
     * which finishes immediately, so it runs on an application-lifetime scope rather than one tied
     * to the (absent) composition.
     */
    private fun confirmCopy() {
        CoroutineScope(Dispatchers.Main).launch {
            notifier.show(getString(Res.string.campaign_post_copied))
        }
    }

    companion object {
        const val EXTRA_URL = "cut.the.crap.reminder.URL"
        const val EXTRA_APP = "cut.the.crap.reminder.APP"
        const val EXTRA_COPY_TEXT = "cut.the.crap.reminder.COPY_TEXT"
        const val EXTRA_REMINDER_ID = "cut.the.crap.reminder.REMINDER_ID"
        private const val NO_REMINDER = -1
    }
}
