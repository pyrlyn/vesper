package vesper.windows

import vesper.term.TextRange

/** The lines of the new text that differ from the old one, both inclusive. */
data class TextChange(
    val firstLine: Int,
    val lastLine: Int,
) {
    companion object {
        /**
         * What changed from [previous] to [next], or null when nothing did, so a host raises
         * `TextChanged` only for output that changed the text: a repaint of the same text or a
         * cursor blink is not one. Without a previous text every line changed.
         */
        fun between(
            previous: String?,
            next: String,
        ): TextChange? {
            val now = next.split('\n')
            if (previous == null) return TextChange(0, now.size - 1)
            if (previous == next) return null
            val old = previous.split('\n')
            var prefix = 0
            while (prefix < old.size && prefix < now.size && old[prefix] == now[prefix]) prefix++
            var suffix = 0
            while (suffix < old.size - prefix && suffix < now.size - prefix && old[old.size - suffix - 1] == now[now.size - suffix - 1]) {
                suffix++
            }
            // Lines only removed leave nothing in the new text to point at; the line where they were stands for them.
            val first = minOf(prefix, now.size - 1)
            return TextChange(first, maxOf(first, now.size - suffix - 1))
        }
    }
}

/**
 * Decides when a pane's text changed in a way a UI Automation client must hear of. Reading and
 * comparing the whole text on every frame costs something a terminal nobody listens to should not
 * pay, so the text is read only while a client listens.
 */
class TextChangeTracker {
    private var last: String? = null

    /**
     * What changed since the previous call, or null for nothing. The first call after a stretch with
     * no listener reports every line, since the client has seen none of it. [read] is not called
     * while nobody is [listening].
     */
    fun observe(
        listening: Boolean,
        read: () -> String,
    ): TextChange? {
        if (!listening) {
            last = null
            return null
        }
        val next = read()
        return TextChange.between(last, next).also { last = next }
    }
}

/**
 * Decides when a pane's selection, or with none its caret, moved in a way a UI Automation client
 * must hear of. Like [TextChangeTracker] it reads nothing while nobody listens.
 */
class SelectionTracker {
    private var last: TextRange? = null

    /**
     * Whether the range [read] gives differs from the previous call's. The first call after a
     * stretch with no listener only takes the baseline: a client that just started listening asks
     * for the selection itself.
     */
    fun observe(
        listening: Boolean,
        read: () -> TextRange,
    ): Boolean {
        if (!listening) {
            last = null
            return false
        }
        val next = read()
        val moved = last != null && last != next
        last = next
        return moved
    }
}
