package cut.the.crap.platform

/**
 * The system clipboard.
 *
 * Compose does expose `LocalClipboard` in common code, but only inside composition. The callers
 * here are action handlers, not composables, so they need a plain injectable interface.
 */
interface Clipboard {
    fun copy(text: String)

    /** The clipboard's current text, or null if it holds nothing readable as text. */
    fun paste(): String?

    /**
     * True where the system itself confirms every copy, so an app message would only double it.
     * Android 13+ shows its own clipboard preview; iOS and the desktop show nothing.
     */
    val systemConfirmsCopy: Boolean get() = false
}

/**
 * Copies [text] and runs [confirm] (usually a "copied" message) only where the system does not
 * confirm copies itself — one confirmation per copy on every platform. Every copy the user asks
 * for goes through here; copies made on the way to something else (Facebook's sharer) do not.
 */
inline fun Clipboard.copyConfirmed(text: String, confirm: () -> Unit) {
    copy(text)
    if (!systemConfirmsCopy) confirm()
}
