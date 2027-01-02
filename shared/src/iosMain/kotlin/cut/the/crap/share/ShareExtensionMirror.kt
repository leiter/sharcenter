package cut.the.crap.share

import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.SettingsRepository
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.platform.Log
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_country_search_empty
import cut.the.crap.shared.resources.campaign_country_search_hint
import cut.the.crap.shared.resources.campaign_picker_back_to_countries
import cut.the.crap.shared.resources.campaign_picker_country_posts
import cut.the.crap.shared.resources.campaign_picker_used_times
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_empty
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_title
import cut.the.crap.shared.resources.share_edit_dialog_cancel
import cut.the.crap.shared.resources.share_edit_dialog_comment_label
import cut.the.crap.shared.resources.share_edit_dialog_comment_on_x
import cut.the.crap.shared.resources.share_edit_dialog_copy_text
import cut.the.crap.shared.resources.share_edit_dialog_keywords_label
import cut.the.crap.shared.resources.share_edit_dialog_link_label
import cut.the.crap.shared.resources.share_edit_dialog_pick_campaign_text
import cut.the.crap.shared.resources.share_edit_dialog_quote_on_x
import cut.the.crap.shared.resources.share_edit_dialog_save
import cut.the.crap.shared.resources.share_edit_dialog_save_as_post
import cut.the.crap.shared.resources.share_edit_dialog_save_to_link
import cut.the.crap.shared.resources.share_edit_dialog_title
import cut.the.crap.shared.resources.share_extension_quote_ready
import cut.the.crap.shared.resources.share_extension_reply_ready
import cut.the.crap.shared.resources.share_extension_saved
import cut.the.crap.tools.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

/**
 * Keeps `<AppGroup>/share-extension.json` — the [ShareExtensionSnapshot] the Share Extension reads —
 * in step with the app: rewritten whenever the "edit before saving" setting, the theme or the
 * campaign-country usage changes, and whenever fresh campaigns arrive.
 *
 * Campaigns are fetched here rather than by the extension, which has no identity, no network stack
 * and a tight memory budget. A fetch happens when the app becomes active and the last one is older
 * than [CAMPAIGN_REFRESH_MS]; a failed fetch keeps the campaigns already in the file, so the picker
 * still works offline with what the app last saw.
 */
object ShareExtensionMirror {

    private const val TAG = "ShareExtensionMirror"
    private const val FILE_NAME = "share-extension.json"
    private const val CAMPAIGN_REFRESH_MS = 15 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fs: FileSystem get() = FileSystem.SYSTEM
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val catalog = MutableStateFlow<SnapshotCatalog?>(null)
    private val refreshMutex = Mutex()
    private var started = false

    /** Starts mirroring. Called once from `setupKoin`, after the graph exists. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val koin = KoinPlatform.getKoinOrNull() ?: return@launch
            val settings = koin.get<SettingsRepository>()
            val history = koin.get<CampaignCountryHistoryRepository>()

            // What the file already holds: a cold start must not blank the extension's picker
            // until the next fetch succeeds. Only if no fetch has landed first.
            catalog.compareAndSet(null, readSnapshot()?.catalog())

            combine(settings.settingsFlow, history.usageByCampaign, catalog) { appSettings, usage, cat ->
                Triple(appSettings, usage, cat)
            }.collectLatest { (appSettings, usage, cat) ->
                try {
                    val snapshot = buildShareExtensionSnapshot(
                        settings = appSettings,
                        labels = labels(),
                        catalog = cat,
                        usageByCampaign = usage,
                        usedTimes = { getPluralString(Res.plurals.campaign_picker_used_times, it, it) },
                        postCount = { getPluralString(Res.plurals.campaign_picker_country_posts, it, it) },
                    )
                    write(snapshot)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Could not write the share-extension snapshot", e)
                }
            }
        }
    }

    /** Fetches campaigns when the last fetch is older than [CAMPAIGN_REFRESH_MS]. */
    suspend fun refreshCampaignsIfStale() {
        refreshMutex.withLock {
            val now = currentTimeMillis()
            val last = catalog.value?.fetchedAt
            if (last != null && now - last < CAMPAIGN_REFRESH_MS) return
            val koin = KoinPlatform.getKoinOrNull() ?: return
            val repository = koin.get<CampaignRepository>()
            try {
                // list() failing means "unknown", not "none": keep what we have.
                val summaries = repository.list().getOrNull() ?: return
                val campaigns = summaries.mapNotNull { repository.get(it.id).getOrNull() }
                catalog.value = catalogOf(campaigns, fetchedAt = now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Campaign refresh for the share extension failed", e)
            }
        }
    }

    private fun path(): okio.Path? = ShareInbox.containerPath()?.let { "$it/$FILE_NAME".toPath() }

    private fun readSnapshot(): ShareExtensionSnapshot? = try {
        path()?.takeIf { fs.exists(it) }?.let { file ->
            json.decodeFromString<ShareExtensionSnapshot>(fs.read(file) { readUtf8() })
        }
    } catch (e: Exception) {
        Log.e(TAG, "Unreadable share-extension snapshot, starting over", e)
        null
    }

    /** Written beside and then moved over the old file, so the extension never reads half of it. */
    private fun write(snapshot: ShareExtensionSnapshot) {
        val file = path() ?: return
        val temp = "$file.tmp".toPath()
        fs.write(temp) { writeUtf8(json.encodeToString(ShareExtensionSnapshot.serializer(), snapshot)) }
        fs.atomicMove(temp, file)
    }

    private suspend fun labels() = ShareExtensionLabels(
        title = getString(Res.string.share_edit_dialog_title),
        link = getString(Res.string.share_edit_dialog_link_label),
        keywords = getString(Res.string.share_edit_dialog_keywords_label),
        comment = getString(Res.string.share_edit_dialog_comment_label),
        pickCampaignText = getString(Res.string.share_edit_dialog_pick_campaign_text),
        saveAsPost = getString(Res.string.share_edit_dialog_save_as_post),
        saveToLink = getString(Res.string.share_edit_dialog_save_to_link),
        copyText = getString(Res.string.share_edit_dialog_copy_text),
        pickerTitle = getString(Res.string.share_edit_dialog_campaign_picker_title),
        pickerEmpty = getString(Res.string.share_edit_dialog_campaign_picker_empty),
        searchHint = getString(Res.string.campaign_country_search_hint),
        // Kept with its placeholder: the extension substitutes the query itself.
        searchEmpty = getString(Res.string.campaign_country_search_empty, "%1\$s"),
        backToCountries = getString(Res.string.campaign_picker_back_to_countries),
        save = getString(Res.string.share_edit_dialog_save),
        cancel = getString(Res.string.share_edit_dialog_cancel),
        saved = getString(Res.string.share_extension_saved),
        replyOnX = getString(Res.string.share_edit_dialog_comment_on_x),
        quoteOnX = getString(Res.string.share_edit_dialog_quote_on_x),
        replyReady = getString(Res.string.share_extension_reply_ready),
        quoteReady = getString(Res.string.share_extension_quote_ready),
    )
}
