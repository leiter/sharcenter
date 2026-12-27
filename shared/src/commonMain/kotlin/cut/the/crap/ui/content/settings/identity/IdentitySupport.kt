package cut.the.crap.ui.content.settings.identity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import cut.the.crap.identity.IdentityManager
import org.koin.compose.getKoin

/**
 * Whether this platform can hold an identity at all.
 *
 * Every app target loads `identityModule` today (iOS since `doc/IDENTITY_IOS_PLAN.md` T9). The
 * UI still asks rather than assumes, because a target without the module — a test graph, or a
 * future platform — must not offer a screen whose view model cannot be resolved.
 *
 * Asking Koin, rather than an `expect`/`actual` platform flag, keeps this true by construction —
 * the answer is "is the thing actually bound", which is the condition that matters.
 */
@Composable
fun rememberIdentitySupported(): Boolean {
    val koin = getKoin()
    return remember(koin) { koin.getOrNull<IdentityManager>() != null }
}
