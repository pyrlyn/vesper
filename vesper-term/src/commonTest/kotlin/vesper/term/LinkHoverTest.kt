package vesper.term

import vesper.grid.LinkId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The link under the host's pointer: which link a viewport cell holds, and the one the frame marks
// for an underline while the open modifier is held.

private const val ST = "$ESC\\"

private fun Terminal.link(uri: String) = feed("$ESC]8;;$uri$ST")

private fun Terminal.endLink() = feed("$ESC]8;;$ST")

private fun Terminal.linked(frame: Frame): List<String> {
    assertTrue(updateFrame(frame))
    return (0 until frame.rows).map { r ->
        (0 until frame.cols).joinToString("") { c -> if (frame.cell(r, c).flags and FrameCell.LINK != 0) "L" else "." }
    }
}

class LinkHoverTest {
    @Test
    fun aLinkedCellAnswersItsIdAndHoveringMarksOnlyThatLink() {
        val term = Terminal(8, 2, 0)
        term.feed("a")
        term.link("https://example.com")
        term.feed("bc")
        term.link("https://other.example")
        term.feed("d")
        term.endLink()
        val id = assertNotNull(term.linkAt(0, 1))
        assertEquals(id, term.linkAt(0, 2))
        assertEquals("https://example.com", term.linkUri(id))
        assertNull(term.linkAt(0, 0))
        assertNull(term.linkAt(0, 8), "past the last column")
        assertNull(term.linkAt(2, 1), "below the viewport")
        assertNull(term.linkAt(-1, 1))

        val frame = Frame()
        assertEquals(listOf("........", "........"), term.linked(frame))
        term.hoverLink(id)
        assertEquals(id, term.hoveredLink)
        assertEquals(listOf(".LL.....", "........"), term.linked(frame))
        assertEquals(listOf(0), frame.damage.dirty, "the hover repaints its row")
        term.hoverLink(null)
        assertEquals(listOf("........", "........"), term.linked(frame))
    }

    @Test
    fun anIdNoLiveLinkHasMarksNothing() {
        val term = Terminal(4, 1, 0)
        term.hoverLink(LinkId(7))
        assertNull(term.hoveredLink)
        assertEquals(listOf("...."), term.linked(Frame()))
    }

    @Test
    fun aWrappedLinkIsMarkedOnEveryRowItCovers() {
        val term = Terminal(4, 3, 0)
        term.link("https://example.com/long")
        term.feed("abcdef")
        term.endLink()
        val id = assertNotNull(term.linkAt(1, 1))
        assertEquals(id, term.linkAt(0, 0))
        term.hoverLink(id)
        assertEquals(listOf("LLLL", "LL..", "...."), term.linked(Frame()))
    }

    @Test
    fun aLinkScrolledIntoHistoryIsFoundAndMarkedWhereTheViewportShowsIt() {
        val term = Terminal(6, 2, 10)
        term.link("https://example.com")
        term.feed("ab")
        term.endLink()
        term.feed("\r\n\r\n\r\n")
        val frame = Frame()
        assertNull(term.linkAt(0, 0), "the linked line is in history")
        term.scrollDisplay(2)
        val id = assertNotNull(term.linkAt(0, 0))
        term.hoverLink(id)
        assertEquals(listOf("LL....", "......"), term.linked(frame))
        term.scrollDisplay(-2)
        assertEquals(listOf("......", "......"), term.linked(frame), "the hover stays with the link, off screen now")
        assertEquals(id, term.hoveredLink)
    }

    @Test
    fun aSweepThatFreesTheHoveredIdDropsTheHover() {
        val term = Terminal(10, 2, 0)
        term.link("http://x/0")
        term.feed("a\r")
        val first = assertNotNull(term.linkAt(0, 0))
        term.hoverLink(first)
        // Every later link lands on the same cell, so the hovered one is free to reclaim when the table fills.
        for (i in 1..MAX_LINKS) {
            term.link("http://x/$i")
            term.feed("a\r")
        }
        term.endLink()
        assertNull(term.hoveredLink)
        val frame = Frame()
        assertEquals(listOf("..........", ".........."), term.linked(frame), "a reused id does not mark another link")
        assertEquals("http://x/$MAX_LINKS", term.linkAt(0, 0)?.let(term::linkUri))
    }
}
