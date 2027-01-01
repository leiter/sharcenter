package cut.the.crap.share

import com.google.common.truth.Truth.assertThat
import cut.the.crap.data.domain.ContentLink
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.createPreferencesStore
import cut.the.crap.fake.FakeContentItemRepository
import cut.the.crap.fake.FakeContentLinkRepository
import cut.the.crap.fake.FakeKeywordRepository
import cut.the.crap.tools.LinkMetadata
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * [SharedDraftSaver]: what the iOS Share Extension's form collected, saved the way Android's share
 * dialog saves it — plus the JSON contract with the Swift side that writes the entries.
 */
class SharedDraftSaverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val links = FakeContentLinkRepository()
    private val keywords = FakeKeywordRepository()
    private val posts = FakeContentItemRepository()
    // Lazy: the rule creates the folder only once the test starts.
    private val history by lazy {
        CampaignCountryHistoryRepository(
            createPreferencesStore("unused", "${tempFolder.root.path}/history.preferences_pb".toPath()),
        )
    }

    /** Recognises everything; turns `…/profile/<name>` into a handle, as the X handler would. */
    private val handler = object : SharedLinkHandler {
        override fun recognizes(url: String) = true
        override suspend fun resolve(url: String) =
            UrlResolution.Resolved(url.replace("t.co/x", "example.com/resolved"), changed = "t.co/x" in url)
        override fun handleToSaveInstead(url: String) =
            url.substringAfter("/profile/", "").ifEmpty { null }?.let { "@$it" }
        override suspend fun enrich(contentLink: ContentLink): ContentLink? = null
    }

    private val saver by lazy { SharedDraftSaver(SharedUrlProcessor(links, keywords, listOf(handler)), posts, history) }

    @Test
    fun `a bare entry saves the link and nothing else`() = runBlocking {
        val outcome = saver.save(SharedDraftEntry(url = " https://example.com/a "))

        assertThat(outcome).isInstanceOf(SharedDraftOutcome.LinkSaved::class.java)
        val saved = links.getStoredItems().single()
        assertThat(saved.link).isEqualTo("https://example.com/a")
        assertThat(saved.comment).isNull()
        assertThat(posts.getStoredItems()).isEmpty()
        assertThat(history.usageByCampaign.first()).isEmpty()
    }

    @Test
    fun `a caller that already resolved is not made to resolve again`() = runBlocking {
        // Android resolves up front, because only it can run the interactive X sign-in. Resolving
        // a second time here would be a needless round trip and a second chance to hit auth.
        val outcome = saver.save(
            SharedDraftEntry(url = "https://t.co/x"),
            resolution = LinkResolution.Done(wasResolved = true),
        )

        assertThat(links.getStoredItems().single().link).isEqualTo("https://t.co/x")
        assertThat((outcome as SharedDraftOutcome.LinkSaved).result.wasResolved).isTrue()
    }

    @Test
    fun `an edit made after resolving is what gets saved`() = runBlocking {
        // The dialog lets the link be edited after it was resolved; the edit is the intent.
        saver.save(
            SharedDraftEntry(url = " https://example.com/edited-by-hand "),
            resolution = LinkResolution.Done(wasResolved = false),
        )

        assertThat(links.getStoredItems().single().link).isEqualTo("https://example.com/edited-by-hand")
    }

    @Test
    fun `saved is reported before the enrichment runs`() = runBlocking {
        val order = mutableListOf<String>()
        val enriching = object : SharedLinkHandler {
            override fun recognizes(url: String) = true
            override suspend fun resolve(url: String) = UrlResolution.Resolved(url, changed = false)
            override fun handleToSaveInstead(url: String): String? = null
            override suspend fun enrich(contentLink: ContentLink): ContentLink? {
                order += "enrich"
                return null
            }
        }
        val saver = SharedDraftSaver(SharedUrlProcessor(links, keywords, listOf(enriching)), posts, history)

        saver.save(SharedDraftEntry(url = "https://example.com/a")) { order += "saved" }

        // The share sheet says "saved" and closes; waiting for a network fetch first would make
        // every share feel as slow as its slowest enrichment.
        assertThat(order).containsExactly("saved", "enrich").inOrder()
    }

    @Test
    fun `the link is resolved before it is saved`() = runBlocking {
        val outcome = saver.save(SharedDraftEntry(url = "https://t.co/x"))

        assertThat((outcome as SharedDraftOutcome.LinkSaved).result.wasResolved).isTrue()
        assertThat(links.getStoredItems().single().link).isEqualTo("https://example.com/resolved")
    }

    @Test
    fun `keywords, the comment on the link and the post draft are all saved when asked`() = runBlocking {
        saver.save(
            SharedDraftEntry(
                url = "https://example.com/a",
                keywords = listOf(" news ", "", "tech"),
                comment = "  Look at this  ",
                saveAsPost = true,
                saveToLink = true,
            )
        )

        val saved = links.getStoredItems().single()
        assertThat(LinkMetadata.getKeywords(saved)).containsExactly("news", "tech")
        assertThat(saved.comment).isEqualTo("Look at this")
        assertThat(posts.getStoredItems().single().text).isEqualTo("Look at this")
        assertThat(posts.getStoredItems().single().isActive).isFalse()
    }

    @Test
    fun `switched-off destinations keep the comment out`() = runBlocking {
        saver.save(SharedDraftEntry(url = "https://example.com/a", comment = "text", saveAsPost = false, saveToLink = false))

        assertThat(links.getStoredItems().single().comment).isNull()
        assertThat(posts.getStoredItems()).isEmpty()
    }

    @Test
    fun `a campaign text taken unchanged teaches the picker its country`() = runBlocking {
        saver.save(
            SharedDraftEntry(
                url = "https://example.com/a",
                comment = "Campaign post",
                saveAsPost = true,
                campaignId = "c1",
                countryCode = "de",
            )
        )

        assertThat(history.usageByCampaign.first()["c1"]?.get("de")?.count).isEqualTo(1)
    }

    @Test
    fun `a profile link goes to the handle pool, and its comment is still kept as a post`() = runBlocking {
        val first = saver.save(
            SharedDraftEntry(url = "https://x.com/profile/alice", comment = "note", saveAsPost = true, saveToLink = true)
        )
        val second = saver.save(SharedDraftEntry(url = "https://x.com/profile/alice"))

        assertThat((first as SharedDraftOutcome.HandleSaved).result.alreadyExisted).isFalse()
        assertThat((second as SharedDraftOutcome.HandleSaved).result.alreadyExisted).isTrue()
        assertThat(links.getStoredItems()).isEmpty()
        assertThat(posts.getStoredItems().single().text).isEqualTo("note")
    }

    @Test
    fun `a blank link is skipped`() = runBlocking {
        assertThat(saver.save(SharedDraftEntry(url = "  "))).isEqualTo(SharedDraftOutcome.Skipped)
        assertThat(links.getStoredItems()).isEmpty()
    }

    @Test
    fun `decodes an entry exactly as the Swift extension writes it`() {
        // JSONEncoder omits nil optionals and may add fields a later extension knows about.
        val fromSwift = """
            {"url":"https:\/\/example.com\/a","keywords":["k"],"comment":"c","saveAsPost":true,
             "saveToLink":false,"campaignId":"c1","countryCode":"de","futureField":1}
        """.trimIndent()
        val minimal = """{"url":"https:\/\/example.com\/b","keywords":[],"saveAsPost":true,"saveToLink":true}"""
        val json = Json { ignoreUnknownKeys = true }

        assertThat(json.decodeFromString<SharedDraftEntry>(fromSwift)).isEqualTo(
            SharedDraftEntry("https://example.com/a", listOf("k"), "c", true, false, "c1", "de")
        )
        assertThat(json.decodeFromString<SharedDraftEntry>(minimal)).isEqualTo(
            SharedDraftEntry("https://example.com/b", saveAsPost = true, saveToLink = true)
        )
    }
}
