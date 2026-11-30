package vesper.windows

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveResizeTest {
    @Test
    fun onlyABorderDragHoldsTheOutput() {
        val resize = LiveResize()
        // A move: in and out of the loop without sizing.
        resize.enter()
        assertFalse(resize.exit())

        resize.enter()
        assertTrue(resize.sizing())
        assertFalse(resize.sizing())
        assertTrue(resize.held)
        assertTrue(resize.exit())
        assertFalse(resize.held)

        // Sizing outside the loop (a program's own SetWindowPos) is applied at once.
        assertFalse(resize.sizing())
    }
}
