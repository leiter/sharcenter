package cut.the.crap.share

import com.google.common.truth.Truth.assertThat
import cut.the.crap.data.domain.ContentLink
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.createPreferencesStore
import cut.the.crap.fake.FakeContentItemRepository
import cut.the.crap.fake.FakeContentLinkRepository
import cut.the.crap.fake.FakeKeywordRepository
import cut.the.crap.platform.ExternalApp
import cut.the.crap.platform.UrlOpener
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * [ShareCompleter]: the save plus the X hand-off, which is the step a share extension cannot have.
 *
 * What is asserted is the URL handed to the browser, because that is the part a hand test cannot
 * check — X renders something plausible for a malformed intent, so seeing a compose window open is
 * no evidence the reply is attached to the right post.
 */
class ShareCompleterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val links = FakeContentLinkRepository()
    private val keywords = FakeKeywordRepository()
    private val posts = FakeContentItemRepository()
    private val history by lazy {
        CampaignCountryHistoryRepository(
            createPreferencesStore("unused", "${tempFolder.root.path}/history.preferences_pb".toPath()),
        )
    }

    /** Resolves everything to itself, so the test asserts on the link as given. */
    private val handler = object : SharedLinkHandler {
        override fun recognizes(url: String) = true
        override suspend fun resolve(url: String) = UrlResolution.Resolved(url, changed = false)
        override fun handleToSaveInstead(url: String): String? = null
        override suspend fun enrich(contentLink: ContentLink): ContentLink? = null
    }

    private class RecordingUrlOpener : UrlOpener {
        val opened = mutableListOf<String>()
        override fun open(url: String, preferApp: ExternalApp?) {
            opened += url
        }
    }

    private val opener = RecordingUrlOpener()

    private val completer by lazy {
        ShareCompleter(
            SharedDraftSaver(SharedUrlProcessor(links, keywords, listOf(handler)), posts, history),
            opener,
        )
    }

    private val postLink = "https://x.com/someone/status/1234567890"

    @Test
    fun `save only stores the link and opens nothing`() = runBlocking {
        completer.complete(
            SharedDraftEntry(url = postLink, comment = "Free him"),
            ShareFinish.SaveOnly,
        )

        assertThat(links.getStoredItems().single().link).isEqualTo(postLink)
        assertThat(opener.opened).isEmpty()
    }

    @Test
    fun `a reply is attached to the post that was shared in`() = runBlocking {
        completer.complete(
            SharedDraftEntry(url = postLink, comment = "Free him"),
            ShareFinish.CommentOnX,
        )

        // in_reply_to carries the id, so X puts the text under that post rather than posting it
        // on its own — the whole point of the feature.
        assertThat(opener.opened.single())
            .isEqualTo("https://twitter.com/intent/tweet?in_reply_to=1234567890&text=Free%20him")
    }

    @Test
    fun `a quote carries the post as the attached url`() = runBlocking {
        completer.complete(
            SharedDraftEntry(url = postLink, comment = "Read this"),
            ShareFinish.QuoteOnX,
        )

        assertThat(opener.opened.single()).isEqualTo(
            "https://twitter.com/intent/tweet?text=Read%20this" +
                "&url=https%3A%2F%2Fx.com%2Fi%2Fstatus%2F1234567890"
        )
    }

    @Test
    fun `the link is saved even when there is nothing to post with`() = runBlocking {
        completer.complete(
            SharedDraftEntry(url = postLink, comment = null),
            ShareFinish.CommentOnX,
        )

        assertThat(links.getStoredItems().single().link).isEqualTo(postLink)
        // No text means no reply: opening an empty compose window would be worse than not opening.
        assertThat(opener.opened).isEmpty()
    }

    @Test
    fun `saving comes before the hand-off, so a dead browser cannot lose the draft`() = runBlocking {
        val throwing = object : UrlOpener {
            override fun open(url: String, preferApp: ExternalApp?) = error("no browser")
        }
        val completer = ShareCompleter(
            SharedDraftSaver(SharedUrlProcessor(links, keywords, listOf(handler)), posts, history),
            throwing,
        )

        runCatching {
            completer.complete(
                SharedDraftEntry(url = postLink, comment = "Free him", saveAsPost = true),
                ShareFinish.CommentOnX,
            )
        }

        assertThat(links.getStoredItems().single().link).isEqualTo(postLink)
        assertThat(posts.getStoredItems().single().text).isEqualTo("Free him")
    }
}
