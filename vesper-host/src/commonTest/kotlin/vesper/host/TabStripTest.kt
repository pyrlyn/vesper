package vesper.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TabStripTest {
    private fun TabStrip.text() = frame.row(0)?.text.orEmpty()

    @Test
    fun labelsSitSideBySideAndThePointerFindsTheirTabs() {
        val strip = TabStrip()
        strip.show(listOf("one", "two"), selected = 1, cols = 40)
        assertTrue(strip.text().startsWith(" one   two "), strip.text())
        assertEquals(0, strip.tabAt(0))
        assertEquals(0, strip.tabAt(4))
        assertNull(strip.tabAt(5), "the gap between labels")
        assertEquals(1, strip.tabAt(6))
        assertEquals(1, strip.tabAt(10))
        assertNull(strip.tabAt(11))
    }

    @Test
    fun theSelectedTabIsDrawnInAnotherStyle() {
        val strip = TabStrip()
        strip.show(listOf("one", "two"), selected = 0, cols = 40)
        val one = style(strip, "one")
        val two = style(strip, "two")
        assertNotEquals(one, two)
        strip.show(listOf("one", "two"), selected = 1, cols = 40)
        assertEquals(two, style(strip, "one"), "the unselected style moved to the first tab")
        assertEquals(one, style(strip, "two"))
    }

    @Test
    fun aLongTitleIsCutSoTheOthersStillShow() {
        val strip = TabStrip()
        strip.show(listOf("x".repeat(100), "two"), selected = 0, cols = 80)
        assertTrue(strip.text().contains("…"), strip.text())
        assertTrue(strip.text().contains(" two "), strip.text())
        assertEquals(1, strip.tabAt(strip.text().indexOf("two")))
    }

    @Test
    fun controlCharactersOfATitleDoNotReachTheTerminal() {
        val strip = TabStrip()
        // An escape would clear the row and a newline would move the cursor off it.
        strip.show(listOf("a\u001b[2Jb\nc", "two"), selected = 0, cols = 40)
        assertTrue(strip.text().startsWith(" a[2Jbc   two "), strip.text())
    }

    @Test
    fun wideCharactersCountTheirCells() {
        val strip = TabStrip()
        strip.show(listOf("中文", "two"), selected = 0, cols = 40)
        // A space, two cells each for the two characters, a space, the gap.
        assertEquals(0, strip.tabAt(5))
        assertNull(strip.tabAt(6))
        assertEquals(1, strip.tabAt(7))
    }

    private fun style(
        strip: TabStrip,
        text: String,
    ): Int {
        val row = assertNotNull(strip.frame.row(0))
        return row.runs.first { row.runText(it).contains(text) }.style
    }
}
