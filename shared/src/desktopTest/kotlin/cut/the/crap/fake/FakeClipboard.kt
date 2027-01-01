package cut.the.crap.fake

import cut.the.crap.platform.Clipboard

/** Remembers what was copied; [systemConfirmsCopy] plays Android 13+ (true) or the rest (false). */
class FakeClipboard(override val systemConfirmsCopy: Boolean = false) : Clipboard {
    var text: String? = null
        private set

    override fun copy(text: String) {
        this.text = text
    }

    override fun paste(): String? = text
}
