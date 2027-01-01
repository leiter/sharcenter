package cut.the.crap.platform

import cut.the.crap.fake.FakeClipboard
import kotlin.test.Test
import kotlin.test.assertEquals

/** One confirmation per copy: the app's own message only where the system shows none. */
class CopyConfirmedTest {

    @Test
    fun `where the system shows nothing, the app confirms the copy`() {
        val clipboard = FakeClipboard(systemConfirmsCopy = false)
        var confirmations = 0

        clipboard.copyConfirmed("hello") { confirmations++ }

        assertEquals("hello", clipboard.text)
        assertEquals(1, confirmations)
    }

    @Test
    fun `where the system confirms itself, as on Android 13+, the app stays quiet but still copies`() {
        val clipboard = FakeClipboard(systemConfirmsCopy = true)
        var confirmations = 0

        clipboard.copyConfirmed("hello") { confirmations++ }

        assertEquals("hello", clipboard.text)
        assertEquals(0, confirmations)
    }

    @Test
    fun `a clipboard that says nothing about it is taken not to confirm`() {
        val plain = object : Clipboard {
            override fun copy(text: String) {}
            override fun paste(): String? = null
        }
        assertEquals(false, plain.systemConfirmsCopy)
    }
}
