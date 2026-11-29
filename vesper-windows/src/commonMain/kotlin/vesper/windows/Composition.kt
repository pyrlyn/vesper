package vesper.windows

import vesper.term.PreeditClause
import vesper.term.PreeditKind

/**
 * How many compositions an input method has open and whether the text of one that just ended still
 * has to be read. The method reports a start and an end for each; the text is read in an edit
 * session it allows only after the end, so a key that arrives in between must find the session run
 * first, or Enter would go out before the text it committed.
 */
class CompositionTracker {
    private var open = 0

    val active: Boolean get() = open > 0

    /** Exactly one composition is open: the case in which an edit changes the text on show. */
    val onlyOne: Boolean get() = open == 1

    /** A composition ended and its text has not been read. */
    var pending: Boolean = false
        private set

    fun started() {
        open++
    }

    /** True when it was the last one: the text is ready to read, which is now [pending]. */
    fun ended(): Boolean {
        if (open == 0) return false
        open--
        if (open == 0) pending = true
        return open == 0
    }

    /** The text was read. */
    fun read() {
        pending = false
    }

    /** What a lost focus does, since the method drops the composition. */
    fun reset() {
        open = 0
        pending = false
    }
}

/**
 * What the input method's document holds, split for the terminal: [finished] text goes to the child
 * now, the [active] text shows at the cursor and is not sent, and [caret] is a UTF-16 index into it.
 */
data class CompositionSplit(
    val finished: String,
    val active: String,
    val caret: Int,
) {
    /**
     * The clauses of [active] from ranges the input method marked in the document: (start, end,
     * `TF_ATTR_*`) in characters from its start. Finished text is not in [active], so offsets shift
     * past it, and what falls outside the active text or is empty is dropped.
     */
    fun clauses(marked: List<Triple<Int, Int, Int>>): List<PreeditClause> =
        marked.sortedBy { it.first }.mapNotNull { (start, end, attribute) ->
            val from = (start - finished.length).coerceIn(0, active.length)
            val to = (end - finished.length).coerceIn(0, active.length)
            if (from < to) PreeditClause(from, to, kindOf(attribute)) else null
        }

    companion object {
        /**
         * The document is a list of runs, each composing or not. Finished text is only what comes
         * before the first composing run: it can no longer change, while a finished-looking run
         * between two compositions can, so that and everything after it is shown, not sent.
         * [caret] counts UTF-16 units from the start of the document.
         */
        fun of(
            runs: List<Pair<String, Boolean>>,
            caret: Int,
        ): CompositionSplit {
            val finished = StringBuilder()
            val active = StringBuilder()
            var composing = false
            for ((text, isComposing) in runs) {
                composing = composing || isComposing
                (if (composing) active else finished).append(text)
            }
            return CompositionSplit(finished.toString(), active.toString(), (caret - finished.length).coerceIn(0, active.length))
        }

        /**
         * The clause kind of a TSF display attribute (`TF_DISPLAYATTRIBUTE.bAttr`): the clause being
         * converted is the target, converted text is converted, and typed text, an input error and
         * anything unknown are still input.
         */
        fun kindOf(attribute: Int): PreeditKind =
            when (attribute) {
                TF_ATTR_TARGET_CONVERTED, TF_ATTR_TARGET_NOTCONVERTED -> PreeditKind.Target
                TF_ATTR_CONVERTED, TF_ATTR_FIXEDCONVERTED -> PreeditKind.Converted
                else -> PreeditKind.Input
            }
    }
}

// TF_DA_ATTR_INFO from msctf.h; common code cannot see the cinterop.
private const val TF_ATTR_TARGET_CONVERTED = 1
private const val TF_ATTR_CONVERTED = 2
private const val TF_ATTR_TARGET_NOTCONVERTED = 3
private const val TF_ATTR_FIXEDCONVERTED = 5
