package cut.the.crap

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.SettingsRepository
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.platform.Log
import cut.the.crap.share.HandleResult
import cut.the.crap.share.LinkResolution
import cut.the.crap.share.ShareCompleter
import cut.the.crap.share.SharedDraftOutcome
import cut.the.crap.share.ResolveResult
import cut.the.crap.share.ShareFinish
import cut.the.crap.share.SharedDraftEntry
import cut.the.crap.share.SharedUrlProcessor
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_toast_received_image
import cut.the.crap.shared.resources.share_toast_unsupported_type
import cut.the.crap.shared.resources.share_toast_x_login_prompt
import cut.the.crap.shared.resources.share_toast_x_session_expired
import cut.the.crap.ui.XLoginActivity
import cut.the.crap.ui.content.settings.ThemePreference
import cut.the.crap.ui.content.share.ShareEditDialog
import cut.the.crap.ui.content.share.shareMessage
import cut.the.crap.ui.theme.MyAppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.koin.android.ext.android.inject

private const val TAG = "ShareReceiver"

class ShareReceiverActivity : ComponentActivity() {

    private val settingsRepository: SettingsRepository by inject()

    /**
     * The platform-agnostic share pipeline (resolve → save/enrich → handle pool). This activity is
     * now just the Android shell around it: intent parsing, the edit dialog, the X sign-in prompt,
     * and toast feedback. See [SharedUrlProcessor].
     */
    private val processor: SharedUrlProcessor by inject()

    /**
     * Saves the dialog's draft and hands the text to X. Shared with desktop, so the order of
     * operations exists once instead of once per platform.
     */
    private val completer: ShareCompleter by inject()

    // Backs the edit dialog's campaign-text picker.
    private val campaignRepository: CampaignRepository by inject()

    /** Ranks the picker's countries by use; the completer records each use. */
    private val countryHistoryRepository: CampaignCountryHistoryRepository by inject()

    // Store pending URL for retry after login
    private var pendingUrl: String? = null

    // Activity result launcher for X login
    private val xLoginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == XLoginActivity.RESULT_LOGIN_SUCCESS) {
            // Retry with the pending URL after successful login
            pendingUrl?.let { url ->
                Log.d(TAG, "Login successful, retrying URL resolution")
                processUrl(url, isRetry = true)
            } ?: finish()
        } else {
            // Login cancelled - save the unresolved URL anyway
            pendingUrl?.let { url ->
                Log.d(TAG, "Login cancelled, saving unresolved URL")
                lifecycleScope.launch {
                    saveUrlAndFinish(url, wasResolved = false)
                }
            } ?: finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingShare(intent)
    }

    private fun handleIncomingShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val extras = intent.extras
            if (extras != null) {
                for (key in extras.keySet()) {
                    Log.d(TAG, "$key : ${extras[key]}")
                }
            }
            when (intent.type) {
                "text/plain" -> {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    sharedText?.let { text ->
                        processUrl(text, isRetry = false)
                    } ?: finish()
                }
                "image/jpeg", "image/jpg" -> {
                    val imageUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    Log.d(TAG, "Received image: $intent  $imageUri")
                    // finish() moved inside: reading the catalogue suspends, and finishing
                    // first would cancel lifecycleScope before the Toast is ever shown.
                    lifecycleScope.launch {
                        imageUri?.let {
                            Toast.makeText(
                                this@ShareReceiverActivity,
                                getString(Res.string.share_toast_received_image, intent.dataString.toString()),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        finish()
                    }
                }
                else -> {
                    lifecycleScope.launch {
                        Toast.makeText(
                            this@ShareReceiverActivity,
                            getString(Res.string.share_toast_unsupported_type, intent.type.toString()),
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                }
            }
        } else {
            finish()
        }
    }

    private fun processUrl(url: String, isRetry: Boolean) {
        lifecycleScope.launch {
            when (val resolution = processor.resolve(url)) {
                is ResolveResult.Ready -> {
                    saveUrlAndFinish(resolution.url, wasResolved = resolution.wasResolved)
                }

                is ResolveResult.AuthRequired -> {
                    if (isRetry) {
                        // Already tried login, just save the unresolved URL
                        Log.w(TAG, "Auth still failing after login, saving unresolved")
                        saveUrlAndFinish(resolution.url, wasResolved = false)
                    } else {
                        // Prompt user to login, then retry via the activity result callback
                        pendingUrl = resolution.url
                        val reason = if (resolution.credentialsPresent) {
                            XLoginActivity.REASON_AUTH_EXPIRED
                        } else {
                            XLoginActivity.REASON_INITIAL_SETUP
                        }
                        promptForLogin(reason)
                    }
                }
            }
        }
    }

    private fun promptForLogin(reason: String) {
        lifecycleScope.launch {
            Toast.makeText(
                this@ShareReceiverActivity,
                if (reason == XLoginActivity.REASON_AUTH_EXPIRED)
                    getString(Res.string.share_toast_x_session_expired)
                else
                    getString(Res.string.share_toast_x_login_prompt),
                Toast.LENGTH_SHORT
            ).show()
        }

        val loginIntent = XLoginActivity.createIntent(this, reason)
        xLoginLauncher.launch(loginIntent)
    }

    private suspend fun saveUrlAndFinish(url: String, wasResolved: Boolean) {
        // Some shares save a handle to the keyword pool instead of storing the link — e.g. an
        // X/Twitter profile. The processor decides; when it returns a handle we skip the link insert.
        val handle = processor.handleToSaveInstead(url)
        if (handle != null) {
            saveHandleAndFinish(handle)
            return
        }
        val settings = settingsRepository.settingsFlow.first()
        if (settings.editSharedLinkBeforeSave) {
            // Let the user review/edit the link (and add keywords) before it's saved.
            showEditDialog(url, wasResolved, settings.themePreference)
        } else {
            // The dialog is off (the default), so there is nothing to collect: save the link bare.
            insertAndFinish(
                SharedDraftEntry(url = url),
                then = ShareFinish.SaveOnly,
                wasResolved = wasResolved,
            )
        }
    }

    /**
     * Renders an editable dialog over the transparent activity. On save the (possibly
     * edited) link and keywords are inserted; on cancel nothing is saved.
     */
    private fun showEditDialog(
        url: String,
        wasResolved: Boolean,
        themePreference: ThemePreference
    ) {
        setContent {
            MyAppTheme(themePreference = themePreference) {
                ShareEditDialog(
                    initialUrl = url,
                    campaignRepository = campaignRepository,
                    countryHistoryRepository = countryHistoryRepository,
                    onSave = { draft, then ->
                        lifecycleScope.launch { insertAndFinish(draft, then, wasResolved) }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }

    /**
     * Saves what the dialog collected, then optionally hands the text to X.
     *
     * The whole sequence — store, keep the comment as a Post, learn the country, enrich, open X —
     * lives in [ShareCompleter] now, shared with desktop and available to iOS. This method is only
     * the Android end of it: the link was already resolved up in [processUrl] (which is where the
     * interactive X sign-in can run), so that is declared rather than done twice, and the toast is
     * handed in so it appears as soon as the link is stored rather than after the networked
     * enrichment.
     *
     * `lifecycleScope` is cancelled by [finish], so the completer must return before it is called.
     */
    private suspend fun insertAndFinish(
        draft: SharedDraftEntry,
        then: ShareFinish,
        wasResolved: Boolean,
    ) {
        completer.complete(
            draft = draft,
            then = then,
            resolution = LinkResolution.Done(wasResolved),
            onSaved = { outcome ->
                Toast.makeText(
                    this@ShareReceiverActivity,
                    outcome.shareMessage(),
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
        finish()
    }

    /**
     * Saves [handle] to the `ACCOUNT` keyword pool (deduped case-insensitively by the processor)
     * and finishes, toasting whether it was newly added or already present.
     */
    private suspend fun saveHandleAndFinish(handle: String) {
        val result: HandleResult = processor.saveHandle(handle)
        // Worded by the shared mapping, so this says the same as the completer's own handle case.
        val message = SharedDraftOutcome.HandleSaved(result).shareMessage()
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShare(intent)
    }
}
