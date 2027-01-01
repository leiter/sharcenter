package cut.the.crap.ui.content.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.intent.tweetIdOrNull
import cut.the.crap.share.ShareFinish
import cut.the.crap.share.SharedDraftEntry
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_title
import cut.the.crap.shared.resources.share_edit_dialog_cancel
import cut.the.crap.shared.resources.share_edit_dialog_comment_label
import cut.the.crap.shared.resources.share_edit_dialog_comment_on_x
import cut.the.crap.shared.resources.share_edit_dialog_keywords_label
import cut.the.crap.shared.resources.share_edit_dialog_link_label
import cut.the.crap.shared.resources.share_edit_dialog_pick_campaign_text
import cut.the.crap.shared.resources.share_edit_dialog_quote_on_x
import cut.the.crap.shared.resources.share_edit_dialog_save
import cut.the.crap.shared.resources.share_edit_dialog_save_as_post
import cut.the.crap.shared.resources.share_edit_dialog_save_to_link
import cut.the.crap.shared.resources.share_edit_dialog_title
import cut.the.crap.ui.content.campaign.CampaignPostPick
import cut.the.crap.ui.content.campaign.CampaignPostPickerBody
import cut.the.crap.ui.content.campaign.campaignsWithItems
import org.jetbrains.compose.resources.stringResource

/** Test tags for the three fields, so a test names the field instead of its English label. */
const val SHARE_DIALOG_LINK_TAG: String = "share_dialog_link"
const val SHARE_DIALOG_KEYWORDS_TAG: String = "share_dialog_keywords"
const val SHARE_DIALOG_COMMENT_TAG: String = "share_dialog_comment"

/**
 * Dialog shown before saving a shared link when the user has opted in. Lets them edit the link URL,
 * add comma-separated keywords, and write (or pick from a campaign) a comment/quote about the link
 * — saved by default both as a new Posts draft and attached to the link itself, each toggleable.
 * [onSave] receives the collected draft and what to do next; [onCancel] discards without saving.
 *
 * In `commonMain` because every platform needs this same surface and only the way a link *arrives*
 * differs: Android receives a share intent, iOS drains its extension's inbox, desktop has no share
 * sheet at all and takes a pasted or dropped link. The dialog knows about none of that — it is
 * handed a link and hands back a draft.
 *
 * The repositories are parameters rather than `koinInject()` calls so the dialog can be driven
 * from a test (and from an iOS share extension) without a Koin graph standing behind it.
 */
@Composable
fun ShareEditDialog(
    initialUrl: String,
    campaignRepository: CampaignRepository,
    countryHistoryRepository: CampaignCountryHistoryRepository,
    onSave: (SharedDraftEntry, ShareFinish) -> Unit,
    onCancel: () -> Unit,
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var keywordsText by rememberSaveable { mutableStateOf("") }
    var commentText by rememberSaveable { mutableStateOf("") }
    var saveAsPost by rememberSaveable { mutableStateOf(true) }
    var saveToLink by rememberSaveable { mutableStateOf(true) }
    var showCampaignPicker by rememberSaveable { mutableStateOf(false) }

    // Which country the text on screen came from, if it came from a campaign at all. Carried to
    // the save so the next share can offer that country first; cleared the moment the text is
    // edited by hand, because then it is no longer that country's post. The two are always set
    // and cleared together — SharedDraftEntry stores them as separate nullable fields because it
    // is a wire format, and its saver only learns from the pair.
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
            SharedDraftEntry(
                url = url.trim(),
                keywords = keywordsText.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                comment = commentText.trim().ifBlank { null },
                saveAsPost = saveAsPost,
                saveToLink = saveToLink,
                campaignId = usedCampaignId,
                countryCode = usedCountryCode,
            ),
            then,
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
            onDismiss = { showCampaignPicker = false },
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
                    modifier = Modifier.fillMaxWidth().testTag(SHARE_DIALOG_LINK_TAG),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text(stringResource(Res.string.share_edit_dialog_keywords_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag(SHARE_DIALOG_KEYWORDS_TAG),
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
                    modifier = Modifier.fillMaxWidth().testTag(SHARE_DIALOG_COMMENT_TAG),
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
                enabled = url.isNotBlank(),
            ) {
                Text(stringResource(Res.string.share_edit_dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(Res.string.share_edit_dialog_cancel))
            }
        },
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
    onDismiss: () -> Unit,
) {
    var campaigns by remember { mutableStateOf<List<Campaign>?>(null) }
    val usageByCampaign by countryHistoryRepository.usageByCampaign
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
                usageByCampaign = usageByCampaign,
            )
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.share_edit_dialog_cancel))
            }
        },
    )
}
