package cut.the.crap

import androidx.compose.ui.window.ComposeUIViewController
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor2.KtorNetworkFetcherFactory
import coil3.request.crossfade
import cut.the.crap.ui.App
import cut.the.crap.data.backup.BackupManager
import cut.the.crap.data.rest.AppConfig
import cut.the.crap.data.rest.httpClientEngine
import cut.the.crap.data.rest.networkModule
import cut.the.crap.data.rest.repositoryModule
import cut.the.crap.di.iosDatabaseModule
import cut.the.crap.di.iosIdentityModule
import cut.the.crap.di.iosPlatformModule
import cut.the.crap.di.viewModelModule
import cut.the.crap.identity.identityModule
import cut.the.crap.platform.IosIdentityKeyStore
import cut.the.crap.platform.KeychainItem
import cut.the.crap.platform.Log
import cut.the.crap.platform.NativeCrypto
import cut.the.crap.share.ShareExtensionMirror
import cut.the.crap.share.shareModule
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import org.koin.dsl.module
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

/**
 * Dev API base URL for iOS.
 *
 * **This address is a dead relic, kept deliberately.** It points at a job-queue server on a private
 * LAN that no longer answers; it is retained so the wiring stays intact and the seam is obvious
 * when a real endpoint arrives. Nothing here reaches the public internet, and the failure mode is a
 * connection timeout, not a leak.
 *
 * Two things keep it safe to carry into a release build, and both must hold if it is ever changed:
 * - The address is in a private range (RFC 1918). The `NSAppTransportSecurity` exception in
 *   `iosApp/iosApp/Info.plist` is `NSAllowsLocalNetworking`, which permits cleartext *only* to
 *   loopback, `.local` and private ranges. It is not `NSAllowsArbitraryLoads`, which would open
 *   cleartext to the whole internet and is an App Store review flag.
 * - Because it is cleartext, it must never carry anything worth intercepting. It carries nothing
 *   today: identity signatures go only to the campaign host ([CAMPAIGN_BASE_URL], https), never to
 *   this one (`CtcSignature`), and there are no credentials in play.
 *
 * A real endpoint must be `https://`, at which point the ATS exception above should be deleted
 * rather than widened. See doc/IOS_RELEASE_PREP.md §2.
 */
private const val DEV_API_BASE_URL = "http://192.168.1.100:8080"

/** Origin of the action-campaign site (`/api/abu-safiya`) — a different host from the one above. */
private const val CAMPAIGN_BASE_URL = "https://cutthecrap.link"

private const val TAG = "setupKoin"

/**
 * Starts the Koin graph for iOS. Called once from the Swift `App` before the first
 * [MainViewController]. Named `setupKoin` rather than `initKoin` because Kotlin/Native renames
 * `init*` exports to `doInit*` in Swift. [nativeCrypto] is required, not defaulted: Kotlin default
 * arguments don't bridge to Swift, and the Swift side is the only place CryptoKit can live
 * (`iosApp/iosApp/CryptoKitNative.swift`).
 *
 * The module set mirrors Android's `MainActivity`: the iOS platform, database and identity modules
 * plus the shared network/repository/share/identity/viewModel modules. `AppConfig` is provided
 * inline here (Android reads it from `BuildConfig` in `androidAppModule`).
 */
fun setupKoin(nativeCrypto: NativeCrypto) {
    // Before anything can read the seed: drop a Keychain item an earlier install left behind
    // (plan P5). On failure the marker stays unset and the next launch tries again.
    runCatching {
        IosIdentityKeyStore.wipeIfFreshInstall(
            NSUserDefaults.standardUserDefaults,
            KeychainItem(IosIdentityKeyStore.SERVICE, IosIdentityKeyStore.ACCOUNT),
        )
    }.onFailure { Log.w(TAG, "Fresh-install Keychain wipe failed: ${it.message}") }

    val koin = startKoin {
        modules(
            module {
                single {
                    AppConfig(
                        apiBaseUrl = DEV_API_BASE_URL,
                        campaignBaseUrl = CAMPAIGN_BASE_URL,
                    )
                }
            },
            iosPlatformModule,
            iosIdentityModule(nativeCrypto),
            iosDatabaseModule,
            networkModule,
            repositoryModule,
            shareModule,
            identityModule,
            viewModelModule,
        )
    }.koin
    setupImageLoader()

    // Keep the Share Extension's snapshot (setting, theme, campaign picker) in step with the app.
    ShareExtensionMirror.start()

    // Fire-and-forget daily database backup, mirroring Android's MainActivity.onCreate. Errors are
    // swallowed inside performDailyBackupIfNeeded (it returns false), so this never fails startup.
    CoroutineScope(Dispatchers.Default).launch {
        koin.get<BackupManager>().performDailyBackupIfNeeded()
    }
}

/**
 * Coil's singleton ImageLoader for iOS — the counterpart to Android's
 * `MyApplication : SingletonImageLoader.Factory`. Coil 3 ships no network fetcher, so without this
 * the link-card thumbnails (`AsyncImage`) never load on iOS. `setSafe` sets the factory only if one
 * isn't already installed. The fetcher gets its own Ktor client on the Darwin engine — separate from
 * the API client, which has a base-URL `defaultRequest` that must not be prepended to image URLs.
 */
private fun setupImageLoader() {
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory(httpClient = { HttpClient(httpClientEngine()) }))
            }
            .crossfade(true)
            .build()
    }
}

/**
 * The Compose entry point the Xcode app embeds — the real shared [App], the same composable the
 * Android launcher renders (WP7 moved the screens and `NavigationGraph` into commonMain).
 */
fun MainViewController(): UIViewController = ComposeUIViewController(
    // The Info.plist sets CADisableMinimumFrameDurationOnPhone=true (for high-refresh displays),
    // but we also opt out of Compose's *crash-on-startup* strict check so a plist/packaging hiccup
    // can never hard-fail launch. Performance is unaffected — the plist key still applies.
    configure = { enforceStrictPlistSanityCheck = false },
) {
    App()
}
