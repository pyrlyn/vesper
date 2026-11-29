package vesper.windows

import vesper.host.Palette
import vesper.term.Frame
import vesper.term.FrameCursor
import vesper.term.FramePreedit
import vesper.term.SelectionKind
import vesper.term.Terminal
import vesper.term.TextCell
import vesper.term.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

private val geometry = CellGeometry(10.0, 20.0, 100.0, 50.0)
private val look = TextLook(Palette(), "Cascadia Mono", 11.5)

private fun terminal(
    output: String,
    cols: Int = 20,
    rows: Int = 4,
): Terminal = Terminal(cols, rows, 0).apply { feed(output.encodeToByteArray()) }

private fun Terminal.snapshot(textLook: TextLook? = look): TextSnapshot {
    val frame = Frame()
    updateFrame(frame)
    return TextSnapshot.capture(frame, viewportText(), geometry, textLook)
}

// 4 columns: "世" takes two cells; the cursor on "y".
private fun wide(): TextSnapshot = terminal("a世b\r\nxy\u001b[2;2H", cols = 4, rows = 2).snapshot()

class TextSnapshotTest {
    @Test
    fun theCaretIsWhereTheCursorIs() {
        val snapshot = wide()
        assertEquals("a世b\nxy", snapshot.text.text)
        assertEquals(TextRange(5, 5), snapshot.caret, "on y")
        assertEquals(TextRange(0, 6), snapshot.document)
        assertNull(snapshot.selection)
        assertEquals(
            TextRange(5, 5),
            TextSnapshot(terminal("ab\r\ncd", rows = 2).viewportText(), geometry, FrameCursor(5, 9)).caret,
            "past the text: its last line's end",
        )
    }

    @Test
    fun rectanglesAreInPixelsFromThePanesOrigin() {
        val snapshot = wide()
        assertEquals(
            listOf(PixelRect(110.0, 50.0, 20.0, 20.0)),
            snapshot.rectangles(TextRange(1, 2)),
            "世 starts at column 1 and takes two cells",
        )
        assertEquals(
            listOf(PixelRect(100.0, 50.0, 40.0, 20.0), PixelRect(100.0, 70.0, 20.0, 20.0)),
            snapshot.rectangles(TextRange(0, 6)),
            "one rectangle per row",
        )
        assertEquals(listOf(PixelRect(110.0, 70.0, 10.0, 20.0)), snapshot.rectangles(snapshot.caret), "the caret is one cell")
        assertEquals(listOf(PixelRect(100.0, 50.0, 40.0, 20.0)), snapshot.rectangles(TextRange(0, 4)), "a row's newline stays on it")
    }

    @Test
    fun aPointFindsTheCharacterUnderIt() {
        val snapshot = wide()
        assertEquals(TextRange(0, 1), snapshot.rangeAt(100.0, 50.0), "a")
        assertEquals(TextRange(1, 2), snapshot.rangeAt(115.0, 55.0), "the first cell of 世")
        assertEquals(TextRange(1, 2), snapshot.rangeAt(125.0, 55.0), "its second cell")
        assertEquals(TextRange(2, 3), snapshot.rangeAt(135.0, 55.0), "b")
        assertEquals(TextRange(4, 5), snapshot.rangeAt(105.0, 75.0), "x on the second row")
        assertEquals(TextRange(0, 1), snapshot.rangeAt(-40.0, -40.0), "above and left clamp to the first cell")
        assertEquals(TextRange(6, 6), snapshot.rangeAt(500.0, 75.0), "past the end of the text")
        assertEquals(TextRange(3, 3), snapshot.rangeAt(500.0, 55.0), "past a row's text: its end")
        assertEquals(TextRange(4, 5), snapshot.rangeAt(105.0, 900.0), "below clamps to the last row")
        val flat = TextSnapshot(terminal("ab").viewportText(), CellGeometry(0.0, 0.0, 0.0, 0.0), null)
        assertEquals(TextRange(flat.text.length, flat.text.length), flat.rangeAt(1.0, 1.0), "no cell size, no hit test")
    }

    @Test
    fun aRealTerminalIsCapturedWithItsCellsAndCursor() {
        val term = terminal("hi 世界\r\nx")
        val snapshot = term.snapshot()
        term.feed("\r\nmore".encodeToByteArray())
        assertEquals("hi 世界\nx\n\n", snapshot.text.text, "later output does not change it")
        assertEquals(TextRange(7, 7), snapshot.caret)
        assertEquals(listOf(PixelRect(130.0, 50.0, 40.0, 20.0)), snapshot.rectangles(TextRange(3, 5)))
        assertEquals(TextRange(4, 5), snapshot.rangeAt(165.0, 55.0), "the second cell of 界")
        assertEquals(TextRange(3, 4), snapshot.rangeAt(131.0, 55.0))
    }

    @Test
    fun theSelectionIsOneRangeAndARangeSelectsItsCells() {
        val term = terminal("ab世d\r\nxy\r\nz")
        term.selectStart(SelectionKind.Cell, term.viewportPoint(0, 3))
        term.selectExtend(term.viewportPoint(1, 7))
        val snapshot = term.snapshot()
        assertEquals(TextRange(2, 7), snapshot.selection)
        assertEquals(
            TextCell(0, 2, 2) to TextCell(1, 1, 1),
            snapshot.cellsOf(TextRange(2, 7)),
            "a wide character's cells, the newline skipped",
        )
        assertNull(snapshot.cellsOf(TextRange(4, 5)), "only a newline")
        assertNull(snapshot.cellsOf(TextRange(3, 3)))
    }

    @Test
    fun theCandidateWindowGoesUnderTheComposition() {
        assertEquals(PixelRect(120.0, 90.0, 30.0, 20.0), geometry.compositionBox(FramePreedit(2, 2, 3, emptyList()), FrameCursor(0, 0)))
        assertEquals(PixelRect(150.0, 70.0, 10.0, 20.0), geometry.compositionBox(null, FrameCursor(1, 5)), "at the cursor without one")
        assertEquals(PixelRect(100.0, 50.0, 10.0, 20.0), geometry.compositionBox(FramePreedit(1, 1, 0, emptyList()), null))
    }

    @Test
    fun aSnapshotWithoutALookHasNoAttributes() {
        assertNull(terminal("x").snapshot(null).attributes)
        assertIs<TextAttributes>(terminal("x").snapshot().attributes)
    }
}
