package vesper.windows

import vesper.host.PaneViewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Pane 7 on the left, pane 3 on the right of a one-pixel divider, under a 20-pixel strip.
private val elements = paneElements(listOf(PaneViewport(7, 0, 20, 100, 50), PaneViewport(3, 101, 20, 99, 50)), focused = 3)

class PaneElementTest {
    @Test
    fun panesAreNamedByTheirPlaceAndKeepTheirIds() {
        assertEquals(listOf(7, 3), elements.map { it.pane })
        assertEquals(listOf("Terminal, pane 1", "Terminal, pane 2"), elements.map { it.name })
        assertEquals(PixelRect(101.0, 20.0, 99.0, 50.0), elements[1].bounds)
        assertEquals(listOf(false, true), elements.map { it.focused })
    }

    @Test
    fun siblingsFollowReadingOrder() {
        assertEquals(3, elements.sibling(7, 1)?.pane)
        assertEquals(7, elements.sibling(3, -1)?.pane)
        assertNull(elements.sibling(3, 1), "past the last")
        assertNull(elements.sibling(7, -1), "before the first")
        assertNull(elements.sibling(99, 1), "a pane that has gone")
    }

    @Test
    fun aPointFindsItsPane() {
        assertEquals(7, elements.at(0.0, 20.0)?.pane)
        assertEquals(3, elements.at(150.0, 69.0)?.pane)
        assertNull(elements.at(100.5, 30.0), "the divider")
        assertNull(elements.at(50.0, 10.0), "the strip")
        assertNull(elements.at(50.0, 70.0), "the bottom edge")
    }

    @Test
    fun focusIsAnnouncedOncePerPaneWhileTheWindowHasIt() {
        val tracker = PaneFocusTracker()
        assertNull(tracker.observe(false, 3), "the window has no focus")
        assertEquals(3, tracker.observe(true, 3))
        assertNull(tracker.observe(true, 3), "said already")
        assertEquals(7, tracker.observe(true, 7))
        assertNull(tracker.observe(false, 7))
        assertEquals(7, tracker.observe(true, 7), "getting the focus back says it again")
    }
}
