package vesper.windows

import vesper.host.Palette
import vesper.term.Frame
import vesper.term.Terminal
import vesper.term.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val palette = Palette()

private fun screen(output: String): TextSnapshot {
    val terminal = Terminal(20, 4, 0).apply { feed(output.encodeToByteArray()) }
    val frame = Frame()
    terminal.updateFrame(frame)
    return TextSnapshot.capture(
        frame,
        terminal.viewportText(),
        CellGeometry(10.0, 20.0, 0.0, 0.0),
        TextLook(palette, "Cascadia Mono", 11.5),
    )
}

private fun TextSnapshot.get(
    start: Int,
    end: Int,
    attribute: Int,
): AttributeResult = attributes!!.get(TextRange(start, end), attribute)

private fun value(value: Any) = AttributeResult.Value(value)

// COLORREF is blue, green, red from the top byte down.
private fun colorRef(rgb: Int): Int = ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or (rgb shr 16 and 0xFF)

class TextAttributesTest {
    @Test
    fun plainTextHasThePanesFontTheDefaultColoursAndNoDecoration() {
        val snapshot = screen("plain")
        assertEquals(value("Cascadia Mono"), snapshot.get(0, 5, AttributeId.FONT_NAME))
        assertEquals(value(11.5), snapshot.get(0, 5, AttributeId.FONT_SIZE))
        assertEquals(value(400), snapshot.get(0, 5, AttributeId.FONT_WEIGHT))
        for (flag in listOf(AttributeId.IS_ITALIC, AttributeId.IS_READ_ONLY, AttributeId.IS_HIDDEN)) {
            assertEquals(value(false), snapshot.get(0, 5, flag), "$flag")
        }
        for (line in listOf(AttributeId.UNDERLINE_STYLE, AttributeId.STRIKETHROUGH_STYLE, AttributeId.OVERLINE_STYLE)) {
            assertEquals(value(0), snapshot.get(0, 5, line), "$line")
        }
        assertEquals(value(colorRef(palette.foreground)), snapshot.get(0, 5, AttributeId.FOREGROUND_COLOR))
        assertEquals(value(colorRef(palette.background)), snapshot.get(0, 5, AttributeId.BACKGROUND_COLOR))
    }

    @Test
    fun coloursAreComColorRefsNotRgb() {
        // 38;2;10;20;30 is r=10 g=20 b=30, so the COLORREF is 0x00 1E 14 0A.
        val snapshot = screen("\u001b[38;2;10;20;30;48;2;1;2;3mab")
        assertEquals(value(0x1E140A), snapshot.get(0, 2, AttributeId.FOREGROUND_COLOR))
        assertEquals(value(0x030201), snapshot.get(0, 2, AttributeId.BACKGROUND_COLOR))
        val reversed = screen("\u001b[7;38;2;10;20;30;48;2;1;2;3mab")
        assertEquals(value(0x030201), reversed.get(0, 2, AttributeId.FOREGROUND_COLOR), "the colours as shown")
    }

    @Test
    fun boldItalicUnderlineStrikeOverlineAndHiddenAreReadFromTheCells() {
        val snapshot = screen("\u001b[1;3;4;9;53mx")
        assertEquals(value(700), snapshot.get(0, 1, AttributeId.FONT_WEIGHT))
        assertEquals(value(true), snapshot.get(0, 1, AttributeId.IS_ITALIC))
        assertEquals(value(1), snapshot.get(0, 1, AttributeId.UNDERLINE_STYLE))
        assertEquals(value(1), snapshot.get(0, 1, AttributeId.STRIKETHROUGH_STYLE))
        assertEquals(value(1), snapshot.get(0, 1, AttributeId.OVERLINE_STYLE))
    }

    @Test
    fun aHiddenCellIsHiddenEvenThoughTheCoreBlanksItsText() {
        val snapshot = screen("a\u001b[8mb\u001b[0mc")
        assertEquals("a c", snapshot.text.text.trimEnd('\n'), "the core reads a hidden cell as a space")
        assertEquals(value(false), snapshot.get(0, 1, AttributeId.IS_HIDDEN))
        assertEquals(value(true), snapshot.get(1, 2, AttributeId.IS_HIDDEN))
        assertEquals(AttributeResult.Mixed, snapshot.get(0, 3, AttributeId.IS_HIDDEN))
    }

    @Test
    fun everyUnderlineKindHasItsLineStyle() {
        // UIA TextDecorationLineStyle: single 1, double 3, dot 4, dash 5, wavy 8.
        for ((sgr, style) in listOf("4" to 1, "21" to 3, "4:2" to 3, "4:3" to 8, "4:4" to 4, "4:5" to 5)) {
            assertEquals(value(style), screen("\u001b[${sgr}mx").get(0, 1, AttributeId.UNDERLINE_STYLE), sgr)
        }
    }

    @Test
    fun aRangeWhoseCellsDifferIsMixedAndTheCellsAloneAreNot() {
        val snapshot = screen("plain \u001b[1mbold\u001b[0m end")
        assertEquals(value(400), snapshot.get(0, 6, AttributeId.FONT_WEIGHT))
        assertEquals(value(700), snapshot.get(6, 10, AttributeId.FONT_WEIGHT))
        assertEquals(AttributeResult.Mixed, snapshot.get(0, 10, AttributeId.FONT_WEIGHT))
        assertEquals(AttributeResult.Mixed, snapshot.get(5, 7, AttributeId.FONT_WEIGHT), "one cell either side")
        assertEquals(value("Cascadia Mono"), snapshot.get(0, 14, AttributeId.FONT_NAME))
        assertEquals(value(false), snapshot.get(0, 14, AttributeId.IS_ITALIC))
    }

    @Test
    fun mixedIsPerAttributeSoABoldRunOfOneColourIsStillOneColour() {
        val snapshot = screen("\u001b[38;2;9;9;9mab\u001b[1mcd")
        assertEquals(value(0x090909), snapshot.get(0, 4, AttributeId.FOREGROUND_COLOR))
        assertEquals(AttributeResult.Mixed, snapshot.get(0, 4, AttributeId.FONT_WEIGHT))
    }

    @Test
    fun aRangeAcrossRowsReadsEveryRow() {
        val snapshot = screen("ab\r\n\u001b[3mcd")
        assertEquals("ab\ncd\n\n", snapshot.text.text)
        assertEquals(value(false), snapshot.get(0, 2, AttributeId.IS_ITALIC))
        assertEquals(value(true), snapshot.get(3, 5, AttributeId.IS_ITALIC))
        assertEquals(AttributeResult.Mixed, snapshot.get(0, 5, AttributeId.IS_ITALIC))
        assertEquals(value(false), snapshot.get(0, 3, AttributeId.IS_ITALIC), "the newline belongs to the row before it")
    }

    @Test
    fun aWideCharacterTakesItsOwnCellsStyle() {
        val snapshot = screen("a\u001b[1m世\u001b[0mb")
        assertEquals(value(700), snapshot.get(1, 2, AttributeId.FONT_WEIGHT))
        assertEquals(value(400), snapshot.get(2, 3, AttributeId.FONT_WEIGHT))
        assertEquals(AttributeResult.Mixed, snapshot.get(0, 3, AttributeId.FONT_WEIGHT))
    }

    @Test
    fun anEmptyRangeReadsTheCharacterItSitsOn() {
        val snapshot = screen("a\u001b[1mbc")
        assertEquals(value(400), snapshot.get(0, 0, AttributeId.FONT_WEIGHT))
        assertEquals(value(700), snapshot.get(1, 1, AttributeId.FONT_WEIGHT))
        assertEquals(value(700), snapshot.get(3, 3, AttributeId.FONT_WEIGHT), "past the row's last character it is that character")
        assertEquals(value(400), snapshot.get(99, 99, AttributeId.FONT_WEIGHT), "past the text it is the last row, which is blank")
    }

    @Test
    fun aBlankRowAnswersTheDefaultStyle() {
        val snapshot = screen("\u001b[1mx\r\n")
        assertEquals(value(400), snapshot.get(2, 2, AttributeId.FONT_WEIGHT))
        assertEquals(value("Cascadia Mono"), snapshot.get(2, 2, AttributeId.FONT_NAME))
    }

    @Test
    fun attributesTheTerminalDoesNotReportAreUnsupported() {
        val snapshot = screen("x")
        for (id in listOf(40000, 40002, 40009, 40029, 40025, 99999, 0)) {
            assertEquals(AttributeResult.Unsupported, snapshot.get(0, 1, id), "$id")
        }
    }

    @Test
    fun findReturnsTheFirstRunOfTheValueCutToTheRange() {
        // "ab" plain, "cd" bold, "ef" plain, "gh" bold.
        val attributes = screen("ab\u001b[1mcd\u001b[0mef\u001b[1mgh").attributes!!
        val all = TextRange(0, 8)
        assertEquals(TextRange(2, 4), attributes.find(all, AttributeId.FONT_WEIGHT, 700, backward = false))
        assertEquals(TextRange(6, 8), attributes.find(all, AttributeId.FONT_WEIGHT, 700, backward = true))
        assertEquals(TextRange(0, 2), attributes.find(all, AttributeId.FONT_WEIGHT, 400, backward = false))
        assertEquals(
            TextRange(4, 6),
            attributes.find(TextRange(3, 8), AttributeId.FONT_WEIGHT, 400, backward = false),
            "a run before the range is cut at its start",
        )
        assertEquals(TextRange(3, 4), attributes.find(TextRange(3, 5), AttributeId.FONT_WEIGHT, 700, backward = false))
    }

    @Test
    fun findMatchesNumbersWhateverTypeTheClientBoxed() {
        val attributes = screen("a\u001b[38;2;10;20;30mb").attributes!!
        val all = TextRange(0, 2)
        assertEquals(TextRange(1, 2), attributes.find(all, AttributeId.FOREGROUND_COLOR, 0x1E140A, false))
        assertEquals(TextRange(1, 2), attributes.find(all, AttributeId.FOREGROUND_COLOR, 0x1E140AL, false))
        assertEquals(TextRange(1, 2), attributes.find(all, AttributeId.FOREGROUND_COLOR, 0x1E140A.toDouble(), false))
        assertEquals(TextRange(0, 2), attributes.find(all, AttributeId.FONT_NAME, "Cascadia Mono", false))
        assertNull(attributes.find(all, AttributeId.FONT_NAME, 12, false), "a string attribute never equals a number")
        assertNull(attributes.find(all, AttributeId.IS_ITALIC, "yes", false))
    }

    @Test
    fun findReturnsNullForNothingAnEmptyRangeAndAnUnsupportedAttribute() {
        val attributes = screen("abc").attributes!!
        assertNull(attributes.find(TextRange(0, 3), AttributeId.IS_ITALIC, true, false))
        assertNull(attributes.find(TextRange(1, 1), AttributeId.IS_ITALIC, false, false))
        assertNull(attributes.find(TextRange(0, 3), 40000, 1, false))
    }

    @Test
    fun aRunContinuesAcrossTheNewlineBetweenRows() {
        val snapshot = screen("\u001b[3mab\r\ncd\u001b[0m\r\nef")
        assertEquals(TextRange(0, 5), snapshot.attributes!!.find(snapshot.document, AttributeId.IS_ITALIC, true, false))
    }
}
