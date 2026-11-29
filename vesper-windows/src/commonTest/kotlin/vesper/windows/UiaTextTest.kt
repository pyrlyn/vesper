package vesper.windows

import vesper.term.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MARKS = "aéb"
private const val WORDS = "one two three"

class UiaTextTest {
    private fun expand(
        text: String,
        start: Int,
        end: Int,
        unit: TextUnit,
    ) = UiaText(text).expand(TextRange(start, end), unit)

    @Test
    fun expandingTakesTheEnclosingUnits() {
        assertEquals(TextRange(1, 3), expand(MARKS, 1, 1, TextUnit.Character))
        assertEquals(TextRange(1, 3), expand(MARKS, 2, 2, TextUnit.Character), "inside a cluster")
        assertEquals(TextRange(1, 3), expand(MARKS, 1, 2, TextUnit.Character))
        assertEquals(TextRange(3, 4), expand(MARKS, 4, 4, TextUnit.Character), "the caret after the text")
        assertEquals(TextRange(1, 3), expand(MARKS, 1, 3, TextUnit.Character), "already whole")
        val prose = "foo  bar, baz\nqux"
        assertEquals(TextRange(5, 8), expand(prose, 6, 6, TextUnit.Word))
        assertEquals(TextRange(0, 5), expand(prose, 0, 0, TextUnit.Word), "the blanks after a word are part of it")
        assertEquals(TextRange(8, 10), expand(prose, 9, 9, TextUnit.Word), "punctuation is a word of its own")
        assertEquals(TextRange(13, 14), expand(prose, 13, 13, TextUnit.Word), "so is a newline")
        assertEquals(TextRange(0, 8), expand(prose, 1, 6, TextUnit.Word))
        assertEquals(TextRange(14, 17), expand(prose, 17, 17, TextUnit.Word))
        assertEquals(TextRange(0, 3), expand("ab\ncd", 1, 1, TextUnit.Line))
        assertEquals(TextRange(3, 5), expand("ab\ncd", 3, 3, TextUnit.Paragraph))
        assertEquals(TextRange(0, 5), expand("ab\ncd", 1, 4, TextUnit.Line))
        for (whole in listOf(TextUnit.Document, TextUnit.Page, TextUnit.Format)) {
            assertEquals(TextRange(0, 5), expand("ab\ncd", 2, 2, whole), "$whole")
        }
        assertEquals(TextRange(0, 0), expand("", 0, 0, TextUnit.Word))
        assertEquals(TextRange(0, 0), expand("", 5, 9, TextUnit.Line))
    }

    @Test
    fun wordsBreakWhereAScreenReaderWouldPause() {
        fun words(text: String): List<Int> {
            val screen = UiaText(text)
            val found = mutableListOf(0)
            var word = screen.expand(TextRange(0, 0), TextUnit.Word)
            while (word.end < screen.length) {
                found += word.end
                word = screen.expand(TextRange(word.end, word.end), TextUnit.Word)
            }
            found += screen.length
            return found.distinct()
        }
        assertEquals(listOf(0, 1, 2, 3), words("a.b"))
        assertEquals(listOf(0, 8), words("foo_bar1"))
        assertEquals(listOf(0, 1, 2, 3), words("x=1"))
        assertEquals(listOf(0, 2, 6), words("--flag"))
        assertEquals(listOf(0, 2, 4), words("  ab"))
        assertEquals(listOf(0, 1, 2, 4, 6), words("日本語 ok"))
        assertEquals(listOf(0, 1, 2, 3, 4, 5), words("ターミナル"))
        assertEquals(listOf(0, 1, 2, 3, 4), words("a\n\nb"))
        assertEquals(listOf(0, 3), words("é́e"), "marks stay with their letter")
        assertEquals(listOf(0, 2, 3), words("𠀀a"), "an ideograph past the BMP")
    }

    @Test
    fun aLoneSurrogateIsAUnitNotACrash() {
        val text = UiaText("\uD800x")
        assertEquals(TextRange(0, 1), text.expand(TextRange(0, 0), TextUnit.Word))
        assertEquals(TextRange(1, 2), text.move(TextRange(0, 0), TextUnit.Word, 1).range)
        assertEquals(TextRange(0, 1), text.expand(TextRange(0, 0), TextUnit.Character))
    }

    @Test
    fun movingGoesWholeUnitsAndSaysHowFarItGot() {
        val text = UiaText(WORDS)

        fun move(
            start: Int,
            end: Int,
            count: Int,
        ) = text.move(TextRange(start, end), TextUnit.Word, count)
        assertEquals(Moved(TextRange(4, 8), 1), move(0, 0, 1))
        assertEquals(Moved(TextRange(8, 13), 2), move(0, 0, 5), "stops at the last word")
        assertEquals(Moved(TextRange(4, 8), -1), move(9, 9, -1))
        assertEquals(Moved(TextRange(0, 4), -2), move(9, 9, -9))
        assertEquals(Moved(TextRange(8, 13), 0), move(9, 9, 0), "normalised, not moved")
        assertEquals(Moved(TextRange(8, 13), 0), move(8, 13, 1))
        assertEquals(Moved(TextRange(4, 8), 1), move(0, 13, 1), "a long range moves from its start, as one unit")
        assertEquals(Moved(TextRange(4, 8), -1), move(13, 13, -1))
    }

    @Test
    fun movingByLineCharacterAndDocument() {
        val lines = UiaText("a\nb\nc")
        assertEquals(Moved(TextRange(4, 5), 2), lines.move(TextRange(0, 0), TextUnit.Line, 2))
        assertEquals(Moved(TextRange(0, 2), -2), lines.move(TextRange(4, 5), TextUnit.Paragraph, -9))
        assertEquals(Moved(TextRange(3, 4), 2), UiaText(MARKS).move(TextRange(0, 0), TextUnit.Character, 2))
        assertEquals(Moved(TextRange(0, 5), 0), UiaText("hello").move(TextRange(2, 2), TextUnit.Document, 3))
        assertEquals(Moved(TextRange(0, 0), 0), UiaText("").move(TextRange(0, 0), TextUnit.Character, 4))
        assertEquals(Moved(TextRange(4, 5), 4), lines.move(TextRange(0, 0), TextUnit.Character, Int.MAX_VALUE))
        assertEquals(Moved(TextRange(0, 1), -4), lines.move(TextRange(4, 5), TextUnit.Character, Int.MIN_VALUE))
    }

    @Test
    fun endpointsMoveAlone() {
        val text = UiaText(WORDS)

        fun move(
            start: Int,
            end: Int,
            endpoint: TextEndpoint,
            count: Int,
        ) = text.moveEndpoint(TextRange(start, end), endpoint, TextUnit.Word, count)
        assertEquals(Moved(TextRange(0, 8), 1), move(0, 4, TextEndpoint.End, 1))
        assertEquals(Moved(TextRange(4, 4), 1), move(0, 4, TextEndpoint.Start, 1))
        assertEquals(Moved(TextRange(8, 8), 2), move(0, 4, TextEndpoint.Start, 2), "the end is dragged along")
        assertEquals(Moved(TextRange(0, 0), -2), move(4, 8, TextEndpoint.End, -2), "and the start")
        assertEquals(Moved(TextRange(4, 8), -1), move(5, 8, TextEndpoint.Start, -1), "from inside a word back to its start")
        assertEquals(Moved(TextRange(4, 13), 1), move(4, 8, TextEndpoint.End, 100))
        assertEquals(Moved(TextRange(0, 4), 0), move(0, 4, TextEndpoint.Start, -5))
        assertEquals(Moved(TextRange(2, 6), 0), move(2, 6, TextEndpoint.End, 0))
        assertEquals(Moved(TextRange(6, 8), 1), move(6, 6, TextEndpoint.End, 1), "an empty range grows")
    }

    @Test
    fun endpointsMoveByCharacterOverClusters() {
        val text = UiaText(MARKS)
        assertEquals(Moved(TextRange(0, 3), 1), text.moveEndpoint(TextRange(0, 1), TextEndpoint.End, TextUnit.Character, 1))
        assertEquals(Moved(TextRange(1, 4), -1), text.moveEndpoint(TextRange(3, 4), TextEndpoint.Start, TextUnit.Character, -1))
        assertEquals(Moved(TextRange(3, 3), 1), UiaText("abc").moveEndpoint(TextRange(2, 2), TextEndpoint.Start, TextUnit.Document, 3))
    }

    @Test
    fun aRangeOutsideTheTextIsClamped() {
        val text = UiaText("abc")
        assertEquals(TextRange(0, 3), text.expand(TextRange(-9, 99), TextUnit.Line))
        assertEquals(TextRange(1, 2), text.expand(TextRange(1, 1), TextUnit.Character))
        assertEquals(TextRange(2, 3), text.expand(TextRange(99, 99), TextUnit.Character))
        assertEquals(Moved(TextRange(3, 3), 0), text.moveEndpoint(TextRange(9, 2), TextEndpoint.End, TextUnit.Document, 1))
        assertEquals("bc", text.textOf(TextRange(1, 99)))
        assertEquals("b", text.textOf(TextRange(1, 99), maxLength = 1))
        assertEquals("", text.textOf(TextRange(2, 1)))
    }

    @Test
    fun theValuesAreUiAutomations() {
        assertEquals((0..6).toList(), TextUnit.entries.map { it.id })
        assertEquals(TextUnit.Paragraph, TextUnit.of(4))
        assertNull(TextUnit.of(42))
        assertNull(TextUnit.of(-1))
        assertEquals(listOf(0, 1), TextEndpoint.entries.map { it.id })
        assertNull(TextEndpoint.of(2))
    }

    @Test
    fun endpointsCompareAndDragEachOther() {
        val range = TextRange(2, 6)
        val other = TextRange(4, 9)
        assertTrue(range.compareEndpoints(TextEndpoint.Start, other, TextEndpoint.Start) < 0)
        assertTrue(range.compareEndpoints(TextEndpoint.End, other, TextEndpoint.Start) > 0)
        assertEquals(0, range.compareEndpoints(TextEndpoint.End, TextRange(6, 6), TextEndpoint.Start))
        assertEquals(TextRange(4, 6), range.withEndpoint(TextEndpoint.Start, other.at(TextEndpoint.Start)))
        assertEquals(
            TextRange(9, 9),
            range.withEndpoint(TextEndpoint.Start, other.at(TextEndpoint.End)),
            "the end follows a start that passes it",
        )
        assertEquals(TextRange(1, 1), range.withEndpoint(TextEndpoint.End, 1), "and the start an end that passes it")
        assertEquals(TextRange(2, 9), range.withEndpoint(TextEndpoint.End, 9))
    }

    @Test
    fun textIsFoundForwardBackwardAndInsideARange() {
        val text = UiaText("one two one TWO")
        val all = text.document
        assertEquals(TextRange(0, 3), text.find(all, "one", backward = false, ignoreCase = false))
        assertEquals(TextRange(8, 11), text.find(all, "one", backward = true, ignoreCase = false))
        assertEquals(TextRange(8, 11), text.find(TextRange(1, 15), "one", backward = false, ignoreCase = false))
        assertEquals(TextRange(4, 7), text.find(all, "TWO", backward = false, ignoreCase = true))
        assertEquals(TextRange(12, 15), text.find(all, "TWO", backward = false, ignoreCase = false))
        assertEquals(TextRange(12, 15), text.find(all, "two", backward = true, ignoreCase = true))
        assertNull(text.find(all, "three", backward = false, ignoreCase = true))
        assertNull(text.find(TextRange(0, 2), "one", backward = false, ignoreCase = false), "a match must lie inside the range")
        assertNull(text.find(TextRange(0, 2), "one", backward = true, ignoreCase = false))
        assertNull(text.find(all, "", backward = false, ignoreCase = false))
        assertNull(UiaText("").find(TextRange(0, 0), "a", backward = true, ignoreCase = false))
    }

    @Test
    fun changesAreTheLinesThatDiffer() {
        assertNull(TextChange.between("a\nb\nc", "a\nb\nc"))
        assertEquals(TextChange(1, 1), TextChange.between("a\nb\nc", "a\nX\nc"))
        assertEquals(TextChange(2, 2), TextChange.between("a\nb", "a\nb\nc"), "a line added")
        assertEquals(TextChange(1, 1), TextChange.between("a\nb\nc", "a\nc"), "a line removed")
        assertEquals(TextChange(0, 2), TextChange.between("a\nb\nc", "x\ny\nz"))
        assertEquals(TextChange(1, 2), TextChange.between("a\nb\nc\nd", "a\nB\nC\nd"))
        assertEquals(TextChange(0, 0), TextChange.between("a\nb", "a"))
        assertEquals(TextChange(0, 0), TextChange.between("a", ""))
        assertEquals(TextChange(0, 0), TextChange.between("", "a"))
        assertEquals(TextChange(0, 2), TextChange.between(null, "a\nb\nc"), "without a previous text every line changed")
    }

    @Test
    fun nothingIsReadWhileNobodyListens() {
        val tracker = TextChangeTracker()
        var reads = 0

        fun read(text: String): () -> String =
            {
                reads++
                text
            }
        assertNull(tracker.observe(false, read("a")))
        assertEquals(0, reads)
        assertEquals(TextChange(0, 0), tracker.observe(true, read("a")), "the client has seen nothing yet")
        assertNull(tracker.observe(true, read("a")), "a redraw of the same text is not news")
        assertEquals(TextChange(1, 1), tracker.observe(true, read("a\nb")))
        assertEquals(3, reads)
        assertNull(tracker.observe(false, read("never")))
        assertEquals(TextChange(0, 1), tracker.observe(true, read("a\nb")), "listening again starts over")
        assertEquals(4, reads)
    }

    @Test
    fun aSelectionMoveIsNewsOnlyToAListenerThatHasSeenTheOldOne() {
        val tracker = SelectionTracker()
        assertFalse(tracker.observe(false) { error("read while nobody listens") })
        assertFalse(tracker.observe(true) { TextRange(0, 0) }, "the first look is the baseline")
        assertFalse(tracker.observe(true) { TextRange(0, 0) })
        assertTrue(tracker.observe(true) { TextRange(2, 5) })
        assertFalse(tracker.observe(false) { TextRange(2, 5) })
        assertFalse(tracker.observe(true) { TextRange(3, 3) }, "listening again starts from a new baseline")
    }
}
