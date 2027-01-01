package cut.the.crap.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.input.key.KeyShortcut
import cut.the.crap.platform.Clipboard
import cut.the.crap.platform.Log
import org.koin.compose.koinInject
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor2.KtorNetworkFetcherFactory
import coil3.request.crossfade
import cut.the.crap.data.rest.AppConfig
import cut.the.crap.data.rest.networkModule
import cut.the.crap.data.rest.repositoryModule
import cut.the.crap.di.viewModelModule
import cut.the.crap.share.shareModule
import org.koin.compose.KoinContext
import cut.the.crap.identity.identityModule
import org.koin.core.context.startKoin
import org.koin.dsl.module

/**
 * Fallback base URL for the message/job backend. There is no `BuildConfig` off Android, so the
 * value `:app` injects from `BuildConfig.API_BASE_URL` is resolved here instead — see
 * [configuredValue]. This default matches what `:app` ships and is a machine on the developer's
 * LAN, so a packaged desktop build reaches a live backend only when it is pointed at one.
 */
private const val DEFAULT_API_BASE_URL = "http://192.168.1.100:8080"

/**
 * Fallback origin of the action-campaign site (`/api/abu-safiya`) — a different host from the
 * backend above. Unlike the backend this default is the real public site, so the campaign features
 * work out of the box; override it to point at a local Flask server while working on the campaign
 * itself.
 */
private const val DEFAULT_CAMPAIGN_BASE_URL = "https://cutthecrap.link"

/** System property / environment variable read for the job-queue backend origin. */
private const val API_BASE_URL_PROPERTY = "sharecenter.apiBaseUrl"
private const val API_BASE_URL_ENV = "SHARECENTER_API_BASE_URL"

/** System property / environment variable read for the campaign site origin. */
private const val CAMPAIGN_BASE_URL_PROPERTY = "sharecenter.campaignBaseUrl"
private const val CAMPAIGN_BASE_URL_ENV = "SHARECENTER_CAMPAIGN_BASE_URL"

/**
 * Resolves one configurable origin: `-Dsharecenter.apiBaseUrl=…` wins, then the environment
 * variable, then the compiled-in [default].
 *
 * Desktop has no equivalent of Gradle's `buildConfigField`, and baking a host into the binary is
 * what made the packaged app useless to anyone not on the author's network. A system property
 * keeps `./gradlew :desktopApp:run -Dsharecenter.apiBaseUrl=…` working for development, while the
 * environment variable is what a `.deb`/`.msi`/`.dmg` install can actually be configured with.
 * Blank values are treated as absent, so an empty variable does not yield an unusable empty host.
 */
private fun configuredValue(property: String, environment: String, default: String): String =
    System.getProperty(property)?.takeIf { it.isNotBlank() }
        ?: System.getenv(environment)?.takeIf { it.isNotBlank() }
        ?: default

private const val TAG = "DesktopMain"

/**
 * The window menu that opens the share dialog. Plain constants rather than `Res.string`: reading a
 * string resource suspends, and `MenuBar` is not a place that can wait.
 */
private const val SHARE_MENU = "Share"
private const val SHARE_MENU_ADD_LINK = "Share a link…"

/**
 * The desktop entry point. Starts the shared Koin graph (desktop bindings + the common modules),
 * installs the Coil image loader the same way `MyApplication` does on Android, then opens the
 * single application window hosting [App]. [KoinContext] bridges the started global Koin into the
 * composition so `koinViewModel()` / `koinInject()` resolve.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val apiBaseUrl = configuredValue(
        property = API_BASE_URL_PROPERTY,
        environment = API_BASE_URL_ENV,
        default = DEFAULT_API_BASE_URL,
    )
    val campaignBaseUrl = configuredValue(
        property = CAMPAIGN_BASE_URL_PROPERTY,
        environment = CAMPAIGN_BASE_URL_ENV,
        default = DEFAULT_CAMPAIGN_BASE_URL,
    )

    // Logged because these are now configurable and silently wrong origins are the hardest class
    // of desktop bug to diagnose: "nothing loads" looks identical whether the backend is down or
    // the override never arrived.
    Log.i(TAG, "API origin: $apiBaseUrl")
    Log.i(TAG, "Campaign origin: $campaignBaseUrl")

    startKoin {
        modules(
            // AppConfig is provided inline (no BuildConfig off Android); networkModule is a plain
            // module that reads it — mirrors iOS MainViewController.setupKoin().
            module {
                single {
                    AppConfig(
                        apiBaseUrl = apiBaseUrl,
                        campaignBaseUrl = campaignBaseUrl,
                    )
                }
            },
            desktopPlatformModule,
            desktopDatabaseModule,
            identityModule,
            networkModule,
            repositoryModule,
            shareModule,
            viewModelModule,
        )
    }

    // Coil 3 ships no network fetcher, so register the Ktor 2 one — mirrors MyApplication on
    // Android, and reuses the HTTP stack :shared already depends on.
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory()) }
            .crossfade(true)
            .build()
    }

    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "ShareCenter",
        ) {
            KoinContext {
                val shareLink = rememberShareLinkState()
                val clipboard = koinInject<Clipboard>()

                // Desktop's answer to the Android share sheet. A menu item rather than a button
                // on the canvas: the window already carries a bottom bar and a compose FAB, and
                // the one place guaranteed not to sit on top of a screen is the menu bar. Links
                // can also simply be dropped on the window — see ShareLinkEntry.
                MenuBar {
                    Menu(SHARE_MENU, mnemonic = 'S') {
                        Item(
                            SHARE_MENU_ADD_LINK,
                            shortcut = KeyShortcut(Key.L, ctrl = true),
                            onClick = { shareLink.openFromClipboard(clipboard) },
                        )
                    }
                }

                App(shareLink)
            }
        }
    }
}
