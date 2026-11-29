package vesper.windows

import vesper.term.PreeditClause
import vesper.term.PreeditKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompositionTest {
    @Test
    fun theTrackerKnowsWhenATextIsReadyToRead() {
        val tracker = CompositionTracker()
        assertFalse(tracker.active)
        assertFalse(tracker.ended(), "an end with no start is ignored")
        assertFalse(tracker.pending)

        tracker.started()
        tracker.started()
        assertTrue(tracker.active)
        assertFalse(tracker.onlyOne, "two are open")
        assertFalse(tracker.ended(), "one is still open")
        assertTrue(tracker.onlyOne)
        assertFalse(tracker.pending)

        assertTrue(tracker.ended())
        assertFalse(tracker.active)
        assertTrue(tracker.pending, "a key now must read the text first")

        tracker.read()
        assertFalse(tracker.pending)

        tracker.started()
        tracker.reset()
        assertFalse(tracker.active)
    }

    @Test
    fun onlyTextBeforeTheFirstCompositionIsFinished() {
        val split = CompositionSplit.of(listOf("今日" to false, "は" to true, "!" to false, "よ" to true), caret = 5)

        assertEquals("今日", split.finished)
        assertEquals("は!よ", split.active, "a run between two compositions is not final")
        assertEquals(3, split.caret, "counted from the start of the active text")
    }

    @Test
    fun theCaretStaysInsideTheActiveText() {
        assertEquals(0, CompositionSplit.of(listOf("ab" to false, "cd" to true), 0).caret, "before the active text")
        assertEquals(2, CompositionSplit.of(listOf("ab" to false, "cd" to true), 9).caret, "past its end")
    }

    @Test
    fun nothingComposingMeansAllTextIsFinished() {
        assertEquals(CompositionSplit("abc", "", 0), CompositionSplit.of(listOf("ab" to false, "c" to false), 3))
        assertEquals(CompositionSplit("", "", 0), CompositionSplit.of(emptyList(), 0))
    }

    @Test
    fun clausesAreCountedFromTheActiveTextAndKeepTheirKind() {
        val split = CompositionSplit.of(listOf("ok" to false, "かんじ" to true), 5)

        assertEquals(
            listOf(PreeditClause(0, 1, PreeditKind.Target), PreeditClause(1, 3, PreeditKind.Converted)),
            split.clauses(listOf(Triple(3, 9, 2), Triple(0, 3, 1), Triple(5, 5, 0))),
            "sorted, shifted past the finished text, cut to the active text, empty ones dropped",
        )
        assertEquals(PreeditKind.Target, CompositionSplit.kindOf(3))
        assertEquals(PreeditKind.Converted, CompositionSplit.kindOf(5))
        assertEquals(PreeditKind.Input, CompositionSplit.kindOf(0), "typed text")
        assertEquals(PreeditKind.Input, CompositionSplit.kindOf(4), "an input error")
        assertEquals(PreeditKind.Input, CompositionSplit.kindOf(-1), "TF_ATTR_OTHER")
    }
}
