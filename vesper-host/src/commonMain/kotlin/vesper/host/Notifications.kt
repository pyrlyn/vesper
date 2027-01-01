package vesper.host

import vesper.term.Event
import vesper.unicode.GraphemeState
import vesper.unicode.appendCodePoint
import vesper.unicode.forEachCodePoint
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// What both hosts show of the notifications a program asks for with OSC 9 and OSC 777: the text, how
// often and when. Ported from the removed Swift host's `Notifications.swift`; only handing a notice to
// the system is left to each host.

private const val TITLE_MAX = 64
private const val BODY_MAX = 240
private const val APP_NAME = "Vesper"
private const val ELLIPSIS = "…"
private const val MAX_BMP = 0xFFFF

/** The joiners emoji and some scripts need, the only invisible formatting characters that stay. */
private const val ZERO_WIDTH_NON_JOINER = 0x200C
private const val ZERO_WIDTH_JOINER = 0x200D

/** U+FFFE and U+FFFF, which XML 1.0 forbids, so a Windows notification cannot carry them. */
private val XML_FORBIDDEN = 0xFFFE..0xFFFF

/** Formatting characters (category Cf) past the first plane, for which Kotlin has no category. */
private val SUPPLEMENTARY_FORMAT =
    listOf(
        0x110BD..0x110BD,
        0x110CD..0x110CD,
        0x13430..0x1343F,
        0x1BCA0..0x1BCA3,
        0x1D173..0x1D17A,
        0xE0001..0xE0001,
        0xE0020..0xE007F,
    )

/** A desktop notification ready to show: both texts are cleaned, cut and never empty. */
public data class Notice(
    public val title: String,
    public val body: String,
)

/**
 * The notice to show for this event, or null when its body is empty: a title alone says nothing. A
 * program that gives no title gets [windowTitle], the title of its tab or window, and then the app's
 * name.
 */
public fun Event.Notification.notice(windowTitle: String?): Notice? {
    val text = clean(body, BODY_MAX).ifEmpty { return null }
    val named = clean(title, TITLE_MAX).ifEmpty { clean(windowTitle.orEmpty(), TITLE_MAX) }
    return Notice(named.ifEmpty { APP_NAME }, text)
}

/**
 * A pane's notifications: what [take] returns is shown, the rest is dropped. A pane may show [BURST] at
 * once and then one more every [REFILL], so a program cannot flood the desktop.
 */
public class PaneNotices(
    private val time: TimeSource = TimeSource.Monotonic,
) {
    /** What the pane may still spend; one notice costs [REFILL]. */
    private var credit = FULL
    private var updated: TimeMark = time.markNow()

    /**
     * The notice to show for [event], or null. Nothing shows while [windowActive], where the user is
     * already looking, and neither that nor an empty body counts against the limit.
     */
    public fun take(
        event: Event.Notification,
        windowActive: Boolean,
        windowTitle: String?,
    ): Notice? {
        if (windowActive) return null
        val notice = event.notice(windowTitle) ?: return null
        credit = minOf(FULL, credit + updated.elapsedNow())
        updated = time.markNow()
        if (credit < REFILL) return null
        credit -= REFILL
        return notice
    }

    private companion object {
        const val BURST = 3
        val REFILL: Duration = 5.seconds
        val FULL: Duration = REFILL * BURST
    }
}

/**
 * [text] with runs of tabs, line ends and spaces as one space, other control and invisible formatting
 * characters dropped (a right-to-left override could reorder what the reader sees), trimmed, and cut to
 * [max] grapheme clusters, the last one an ellipsis.
 */
private fun clean(
    text: String,
    max: Int,
): String {
    val kept = StringBuilder()
    text.forEachCodePoint { cp ->
        when {
            cp == '\t'.code || cp == '\n'.code || cp == '\r'.code || cp == ' '.code -> {
                if (kept.isNotEmpty() && kept.last() != ' ') kept.append(' ')
            }

            !isDropped(cp) -> {
                kept.appendCodePoint(cp)
            }
        }
    }
    return cut(kept.trimEnd(' ').toString(), max)
}

private fun isDropped(cp: Int): Boolean =
    when {
        cp == ZERO_WIDTH_NON_JOINER || cp == ZERO_WIDTH_JOINER -> false
        cp in XML_FORBIDDEN -> true
        cp > MAX_BMP -> SUPPLEMENTARY_FORMAT.any { cp in it }
        else -> cp.toChar().category in DROPPED_CATEGORIES
    }

/** A surrogate that reaches the category check has no partner, so it is no text. */
private val DROPPED_CATEGORIES = setOf(CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.SURROGATE)

/** [text] when it has at most [max] clusters, else its first `max - 1` and an ellipsis. */
private fun cut(
    text: String,
    max: Int,
): String {
    val graphemes = GraphemeState()
    var clusters = 0
    var units = 0
    var end = 0
    text.forEachCodePoint { cp ->
        if (graphemes.next(cp)) {
            if (clusters == max - 1) end = units
            if (clusters == max) return text.substring(0, end) + ELLIPSIS
            clusters++
        }
        units += if (cp > MAX_BMP) 2 else 1
    }
    return text
}
