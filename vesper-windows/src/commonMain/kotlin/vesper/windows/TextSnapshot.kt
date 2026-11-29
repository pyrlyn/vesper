package vesper.windows

import vesper.grid.Style
import vesper.term.Frame
import vesper.term.FrameCursor
import vesper.term.FramePreedit
import vesper.term.TextCell
import vesper.term.TextRange
import vesper.term.ViewportText
import vesper.term.cursorRange
import vesper.term.rangeAt
import vesper.term.selectedSpan
import kotlin.math.floor

/** A rectangle in the surface's pixels. */
data class PixelRect(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

/** Where a pane's cells are: the cell size and the pane's top left, all in the surface's pixels. */
data class CellGeometry(
    val cellWidth: Double,
    val cellHeight: Double,
    val x: Double,
    val y: Double,
) {
    /** [cells] cells (at least one) of [row] from [col]. */
    fun box(
        row: Int,
        col: Int,
        cells: Int,
    ): PixelRect = PixelRect(x + col * cellWidth, y + row * cellHeight, maxOf(cells, 1) * cellWidth, cellHeight)

    /** Where an input method's candidate window goes: under the composing text, or at the cursor when there is none. */
    fun compositionBox(
        preedit: FramePreedit?,
        cursor: FrameCursor?,
    ): PixelRect =
        if (preedit != null && preedit.cols > 0) {
            box(preedit.row, preedit.col, preedit.cols)
        } else {
            box(cursor?.row ?: 0, cursor?.col ?: 0, 1)
        }
}

/**
 * One pane's text as UI Automation sees it at one moment: the text, the cursor's place in it, the
 * cells' styles and the geometry that turns offsets into pixels and back. It is a copy, so a range a
 * client holds stays valid while output goes on; a client asks again for a fresh one.
 */
class TextSnapshot(
    val viewport: ViewportText,
    val geometry: CellGeometry,
    cursor: FrameCursor?,
    // The style of each cell, row-major, [cols] to a row; a cell it lacks has the default style.
    private val cols: Int = 0,
    private val cellStyles: List<Style> = emptyList(),
    look: TextLook? = null,
) {
    val text: UiaText = UiaText(viewport.text)

    /** The whole text. */
    val document: TextRange get() = text.document

    /** An empty range at the cursor. */
    val caret: TextRange = viewport.cursorRange(cursor)

    /**
     * The selection as one range from its first character to its last, or null with none. A block
     * selection is one range too, so the cells between its columns that it left out are inside it.
     */
    val selection: TextRange? = if (viewport.selected.isEmpty()) null else viewport.selectedSpan(cursor)

    /** The cells' styles as UI Automation text attributes; null when the host gave no [TextLook]. */
    val attributes: TextAttributes? = look?.let { TextAttributes(this, it) }

    /** The style of the cell at [row], [col]; the default one when the snapshot has none for it. */
    fun styleAt(
        row: Int,
        col: Int,
    ): Style {
        if (row < 0 || col !in 0 until cols) return Style.DEFAULT
        return cellStyles.getOrNull(row * cols + col) ?: Style.DEFAULT
    }

    /** The cells [range] covers, for selecting it through the core; null for a range with no character (empty, or only newlines). */
    fun cellsOf(range: TextRange): Pair<TextCell, TextCell>? = viewport.cellsFor(text.clamp(range))

    /** The cells [range] covers as pixel rectangles, one per row; an empty range is the one cell it sits in. */
    fun rectangles(range: TextRange): List<PixelRect> {
        val (start, end) = text.clamp(range)
        val first = viewport.lineOf(start)
        val last = viewport.lineOf(maxOf(start, end - 1))
        return (first..last).map { line ->
            val bounds = viewport.lineRange(line) ?: TextRange(start, start)
            val cells = viewport.cellsOf(line, TextRange(maxOf(start, bounds.start), minOf(end, bounds.end)))
            geometry.box(cells.row, cells.col, cells.cols)
        }
    }

    /** The character under a point in the surface's pixels, the nearest cell for one outside; an empty range at a line's end past its text. */
    fun rangeAt(
        x: Double,
        y: Double,
    ): TextRange {
        if (geometry.cellWidth <= 0 || geometry.cellHeight <= 0) return TextRange(text.length, text.length)
        val row = floor((y - geometry.y) / geometry.cellHeight).coerceIn(0.0, (viewport.lineCount - 1).toDouble()).toInt()
        val col = floor((x - geometry.x) / geometry.cellWidth).coerceIn(0.0, Int.MAX_VALUE.toDouble()).toInt()
        return viewport.rangeAt(row, col)
    }

    companion object {
        /**
         * The pane as [frame] shows it, with [viewport] read at the same moment. The styles are copied
         * out because the frame's cells change with the next update.
         */
        fun capture(
            frame: Frame,
            viewport: ViewportText,
            geometry: CellGeometry,
            look: TextLook? = null,
        ): TextSnapshot {
            val styles =
                List(frame.rows * frame.cols) {
                    frame.style(frame.cell(it / frame.cols, it % frame.cols).style) ?: Style.DEFAULT
                }
            return TextSnapshot(viewport, geometry, frame.cursor, frame.cols, styles, look)
        }
    }
}
