package vesper.windows

import vesper.host.PaneViewport

/**
 * One pane as a UI Automation client sees it: a text element of its own. The [pane] id outlives
 * splits and closes of its neighbours, so a client's reference to it stays valid; [bounds] are in
 * the window's client pixels.
 */
data class PaneElement(
    val pane: Int,
    val name: String,
    val bounds: PixelRect,
    val focused: Boolean,
)

/**
 * A tab's panes as automation elements, in reading order: the order focus moves in and the layout
 * lists them. The panes are regions of one swap chain, not windows, so nothing else describes them.
 */
fun paneElements(
    viewports: List<PaneViewport>,
    focused: Int,
): List<PaneElement> =
    viewports.mapIndexed { i, v ->
        PaneElement(
            v.pane,
            "Terminal, pane ${i + 1}",
            PixelRect(v.x.toDouble(), v.y.toDouble(), v.width.toDouble(), v.height.toDouble()),
            v.pane == focused,
        )
    }

/** The pane [step] places after [pane] in reading order (before it for a negative step); null past either end or for a pane not in the list. */
fun List<PaneElement>.sibling(
    pane: Int,
    step: Int,
): PaneElement? {
    val at = indexOfFirst { it.pane == pane }
    return if (at < 0) null else getOrNull(at + step)
}

/** The pane under the client pixel ([x], [y]), the right and bottom edges excluded; null in a divider or the tab strip. */
fun List<PaneElement>.at(
    x: Double,
    y: Double,
): PaneElement? =
    firstOrNull { (_, _, b) ->
        x >= b.x && x < b.x + b.width && y >= b.y && y < b.y + b.height
    }

/** Decides which pane to announce as having the keyboard focus, and when. */
class PaneFocusTracker {
    private var announced: Int? = null

    /**
     * The pane to announce, or null for none. [pane] takes the typing; it counts only while the
     * window has the keyboard focus, and losing that forgets the last announcement, so getting it
     * back announces again.
     */
    fun observe(
        windowFocused: Boolean,
        pane: Int?,
    ): Int? {
        val now = if (windowFocused) pane else null
        if (now == announced) return null
        announced = now
        return now
    }
}
