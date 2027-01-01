package vesper.host

import vesper.term.Event
import vesper.term.Terminal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

private const val ESC = "\u001B"
private const val BEL = "\u0007"

private fun body(text: String): String? = Event.Notification("t", text).notice(null)?.body

private fun title(
    title: String,
    windowTitle: String? = null,
): String? = Event.Notification(title, "b").notice(windowTitle)?.title

private fun PaneNotices.take(
    body: String,
    active: Boolean = false,
): String? = take(Event.Notification("", body), active, "sh")?.body

class NotificationsTest {
    @Test
    fun controlCharactersBecomeSpacesOrVanish() {
        assertEquals("a b c", body("a\tb\r\nc"))
        assertEquals("ab", body("a\u0007\u001B\u009Bb"))
        assertEquals("x", body("  x \n\n"), "trimmed")
        assertEquals("a\u00A0", body("a\u00A0"), "a no-break space is text")
    }

    @Test
    fun invisibleFormattingIsDroppedButJoinersStay() {
        assertEquals("exe.txt", body(0x202E.toChar() + "exe.txt"), "a right-to-left override")
        val family = "👨\u200D👩\u200D👧"
        assertEquals(family, body(family))
        // U+E0041, a tag "A": a way to carry text no reader sees.
        assertEquals("ab", body("a\uDB40\uDC41b"))
        assertEquals("ab", body("a\uFFFEb\uFFFF"), "what XML forbids")
        assertEquals("ab", body("a\uD83Db"), "half a surrogate pair")
        assertEquals("</text><b>&amp;\"'", body("</text><b>&amp;\"'"), "markup is text")
    }

    @Test
    fun longTextIsCutToWholeCharactersWithAnEllipsis() {
        assertEquals("x".repeat(64), title("x".repeat(64)), "exactly the limit stays whole")
        assertEquals("x".repeat(63) + "…", title("x".repeat(65)))
        assertEquals("x".repeat(240), body("x".repeat(240)))
        assertEquals("x".repeat(239) + "…", body("x".repeat(1000)))
        // A surrogate pair, a CJK character, a combining mark and a joined emoji each count once.
        for (cluster in listOf("😀", "世", "e\u0301", "👨\u200D👩\u200D👧", "🇫🇷")) {
            assertEquals(cluster.repeat(64), title(cluster.repeat(64)))
            assertEquals(cluster.repeat(63) + "…", title(cluster.repeat(65)))
        }
    }

    @Test
    fun anEmptyBodyShowsNothing() {
        assertNull(body(""))
        assertNull(body(" \n\u0007 "))
    }

    @Test
    fun theTitleFallsBackToTheWindowThenTheApp() {
        assertEquals("Build", title("Build", "vim"))
        assertEquals("vim", title("", "vim"))
        assertEquals("vim", title(" \n", " vim\n"))
        assertEquals("Vesper", title(""))
        assertEquals("Vesper", title("", "\u0007 "), "a window title of nothing printable")
    }

    @Test
    fun aPaneShowsABurstThenOneEveryFiveSeconds() {
        val time = TestTimeSource()
        val notices = PaneNotices(time)
        assertEquals(listOf("0", "1", "2", null, null), List(5) { notices.take("$it") })
        time += 4_999.milliseconds
        assertNull(notices.take("early"))
        time += 1.milliseconds
        assertEquals("due", notices.take("due"))
        assertNull(notices.take("spent"))
        time += 10.minutes
        assertEquals(3, List(10) { notices.take("$it") }.count { it != null }, "no more than the burst is saved up")
    }

    @Test
    fun panesAreLimitedApart() {
        val time = TestTimeSource()
        val flooding = PaneNotices(time)
        repeat(10) { flooding.take("$it") }
        assertEquals("quiet", PaneNotices(time).take("quiet"))
    }

    @Test
    fun whatNobodyWouldSeeCostsNothing() {
        val notices = PaneNotices(TestTimeSource())
        repeat(10) { assertNull(notices.take("hidden", active = true)) }
        repeat(10) { assertNull(notices.take("")) }
        assertEquals(listOf("0", "1", "2", null), List(4) { notices.take("$it") })
    }

    @Test
    fun aTerminalsOscSequencesBecomeNotices() {
        val terminal = Terminal(20, 3, 0)
        terminal.feed("$ESC]9;build finished$BEL$ESC]777;notify;Build;all green; \u202E世界$BEL".encodeToByteArray())
        val notices = PaneNotices(TestTimeSource())
        val shown =
            generateSequence { terminal.pollEvent() }
                .filterIsInstance<Event.Notification>()
                .mapNotNull { notices.take(it, windowActive = false, windowTitle = "sh") }
                .toList()
        assertEquals(listOf(Notice("sh", "build finished"), Notice("Build", "all green; 世界")), shown)
    }
}
