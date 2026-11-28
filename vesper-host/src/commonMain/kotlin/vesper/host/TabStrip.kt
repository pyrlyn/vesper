package vesper.host

import vesper.term.Frame
import vesper.term.Terminal

private const val ESC = "\u001b"

/** Cells a label takes at most, so one long title leaves room for the others. */
private const val MAX_LABEL = 24

/** Cells a label keeps however many tabs share the row: a space, a character, a space. */
private const val MIN_LABEL = 3

/**
 * The row of tab labels over a window's panes. It is a one-row terminal fed the labels, so a host
 * draws it like any pane, in the panes' font, and a wide character takes the cells it takes there.
 * The selected tab is in reverse video.
 */
public class TabStrip {
    private val terminal = Terminal(1, 1, 0)
    public val frame: Frame = Frame()
    public val sources: RowSources = RowSources()

    // The columns each label covers, for the pointer.
    private var spans = emptyList<IntRange>()
    private var shown: Triple<List<String>, Int, Int>? = null

    /** Shows [titles] across [cols] cells with tab [selected] picked; nothing changes when nothing did. */
    public fun show(
        titles: List<String>,
        selected: Int,
        cols: Int,
    ) {
        val next = Triple(titles, selected, cols)
        if (next == shown) return
        shown = next
        terminal.resize(cols, 1)
        // Wrap off: a row too narrow for every label cuts the last ones instead of scrolling the row away.
        feed("$ESC[?7l$ESC[?25l$ESC[H$ESC[2K")
        val label = (cols / titles.size.coerceAtLeast(1) - 1).coerceIn(MIN_LABEL, MAX_LABEL)
        spans =
            titles.mapIndexed { i, title ->
                val start = terminal.cursor.col
                feed(if (i == selected) "$ESC[7m" else "")
                feed(" ${fitted(title, label - 2)} $ESC[0m")
                val end = terminal.cursor.col
                feed(" ")
                start until end
            }
        terminal.updateFrame(frame)
        sources.absorb(frame.damage, frame.rows)
    }

    /** The tab whose label covers column [col]; null between labels and past the last. */
    public fun tabAt(col: Int): Int? = spans.indexOfFirst { col in it }.takeIf { it >= 0 }

    private fun feed(text: String) = terminal.feed(text.encodeToByteArray())
}

/**
 * [title] as a label of at most [chars] characters. A program sets the title, so its control
 * characters go: fed to the strip's terminal they would act instead of showing.
 */
private fun fitted(
    title: String,
    chars: Int,
): String {
    val clean = title.filterNot(Char::isISOControl)
    if (clean.length <= chars) return clean
    val cut = clean.take(chars - 1)
    // A cut between the halves of a surrogate pair would leave half a character.
    return (if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut) + "…"
}
