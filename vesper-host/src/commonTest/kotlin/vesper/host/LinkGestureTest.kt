package vesper.host

import vesper.grid.LinkId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkGestureTest {
    @Test
    fun onlyNoneAndStillNoneSkipsTellingTheSession() {
        val gesture = LinkGesture()
        assertFalse(gesture.hover(null))
        assertTrue(gesture.hover(LinkId(3)))
        assertEquals(LinkId(3), gesture.hovered)
        assertTrue(gesture.hover(LinkId(3)), "the session may have dropped the id since")
        assertTrue(gesture.hover(null))
        assertNull(gesture.hovered)
        assertFalse(gesture.hover(null))
    }

    @Test
    fun aLinkPressKeepsItsReleaseAndOnlyThatOne() {
        val gesture = LinkGesture()
        assertFalse(gesture.release(), "a release with no link press is the program's or the selection's")
        gesture.press()
        assertTrue(gesture.clicking)
        assertTrue(gesture.release())
        assertFalse(gesture.clicking)
        assertFalse(gesture.release())
    }
}
