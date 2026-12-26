package cut.the.crap

import org.jetbrains.compose.resources.getString

import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_empty
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_title
import cut.the.crap.shared.resources.share_edit_dialog_cancel
import cut.the.crap.shared.resources.share_edit_dialog_comment_label
import cut.the.crap.shared.resources.share_edit_dialog_keywords_label
import cut.the.crap.shared.resources.share_edit_dialog_link_label
import cut.the.crap.shared.resources.share_edit_dialog_pick_campaign_text
import cut.the.crap.shared.resources.share_edit_dialog_save
import cut.the.crap.shared.resources.share_edit_dialog_save_as_post
import cut.the.crap.shared.resources.share_edit_dialog_save_to_link
import cut.the.crap.shared.resources.share_edit_dialog_title
import cut.the.crap.shared.resources.share_toast_handle_exists
import cut.the.crap.shared.resources.share_toast_handle_saved
import cut.the.crap.shared.resources.share_toast_link_resolved_saved
import cut.the.crap.shared.resources.share_toast_link_saved
import cut.the.crap.shared.resources.share_toast_received_image
import cut.the.crap.shared.resources.share_toast_unsupported_type
import cut.the.crap.shared.resources.share_toast_x_login_prompt
import cut.the.crap.shared.resources.share_toast_x_session_expired

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.saveable.rememberSaveable
import cut.the.crap.intent.TwitterIntent
import cut.the.crap.intent.tweetIdOrNull
import cut.the.crap.platform.UrlOpener
import cut.the.crap.shared.resources.share_edit_dialog_comment_on_x
import cut.the.crap.shared.resources.share_edit_dialog_quote_on_x
import cut.the.crap.ui.content.campaign.CampaignPostPick
import cut.the.crap.ui.content.campaign.CampaignPostPickerBody
import cut.the.crap.ui.content.campaign.campaignsWithItems
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import cut.the.crap.platform.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import cut.the.crap.data.domain.ContentItem
import cut.the.crap.data.domain.ContentItemRepository
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.SettingsRepository
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.share.HandleResult
import cut.the.crap.share.ResolveResult
import cut.the.crap.share.SaveResult
import cut.the.crap.share.SharedUrlProcessor
import cut.the.crap.ui.XLoginActivity
import cut.the.crap.ui.content.settings.ThemePreference
import cut.the.crap.ui.theme.MyAppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

private const val TAG = "ShareReceiver"

/**
 * What to do once the shared link has been saved.
 *
 * The point of the two X options: the link being shared *is* the post being answered, so the
 * tweet id is already in hand here. Composing the reply in a later visit to the Links screen
 * meant leaving X, saving, coming back, finding the post again — the round trip this removes.
 */
private enum class ShareFinish { SaveOnly, CommentOnX, QuoteOnX }

/** The country a campaign's text was taken from, so the next share can offer it first. */
private data class CampaignCountryUse(val campaignId: String, val countryCode: String)

/**
 * Everything [ShareEditDialog] collected, in one value.
 *
 * Was six positional parameters on a lambda, four of them `String`/`Boolean` in a row — the kind
 * of signature where swapping two arguments compiles and silently saves the wrong thing.
 */
private data class ShareDraft(
    val url: String,
    val keywords: List<String>,
    val comment: String?,
    val saveAsPost: Boolean,
    val saveToLink: Boolean,
    /** Null when the comment was typed by hand rather than taken from a campaign. */
    val usedCountry: CampaignCountryUse?,
    val then: ShareFinish,
)

class ShareReceiverActivity : ComponentActivity() {

    private val settingsRepository: SettingsRepository by inject()

    /**
     * The platform-agnostic share pipeline (resolve → save/enrich → handle pool). This activity is
     * now just the Android shell around it: intent parsing, the edit dialog, the X sign-in prompt,
     * and toast feedback. See [SharedUrlProcessor].
     */
    private val processor: SharedUrlProcessor by inject()

    // Backs the edit dialog's optional comment/quote: "Save as Post" and the campaign-text picker.
    private val contentItemRepository: ContentItemRepository by inject()
    private val campaignRepository: CampaignRepository by inject()

    /** Hands the composed text back to X as a reply or a quote — see [ShareFinish]. */
    private val urlOpener: UrlOpener by inject()

    /** Remembers which country's text was used, to offer it first next time. */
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
                ShareDraft(
                    url = url,
                    keywords = emptyList(),
                    comment = null,
                    saveAsPost = false,
                    saveToLink = false,
                    usedCountry = null,
                    then = ShareFinish.SaveOnly,
                ),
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
                    onSave = { draft ->
                        lifecycleScope.launch { insertAndFinish(draft, wasResolved) }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }

    private suspend fun insertAndFinish(draft: ShareDraft, wasResolved: Boolean) {
        val (url, keywords, comment, saveAsPost, saveToLink, usedCountry, then) = draft

        // Insert first and toast immediately, then enrich — enrichment does network I/O, so the
        // user sees "saved" without waiting on it. lifecycleScope is cancelled on finish(), so
        // enrichSaved must complete before finish().
        val result: SaveResult = processor.insertLink(
            url, keywords, wasResolved,
            comment = comment.takeIf { saveToLink },
        )

        if (saveAsPost && !comment.isNullOrBlank()) {
            contentItemRepository.insert(ContentItem(text = comment, isActive = false))
        }

        // Remembered here rather than when the country was tapped: "last used" should mean last
        // actually used, and a write started in the picker's own scope would be cancelled when
        // that dialog leaves composition, which happens immediately on pick.
        usedCountry?.let { countryHistoryRepository.remember(it.campaignId, it.countryCode) }

        val message = if (result.wasResolved) {
            getString(Res.string.share_toast_link_resolved_saved)
        } else {
            getString(Res.string.share_toast_link_saved)
        }
        Toast.makeText(this@ShareReceiverActivity, message, Toast.LENGTH_SHORT).show()

        processor.enrichSaved(url, result.savedAt)

        // Saving always happens; handing off to X is the extra. Ordered this way so a failure to
        // find an app for the intent still leaves the link (and the drafted text) stored.
        if (then != ShareFinish.SaveOnly && !comment.isNullOrBlank()) {
            val intent = when (then) {
                ShareFinish.CommentOnX -> TwitterIntent.commentOn(url, comment)
                ShareFinish.QuoteOnX -> TwitterIntent.quote(url, comment)
                ShareFinish.SaveOnly -> error("unreachable")
            }
            urlOpener.open(intent.url)
        }
        finish()
    }

    /**
     * Saves [handle] to the `ACCOUNT` keyword pool (deduped case-insensitively by the processor)
     * and finishes, toasting whether it was newly added or already present.
     */
    private suspend fun saveHandleAndFinish(handle: String) {
        val result: HandleResult = processor.saveHandle(handle)
        val message = if (result.alreadyExisted) {
            getString(Res.string.share_toast_handle_exists, result.handle)
        } else {
            getString(Res.string.share_toast_handle_saved, result.handle)
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShare(intent)
    }
}

/**
 * Dialog shown before saving a shared link when the user has opted in. Lets them edit the link URL,
 * add comma-separated keywords, and write (or pick from a campaign) a comment/quote about the link
 * — saved by default both as a new Posts draft and attached to the link itself, each toggleable.
 * [onSave] receives the edited URL, the parsed keyword list, the trimmed comment (or null), and the
 * two save-destination flags; [onCancel] discards without saving anything.
 */
@Composable
private fun ShareEditDialog(
    initialUrl: String,
    campaignRepository: CampaignRepository,
    countryHistoryRepository: CampaignCountryHistoryRepository,
    onSave: (ShareDraft) -> Unit,
    onCancel: () -> Unit
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var keywordsText by rememberSaveable { mutableStateOf("") }
    var commentText by rememberSaveable { mutableStateOf("") }
    var saveAsPost by rememberSaveable { mutableStateOf(true) }
    var saveToLink by rememberSaveable { mutableStateOf(true) }
    var showCampaignPicker by rememberSaveable { mutableStateOf(false) }

    // Which country the text on screen came from, if it came from a campaign at all. Carried to
    // the save so the next share can offer that country first; cleared the moment the text is
    // edited by hand, because then it is no longer that country's post.
    var usedCampaignId by rememberSaveable { mutableStateOf<String?>(null) }
    var usedCountryCode by rememberSaveable { mutableStateOf<String?>(null) }

    // Enabled only once there is something to post. The X actions stay visible but disabled
    // rather than appearing on first keystroke: a button that materialises under the thumb is
    // worse than one that was always there.
    val canPost = commentText.isNotBlank()

    // Offered only for an actual post. TwitterIntent degrades a non-tweet to a plain tweet
    // carrying the link, which is the right fallback for the Links screen's generically-labelled
    // actions but would make a button that says "Reply on X" post no reply at all. A YouTube link
    // shared in here gets Save, as before.
    val sharedTweet = url.trim().tweetIdOrNull() != null

    // Every exit saves; they differ only in what happens next, so they share one call site.
    val save: (ShareFinish) -> Unit = { then ->
        onSave(
            ShareDraft(
                url = url.trim(),
                keywords = keywordsText.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                comment = commentText.trim().ifBlank { null },
                saveAsPost = saveAsPost,
                saveToLink = saveToLink,
                usedCountry = usedCampaignId?.let { campaignId ->
                    usedCountryCode?.let { CampaignCountryUse(campaignId, it) }
                },
                then = then,
            )
        )
    }

    if (showCampaignPicker) {
        CampaignPostPickerDialog(
            campaignRepository = campaignRepository,
            countryHistoryRepository = countryHistoryRepository,
            onPick = { pick ->
                commentText = pick.post.text
                usedCampaignId = pick.campaignId
                usedCountryCode = pick.country.countryCode
                showCampaignPicker = false
            },
            onDismiss = { showCampaignPicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.share_edit_dialog_title)) },
        text = {
            // Scrollable: three fields, two buttons and two checkboxes do not fit a dialog in
            // landscape, and AlertDialog's text slot clips rather than scrolls on its own.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(Res.string.share_edit_dialog_link_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text(stringResource(Res.string.share_edit_dialog_keywords_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = commentText,
                    onValueChange = {
                        commentText = it
                        // Edited by hand: it is no longer the campaign's post for that country,
                        // so it must not teach the picker a preference.
                        usedCampaignId = null
                        usedCountryCode = null
                    },
                    label = { Text(stringResource(Res.string.share_edit_dialog_comment_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { showCampaignPicker = true }) {
                    Text(stringResource(Res.string.share_edit_dialog_pick_campaign_text))
                }
                if (commentText.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = saveAsPost, onCheckedChange = { saveAsPost = it })
                        Text(stringResource(Res.string.share_edit_dialog_save_as_post))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = saveToLink, onCheckedChange = { saveToLink = it })
                        Text(stringResource(Res.string.share_edit_dialog_save_to_link))
                    }
                }

                // The two that finish the job: save, then hand the text to X against the very
                // post that was shared in. Given their own row inside the body rather than the
                // dialog's button slot, which holds three at most and would wrap them.
                if (sharedTweet) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { save(ShareFinish.CommentOnX) },
                            enabled = canPost,
                        ) {
                            Text(stringResource(Res.string.share_edit_dialog_comment_on_x))
                        }
                        OutlinedButton(
                            onClick = { save(ShareFinish.QuoteOnX) },
                            enabled = canPost,
                        ) {
                            Text(stringResource(Res.string.share_edit_dialog_quote_on_x))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { save(ShareFinish.SaveOnly) },
                enabled = url.isNotBlank()
            ) {
                Text(stringResource(Res.string.share_edit_dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(Res.string.share_edit_dialog_cancel))
            }
        }
    )
}

/**
 * Lets the user pick an existing campaign post's text to reuse as the comment/quote. Fetched lazily
 * — only when this dialog opens, not on every share — since [CampaignRepository] has no persistent
 * cache (it's a Koin `factory`, so this call gets a fresh instance either way).
 */
@Composable
private fun CampaignPostPickerDialog(
    campaignRepository: CampaignRepository,
    countryHistoryRepository: CampaignCountryHistoryRepository,
    onPick: (CampaignPostPick) -> Unit,
    onDismiss: () -> Unit
) {
    var campaigns by remember { mutableStateOf<List<Campaign>?>(null) }
    val lastCountryByCampaign by countryHistoryRepository.lastCountryByCampaign
        .collectAsState(initial = emptyMap())

    LaunchedEffect(Unit) {
        campaigns = campaignRepository.campaignsWithItems()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.share_edit_dialog_campaign_picker_title)) },
        // The list, the search and the two levels all live in commonMain, so an iOS share
        // extension can show the same picker — see CampaignPostPickerBody.
        text = {
            CampaignPostPickerBody(
                campaigns = campaigns,
                onPick = onPick,
                modifier = Modifier.fillMaxWidth(),
                lastCountryByCampaign = lastCountryByCampaign,
            )
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.share_edit_dialog_cancel))
            }
        }
    )
}
