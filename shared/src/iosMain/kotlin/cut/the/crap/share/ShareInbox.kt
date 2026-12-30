@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package cut.the.crap.share

import cut.the.crap.platform.Log
import cut.the.crap.platform.Notifier
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.share_toast_handle_exists
import cut.the.crap.shared.resources.share_toast_handle_saved
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL

/**
 * The **App Group** shared identifier — must match the `com.apple.security.application-groups`
 * entitlement on BOTH the app and the Share Extension, and the `appGroupId` in the extension's
 * Swift. Change all four together or the extension's writes land somewhere the app can't read.
 */
const val APP_GROUP_ID = "group.cut.the.crap.sharecenter"

/**
 * One captured share awaiting processing: [id] is the inbox file name, [entry] what it holds —
 * null when the file could not be read, so the drain can drop it instead of retrying it forever.
 */
data class PendingShare(val id: String, val entry: SharedDraftEntry?)

/**
 * The app-side of the iOS Share Extension hand-off. The extension (a separate process) writes each
 * share as one file under `<AppGroup>/inbox/`; this reads and clears that inbox. One file per share
 * (rather than a shared list) sidesteps cross-process append races and is crash-safe.
 *
 * Two formats: `<uuid>.json`, a [SharedDraftEntry] (the link plus what the extension's edit form
 * collected), and the bare-URL `<uuid>.txt` that extensions up to build 5 wrote.
 *
 * The actual save is not done here — see [drainShareInbox], which hands each entry to
 * [SharedDraftSaver], the same pipeline as Android's share dialog.
 */
object ShareInbox {

    private val fs: FileSystem get() = FileSystem.SYSTEM
    private val json = Json { ignoreUnknownKeys = true }

    /** The App Group container's path, or null when the entitlement is not provisioned. */
    fun containerPath(): String? =
        NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(APP_GROUP_ID)?.path

    /**
     * `<AppGroup container>/inbox`, created if missing. Null when the App Group container is
     * unavailable (entitlement not provisioned) — the drain then simply no-ops.
     */
    private fun inboxDirectory(): String? {
        val container: NSURL = NSFileManager.defaultManager
            .containerURLForSecurityApplicationGroupIdentifier(APP_GROUP_ID) ?: return null
        val inbox = container.URLByAppendingPathComponent("inbox", isDirectory = true) ?: return null
        NSFileManager.defaultManager.createDirectoryAtURL(inbox, true, null, null)
        return inbox.path
    }

    /** Every captured share currently in the inbox, oldest first. Empty (never throws) if absent. */
    fun pending(): List<PendingShare> {
        val dirPath = inboxDirectory() ?: return emptyList()
        val dir = dirPath.toPath()
        if (!fs.exists(dir)) return emptyList()
        return try {
            fs.list(dir)
                .filter { it.name.endsWith(".json") || it.name.endsWith(".txt") }
                .sortedBy { fs.metadataOrNull(it)?.lastModifiedAtMillis ?: 0L }
                .map { path -> PendingShare(id = path.name, entry = read(path)) }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading share inbox", e)
            emptyList()
        }
    }

    private fun read(path: okio.Path): SharedDraftEntry? = try {
        val text = fs.read(path) { readUtf8() }.trim()
        when {
            text.isEmpty() -> null
            path.name.endsWith(".json") -> json.decodeFromString<SharedDraftEntry>(text)
            else -> SharedDraftEntry(url = text)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Unreadable inbox entry: ${path.name}", e)
        null
    }

    /** Removes a processed entry by its [PendingShare.id]. */
    fun remove(id: String) {
        val dirPath = inboxDirectory() ?: return
        try {
            val file = "$dirPath/$id".toPath()
            if (fs.exists(file)) fs.delete(file)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove inbox entry: $id", e)
        }
    }

    private const val TAG = "ShareInbox"
}

private val drainScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val drainMutex = Mutex()

/**
 * Drains the Share-Extension inbox through [SharedDraftSaver], then lets the extension's snapshot
 * refresh its campaigns if they are stale ([ShareExtensionMirror.refreshCampaignsIfStale]).
 * Exported to Swift — called from `iOSApp` whenever the scene becomes active.
 *
 * Feedback: the extension already said "Saved to ShareCenter" over the app the user shared from,
 * so a plain link gets no second message here. Only what the extension could not know is reported:
 * that the link was a profile and went to the handle pool (or was already there).
 *
 * Fire-and-forget and safe to call repeatedly: a [Mutex] serialises overlapping calls (startup vs
 * foreground), and an empty inbox is a no-op. Each entry is removed after its attempt
 * (at-most-once; a transient failure is not retried).
 */
fun drainShareInbox() {
    drainScope.launch {
        drainMutex.withLock {
            val koin = KoinPlatform.getKoinOrNull() ?: return@withLock
            val saver = koin.get<SharedDraftSaver>()
            val notifier = koin.get<Notifier>()

            for (item in ShareInbox.pending()) {
                val entry = item.entry
                if (entry != null) {
                    try {
                        val outcome = saver.save(entry)
                        if (outcome is SharedDraftOutcome.HandleSaved) {
                            val result = outcome.result
                            notifier.show(
                                if (result.alreadyExisted) getString(Res.string.share_toast_handle_exists, result.handle)
                                else getString(Res.string.share_toast_handle_saved, result.handle)
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("ShareInbox", "Failed to process shared entry", e)
                    }
                }
                ShareInbox.remove(item.id)
            }
        }
        ShareExtensionMirror.refreshCampaignsIfStale()
    }
}
