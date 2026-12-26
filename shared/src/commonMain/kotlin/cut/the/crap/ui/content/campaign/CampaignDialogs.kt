/*
 * Creating and joining a campaign, plus the shared empty/failed message.
 *
 * These used to sit under `CampaignListScreen`, the click-through list that the Campaigns bottom-nav
 * tab ([CampaignTabsScreen]) replaced; the dialogs and the message outlived the list that hosted
 * them and are driven from the tab's FAB and top bar instead.
 */

package cut.the.crap.ui.content.campaign

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cut.the.crap.identity.IdentityGate
import cut.the.crap.data.rest.AppConfig
import cut.the.crap.data.rest.Result
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.platform.FileAccess
import cut.the.crap.platform.rememberFilePicker
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_create_dialog_error
import cut.the.crap.shared.resources.campaign_create_dialog_invalid_json
import cut.the.crap.shared.resources.campaign_create_dialog_open_builder
import cut.the.crap.shared.resources.campaign_create_dialog_paste_label
import cut.the.crap.shared.resources.campaign_create_dialog_pick_file
import cut.the.crap.shared.resources.campaign_create_dialog_submit
import cut.the.crap.shared.resources.campaign_create_dialog_terms
import cut.the.crap.shared.resources.campaign_create_dialog_title
import cut.the.crap.shared.resources.campaign_join_dialog_code_label
import cut.the.crap.shared.resources.campaign_join_dialog_error
import cut.the.crap.shared.resources.campaign_join_dialog_submit
import cut.the.crap.shared.resources.campaign_join_dialog_title
import cut.the.crap.shared.resources.campaign_list_retry
import cut.the.crap.shared.resources.dialog_cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Exposed for [CampaignScreensTest] — the checkbox has no unique text of its own to find it by. */
const val CAMPAIGN_CREATE_TERMS_TAG = "campaign_create_terms_checkbox"

/**
 * A title, an optional sentence and an optional retry, centred in whatever space it is given.
 * Shared by the Campaigns tab's empty and failed states.
 */
@Composable
internal fun CampaignMessage(title: String, body: String?, onRetry: (() -> Unit)?) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            body?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            onRetry?.let {
                OutlinedButton(onClick = it) {
                    Text(stringResource(Res.string.campaign_list_retry))
                }
            }
        }
    }
}

/**
 * Pastes or picks the JSON built by `/campaign-builder` (or hand-written) and creates a campaign
 * from it, with the caller as owner. Sent to the server mostly as-is — see
 * [CampaignRepository.create] — except [confirmedTerms] is always patched into the outgoing body
 * from this dialog's own checkbox, so the app is the one source of truth for that confirmation
 * regardless of what the pasted text already contains.
 */
@Composable
internal fun CreateCampaignDialog(gate: IdentityGate, onDismiss: () -> Unit, onCreated: () -> Unit) {
    val repository: CampaignRepository = koinInject()
    val fileAccess: FileAccess = koinInject()
    val config: AppConfig = koinInject()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val invalidJsonMessage = stringResource(Res.string.campaign_create_dialog_invalid_json)

    var json by remember { mutableStateOf("") }
    var confirmedTerms by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<StringResource?>(null) }

    val filePicker = rememberFilePicker(mimeTypes = listOf("application/json", "text/plain")) { uris ->
        uris.firstOrNull()?.let { uri ->
            scope.launch { fileAccess.readText(uri)?.let { json = it } }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.campaign_create_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = json,
                    onValueChange = { json = it; error = null; failure = null },
                    label = { Text(stringResource(Res.string.campaign_create_dialog_paste_label)) },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { filePicker.launch() }) {
                    Text(stringResource(Res.string.campaign_create_dialog_pick_file))
                }
                TextButton(
                    onClick = {
                        uriHandler.openUri(config.campaignBaseUrl.trimEnd('/') + "/campaign-builder")
                    },
                ) {
                    Text(stringResource(Res.string.campaign_create_dialog_open_builder))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = confirmedTerms,
                        onCheckedChange = { confirmedTerms = it },
                        modifier = Modifier.testTag(CAMPAIGN_CREATE_TERMS_TAG),
                    )
                    Text(stringResource(Res.string.campaign_create_dialog_terms))
                }
                if (submitting) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                failure?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = json.isNotBlank() && confirmedTerms && !submitting,
                onClick = {
                    val patched = patchConfirmedTerms(json, confirmedTerms)
                    if (patched == null) {
                        error = invalidJsonMessage
                        return@TextButton
                    }
                    submitting = true
                    error = null
                    failure = null
                    scope.launch {
                        when (val result = gate.runSigned { repository.create(patched) }) {
                            is Result.Success -> onCreated()
                            is Result.Error -> {
                                submitting = false
                                failure = result.toCampaignActionFailure()
                                    .message(invalidInput = Res.string.campaign_create_dialog_error)
                            }
                        }
                    }
                },
            ) { Text(stringResource(Res.string.campaign_create_dialog_submit)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.dialog_cancel)) }
        },
    )
}

/** Parses [rawJson] as an object and overwrites/adds `confirmedTerms`; null if it isn't valid JSON. */
private fun patchConfirmedTerms(rawJson: String, confirmedTerms: Boolean): String? = try {
    val obj = Json.parseToJsonElement(rawJson).jsonObject
    val patched = JsonObject(obj + ("confirmedTerms" to JsonPrimitive(confirmedTerms)))
    Json.encodeToString(JsonObject.serializer(), patched)
} catch (e: Exception) {
    null
}

@Composable
internal fun JoinCampaignDialog(gate: IdentityGate, onDismiss: () -> Unit, onJoined: () -> Unit) {
    val repository: CampaignRepository = koinInject()
    val scope = rememberCoroutineScope()

    var code by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<StringResource?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.campaign_join_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; failure = null },
                    label = { Text(stringResource(Res.string.campaign_join_dialog_code_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (submitting) CircularProgressIndicator()
                failure?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = code.isNotBlank() && !submitting,
                onClick = {
                    submitting = true
                    failure = null
                    scope.launch {
                        when (val result = gate.runSigned { repository.join(code.trim()) }) {
                            is Result.Success -> onJoined()
                            is Result.Error -> {
                                submitting = false
                                failure = result.toCampaignActionFailure()
                                    .message(invalidInput = Res.string.campaign_join_dialog_error)
                            }
                        }
                    }
                },
            ) { Text(stringResource(Res.string.campaign_join_dialog_submit)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.dialog_cancel)) }
        },
    )
}
