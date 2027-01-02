package cut.the.crap.share

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** What the iOS inbox drain does with the X action the Share Extension recorded. */
class ShareDrainTest {

    private fun share(id: String, finish: ShareFinish, comment: String? = "Text $id", saveToLink: Boolean = false) =
        PendingShare(id, SharedDraftEntry("https://x.com/a/status/1", comment = comment, saveToLink = saveToLink, finish = finish))

    @Test
    fun `an entry from an older extension has no action and is only saved`() {
        val entry = shareInboxJson.decodeFromString<SharedDraftEntry>("""{"url":"https://a.b","comment":"Hi"}""")

        assertThat(entry.finish).isEqualTo(ShareFinish.SaveOnly)
    }

    @Test
    fun `the names Swift writes are understood`() {
        fun finish(name: String) =
            shareInboxJson.decodeFromString<SharedDraftEntry>("""{"url":"u","finish":"$name"}""").finish

        assertThat(finish("SaveOnly")).isEqualTo(ShareFinish.SaveOnly)
        assertThat(finish("CommentOnX")).isEqualTo(ShareFinish.CommentOnX)
        assertThat(finish("QuoteOnX")).isEqualTo(ShareFinish.QuoteOnX)
        // A newer extension's action: keep the share, drop the action.
        assertThat(finish("SomethingNew")).isEqualTo(ShareFinish.SaveOnly)
    }

    @Test
    fun `only the newest X action is handed off, and it comes last`() {
        val plan = drainPlan(
            listOf(
                share("old-reply", ShareFinish.CommentOnX),
                share("new-quote", ShareFinish.QuoteOnX),
                share("plain", ShareFinish.SaveOnly),
            )
        )

        assertThat(plan.map { it.share.id to it.then }).containsExactly(
            "old-reply" to ShareFinish.SaveOnly,
            "plain" to ShareFinish.SaveOnly,
            "new-quote" to ShareFinish.QuoteOnX,
        ).inOrder()
    }

    @Test
    fun `a reply that is not handed off keeps its text on the link`() {
        val plan = drainPlan(listOf(share("old", ShareFinish.CommentOnX), share("new", ShareFinish.CommentOnX)))

        assertThat(plan.first().share.entry!!.saveToLink).isTrue()
        // The one going to X keeps the user's choice.
        assertThat(plan.last().share.entry!!.saveToLink).isFalse()
    }

    @Test
    fun `an action without text, and an unreadable file, open nothing but stay in the plan`() {
        val plan = drainPlan(listOf(share("empty", ShareFinish.CommentOnX, comment = " "), PendingShare("broken", null)))

        assertThat(plan.map { it.share.id }).containsExactly("empty", "broken").inOrder()
        assertThat(plan.map { it.then }.toSet()).containsExactly(ShareFinish.SaveOnly)
    }
}
