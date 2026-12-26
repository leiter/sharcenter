package cut.the.crap.ui.content.campaign

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import cut.the.crap.data.rest.Result
import cut.the.crap.identity.IdentityGate
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_action_error_identity
import cut.the.crap.shared.resources.campaign_action_error_network
import cut.the.crap.shared.resources.campaign_action_error_rate_limited
import cut.the.crap.shared.resources.campaign_action_error_server
import cut.the.crap.shared.resources.dialog_cancel
import cut.the.crap.shared.resources.identity_consent_body
import cut.the.crap.shared.resources.identity_consent_create
import cut.the.crap.shared.resources.identity_consent_existing
import cut.the.crap.shared.resources.identity_consent_privacy
import cut.the.crap.shared.resources.identity_consent_title
import cut.the.crap.shared.resources.identity_display_name
import cut.the.crap.shared.resources.identity_nudge_body
import cut.the.crap.shared.resources.identity_nudge_later
import cut.the.crap.shared.resources.identity_nudge_open
import cut.the.crap.shared.resources.identity_nudge_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/** The published privacy policy — the consent dialog links to it before anything is registered. */
const val PRIVACY_POLICY_URL = "https://leiter.github.io/sharcenter/privacy-policy.html"

/**
 * The [IdentityGate], or null where this platform cannot hold an identity (`identityModule` not
 * loaded). Callers hide whatever needs a signed request when it is null — same rule as
 * `rememberIdentitySupported()` for the Settings entry.
 */
@Composable
fun rememberIdentityGate(): IdentityGate? {
    val koin = getKoin()
    return remember(koin) { koin.getOrNull<IdentityGate>() }
}

/** The text for a failed create/join, or for a failed registration in the consent dialog. */
internal fun CampaignActionFailure.message(invalidInput: StringResource): StringResource = when (this) {
    CampaignActionFailure.IDENTITY_REJECTED -> Res.string.campaign_action_error_identity
    CampaignActionFailure.INVALID_INPUT -> invalidInput
    CampaignActionFailure.RATE_LIMITED -> Res.string.campaign_action_error_rate_limited
    CampaignActionFailure.NETWORK -> Res.string.campaign_action_error_network
    CampaignActionFailure.SERVER -> Res.string.campaign_action_error_server
}

/**
 * Asked once, before the first create or join on a device without an identity
 * (`doc/IDENTITY_IOS_PLAN.md` T3). Says what gets registered *before* it is, and offers the other
 * way in — an identity the user already has elsewhere.
 *
 * Cancelling creates nothing: the key is only made by [IdentityGate.createAndRegister].
 */
@Composable
internal fun IdentityConsentDialog(
    gate: IdentityGate,
    onDismiss: () -> Unit,
    onReady: () -> Unit,
    onUseExisting: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var displayName by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text(stringResource(Res.string.identity_consent_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.identity_consent_body))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(stringResource(Res.string.identity_display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }) {
                    Text(stringResource(Res.string.identity_consent_privacy))
                }
                TextButton(onClick = onUseExisting, enabled = !submitting) {
                    Text(stringResource(Res.string.identity_consent_existing))
                }
                if (submitting) CircularProgressIndicator()
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitting,
                onClick = {
                    submitting = true
                    error = null
                    scope.launch {
                        when (val result = gate.createAndRegister(displayName)) {
                            is Result.Success -> onReady()
                            is Result.Error -> {
                                submitting = false
                                error = result.toCampaignActionFailure()
                                    .message(invalidInput = Res.string.campaign_action_error_server)
                            }
                        }
                    }
                },
            ) { Text(stringResource(Res.string.identity_consent_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitting) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        },
    )
}

/**
 * After the first campaign this identity owns: losing the key now loses the campaign
 * (`IDENTITY_SPEC.md` §6.1). Shown until the phrase is revealed, a file exported, or "Not now".
 */
@Composable
internal fun RecoveryReminderDialog(onOpenSettings: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(stringResource(Res.string.identity_nudge_title)) },
        text = { Text(stringResource(Res.string.identity_nudge_body)) },
        confirmButton = {
            TextButton(onClick = onOpenSettings) { Text(stringResource(Res.string.identity_nudge_open)) }
        },
        dismissButton = {
            TextButton(onClick = onLater) { Text(stringResource(Res.string.identity_nudge_later)) }
        },
    )
}
