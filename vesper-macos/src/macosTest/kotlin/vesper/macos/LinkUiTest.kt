package vesper.macos

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.convert
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSEvent
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSEventTypeFlagsChanged
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseDragged
import platform.AppKit.NSEventTypeLeftMouseUp
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSMenuItem
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.Foundation.NSFileManager
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.posix.chmod
import platform.posix.getpid
import vesper.host.Cells
import vesper.host.LinkTarget
import vesper.host.PADDING
import vesper.host.viewSize
import vesper.term.FrameCell
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val COLS = 12
private const val ROWS = 2
private val CMD = NSEventModifierFlagCommand
private const val KEY_COMMAND: UShort = 55u

// Row 0 reads "abc de f": "bc" links a web page, "de" a javascript: URI no click may open.
private const val LINKS =
    "a\\033]8;;https://example.com/x\\033\\\\bc\\033]8;;\\033\\\\ \\033]8;;javascript:alert(1)\\033\\\\de\\033]8;;\\033\\\\ f"

/**
 * The view in a borderless window, so mouse events carry window coordinates, running a script that
 * prints [LINKS] (after mode 1003, every mouse event reported, when [tracking]) and waits.
 */
@OptIn(BetaInteropApi::class)
private class LinkPane(
    tracking: Boolean = false,
) {
    val text = TextStyle()
    val size = viewSize(Cells(COLS, ROWS), text.cell)
    val window = NSWindow(NSMakeRect(0.0, 0.0, size.first, size.second), NSWindowStyleMaskBorderless, NSBackingStoreBuffered, false)
    val view = TerminalView(text, NSMakeRect(0.0, 0.0, size.first, size.second))
    val opened = mutableListOf<LinkTarget>()
    private val script = NSTemporaryDirectory() + "vesper-links-${getpid()}-$tracking.sh"

    init {
        NSApplication.sharedApplication
        window.contentView = view
        view.launch = { opened += it }
        val mode = if (tracking) "\\033[?1003h" else ""
        // A script rather than typing into a shell, whose echo would put the escapes on screen as text.
        assertTrue(
            NSString
                .create(
                    string = "#!/bin/sh\nprintf '$mode$LINKS'\nexec sleep 30\n",
                ).writeToFile(script, true, NSUTF8StringEncoding, null),
        )
        chmod(script, 0x1ED.convert())
        view.start(2.0, program = script)
        awaitViews({ listOf(view) }) { view.screenText.lines().first() == "abc de f" }
    }

    /** A mouse event over the middle of row 0's cell [col]; window y counts up from the bottom. */
    fun mouse(
        type: ULong,
        col: Int,
        flags: ULong = 0u,
    ): NSEvent {
        val x = PADDING + (col + 0.5) * text.cell.width
        val y = size.second - (PADDING + 0.5 * text.cell.height)
        return assertNotNull(NSEvent.mouseEventWithType(type, NSMakePoint(x, y), flags, 0.0, window.windowNumber, null, 0, 1, 1f))
    }

    fun move(
        col: Int,
        flags: ULong = 0u,
    ) = view.mouseMoved(mouse(NSEventTypeMouseMoved, col, flags))

    fun click(
        col: Int,
        flags: ULong = 0u,
    ) {
        view.mouseDown(mouse(NSEventTypeLeftMouseDown, col, flags))
        view.mouseUp(mouse(NSEventTypeLeftMouseUp, col, flags))
    }

    /** Which of row 0's cells the frame underlines as the hovered link, as "." and "L". */
    fun linked(): String = (0 until COLS).joinToString("") { if (view.cellFlags(0, it) and FrameCell.LINK != 0) "L" else "." }

    fun close() {
        view.stop()
        NSFileManager.defaultManager.removeItemAtPath(script, null)
    }
}

class LinkUiTest {
    @Test
    fun cmdUnderlinesTheLinkUnderThePointerUntilCmdThePointerOrTheKeysGo() {
        val pane = LinkPane()
        try {
            pane.move(1)
            assertEquals("............", pane.linked(), "not without Cmd")
            pane.move(2, CMD)
            assertEquals(".LL.........", pane.linked())
            pane.move(4, CMD)
            assertEquals("....LL......", pane.linked(), "a link that may not open is still a link")
            pane.move(3, CMD)
            assertEquals("............", pane.linked(), "off the links")

            pane.move(1, CMD)
            val cmdUp =
                NSEvent.keyEventWithType(
                    NSEventTypeFlagsChanged,
                    NSMakePoint(0.0, 0.0),
                    0u,
                    0.0,
                    pane.window.windowNumber,
                    null,
                    "",
                    "",
                    false,
                    KEY_COMMAND,
                )
            pane.view.flagsChanged(assertNotNull(cmdUp))
            assertEquals("............", pane.linked(), "Cmd let go")

            pane.move(1, CMD)
            pane.view.mouseExited(pane.mouse(NSEventTypeMouseMoved, 1, CMD))
            assertEquals("............", pane.linked(), "the pointer left")

            pane.move(1, CMD)
            pane.view.resignFirstResponder()
            assertEquals("............", pane.linked(), "the window lost the keys")
        } finally {
            pane.close()
        }
    }

    @Test
    fun cmdClickOpensAllowedLinksAndOnlyThose() {
        val pane = LinkPane()
        try {
            pane.click(1)
            assertTrue(pane.opened.isEmpty(), "a plain click selects")
            pane.click(1, CMD)
            assertEquals(listOf<LinkTarget>(LinkTarget.Web("https://example.com/x")), pane.opened)
            pane.click(4, CMD)
            assertEquals(1, pane.opened.size, "a refused URI opens nothing")
            pane.click(7, CMD)
            assertEquals(1, pane.opened.size, "no link there")
        } finally {
            pane.close()
        }
    }

    @Test
    fun cmdClickOnALinkGivesTheProgramNoPressMotionOrRelease() {
        val pane = LinkPane(tracking = true)
        try {
            pane.view.mouseDown(pane.mouse(NSEventTypeLeftMouseDown, 1, CMD))
            pane.view.mouseDragged(pane.mouse(NSEventTypeLeftMouseDragged, 2, CMD))
            pane.view.mouseUp(pane.mouse(NSEventTypeLeftMouseUp, 2, CMD))
            assertEquals(1, pane.opened.size)
            assertNull(pane.view.lastMotion, "nothing of the click reached the program")
            assertFalse(pane.view.validateMenuItem(NSMenuItem("Copy", NSSelectorFromString("copy:"), "")), "nor made a selection")
            pane.click(7)
            assertEquals(Cells(7, 0), pane.view.lastMotion, "the next plain click does")
        } finally {
            pane.close()
        }
    }
}
