package vesper.windows

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.toLong
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.remove
import platform.windows.BYTEVar
import platform.windows.COINIT_APARTMENTTHREADED
import platform.windows.ClientToScreen
import platform.windows.CoInitializeEx
import platform.windows.CoUninitialize
import platform.windows.GetCurrentProcessId
import platform.windows.GetKeyboardState
import platform.windows.GetWindowRect
import platform.windows.GetWindowTextW
import platform.windows.IsWindow
import platform.windows.MK_LBUTTON
import platform.windows.MapVirtualKeyW
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.SetKeyboardState
import platform.windows.Sleep
import platform.windows.VK_CONTROL
import platform.windows.VkKeyScanW
import platform.windows.WM_CHAR
import platform.windows.WM_DPICHANGED
import platform.windows.WM_ENTERSIZEMOVE
import platform.windows.WM_EXITSIZEMOVE
import platform.windows.WM_GETOBJECT
import platform.windows.WM_KEYDOWN
import platform.windows.WM_KEYUP
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import platform.windows.WM_MOUSELEAVE
import platform.windows.WM_MOUSEMOVE
import platform.windows.WM_MOVE
import platform.windows.WM_SIZING
import vesper.config.Action
import vesper.host.LinkTarget
import vesper.host.PADDING
import vesper.term.FrameCell
import vesper.term.PreeditClause
import vesper.term.PreeditKind
import vesper.windows.tsf.ITfContextOwnerCompositionSink
import vesper.windows.uia.NavigateDirection_FirstChild
import vesper.windows.uia.NavigateDirection_NextSibling
import vesper.windows.uia.NavigateDirection_Parent
import vesper.windows.uia.UiaRootObjectId
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val MAPVK_VK_TO_VSC = 0u
private const val VK_RETURN = 0x0D
private const val RELEASED = (1L shl 30) or (1L shl 31)
private const val WMSZ_BOTTOMRIGHT = 8
private const val TITLE_CHARS = 256
private const val KEY_COUNT = 256
private const val KEY_DOWN: UByte = 0x80u

// One line reading "abc de f": "bc" links a web page, "de" a javascript: URI no click may open.
private const val LINKS =
    "a\u001b]8;;https://example.com/x\u001b\\bc\u001b]8;;\u001b\\ \u001b]8;;javascript:alert(1)\u001b\\de\u001b]8;;\u001b\\ f\r\n"

/** A shell in a hidden window, typed into through the window's own key messages. */
class ShellTest {
    private fun App.waitFor(
        what: String,
        done: (String) -> Boolean,
    ) = pumpUntil(what) { done(screenText()) }

    private fun App.pumpUntil(
        what: String,
        done: () -> Boolean,
    ) {
        val deadline = TimeSource.Monotonic.markNow() + 20.seconds
        while (!done()) {
            assertTrue(deadline.hasNotPassedNow(), "$what; the screen shows:\n${screenText()}")
            Window.pumpMessages()
            Sleep(10u)
        }
    }

    private fun App.title(): String =
        memScoped {
            val buffer = allocArray<UShortVar>(TITLE_CHARS)
            GetWindowTextW(window.hwnd, buffer, TITLE_CHARS)
            buffer.toKStringFromUtf16()
        }

    private fun App.command(line: String) {
        type(line)
        press(VK_RETURN, '\r')
    }

    private fun withShell(
        onNewWindow: (() -> Unit)? = null,
        onClosed: (App) -> Unit = {},
        args: List<String> = emptyList(),
        test: (App) -> Unit,
    ) {
        Gpu.create(warp = true).use { gpu ->
            App(gpu, quitOnClose = false, configPath = null, onNewWindow = onNewWindow, onClosed = onClosed).use { app ->
                // No AutoRun commands from the registry, so the prompt is cmd's own.
                app.start("cmd.exe", listOf("/d") + args)
                app.waitFor("no prompt") { it.contains(">") }
                test(app)
            }
        }
    }

    /** One key as Windows sends it: down, the character TranslateMessage makes of it, up. */
    private fun App.press(
        vk: Int,
        char: Char,
    ) {
        val hwnd = window.hwnd
        val lParam = 1L or (MapVirtualKeyW(vk.convert(), MAPVK_VK_TO_VSC).toLong() shl 16)
        SendMessageW(hwnd, WM_KEYDOWN.convert(), vk.convert(), lParam)
        SendMessageW(hwnd, WM_CHAR.convert(), char.code.convert(), lParam)
        SendMessageW(hwnd, WM_KEYUP.convert(), vk.convert(), lParam or RELEASED)
    }

    /** Ctrl as GetKeyState reports it to this thread, which sent messages do not change. */
    private fun holdCtrl(down: Boolean) =
        memScoped {
            val keys = allocArray<BYTEVar>(KEY_COUNT)
            GetKeyboardState(keys)
            keys[VK_CONTROL] = if (down) KEY_DOWN else 0u
            SetKeyboardState(keys)
        }

    private fun App.type(text: String) {
        // The test runs on a US layout, where none of these characters needs Shift.
        for (char in text) press(VkKeyScanW(char.code.convert()).toInt() and 0xFF, char)
    }

    @Test
    fun keysTypedIntoTheWindowReachTheShellAndItsOutputReachesTheScreen() {
        withShell { app ->
            app.command("echo vesper")
            // The command line, then what it printed on a line of its own.
            app.waitFor("no echo") { screen -> screen.lines().any { it.trimEnd() == "vesper" } }
            app.paint()
        }
    }

    @Test
    fun theShellsTitleBecomesTheWindows() {
        withShell { app ->
            // cmd sets the console's title, which ConPTY passes on as OSC 0.
            app.command("title vesper-title")
            app.waitFor("the title is \"${app.title()}\"") { app.title().contains("vesper-title") }
        }
    }

    @Test
    fun aBorderDragResizesTheSessionOnceItEnds() {
        withShell { app ->
            val before = app.sessionSize
            memScoped {
                val rect = alloc<RECT>()
                SendMessageW(app.window.hwnd, WM_ENTERSIZEMOVE.convert(), 0u, 0)
                SendMessageW(app.window.hwnd, WM_SIZING.convert(), WMSZ_BOTTOMRIGHT.convert(), rect.ptr.toLong())
            }
            val (width, height) = app.window.clientSize
            app.window.setClientSize(width + 200, height + 120)
            Window.pumpMessages()
            assertEquals(before, app.sessionSize, "the session was resized during the drag")
            SendMessageW(app.window.hwnd, WM_EXITSIZEMOVE.convert(), 0u, 0)
            val after = app.sessionSize
            assertTrue(after.first.cols > before.first.cols && after.first.rows > before.first.rows, "$before became $after")
            assertEquals(before.second, after.second)
            // Output flows again: the shell still answers.
            app.command("echo resumed")
            app.waitFor("no echo after the drag") { screen -> screen.lines().any { it.trimEnd() == "resumed" } }
        }
    }

    @Test
    fun aDpiChangeKeepsTheGridAndScalesTheCell() {
        withShell { app ->
            // Small enough that twice its size still fits a CI machine's screen, which caps a window's size.
            app.window.setClientSize(400, 240)
            val before = app.sessionSize
            val dpi = app.window.dpi * 2
            // What Windows sends on moving to a monitor of twice the DPI: the window twice as large.
            memScoped {
                val rect = alloc<RECT>()
                GetWindowRect(app.window.hwnd, rect.ptr)
                val (width, height) = app.window.clientSize
                rect.right += width
                rect.bottom += height
                SendMessageW(app.window.hwnd, WM_DPICHANGED.convert(), (dpi or (dpi shl 16)).convert(), rect.ptr.toLong())
            }
            val after = app.sessionSize
            assertEquals(before.first, after.first, "$before became $after")
            assertNotEquals(before.second, after.second)
            assertTrue(after.second.first in before.second.first * 2 - 1..before.second.first * 2 + 1, "$before became $after")
            app.paint()
        }
    }

    @Test
    fun eachPaneRunsItsOwnShellAndTheKeysGoToTheFocusedOne() {
        withShell { app ->
            val first = assertNotNull(app.focusedPane)
            app.perform(Action.SplitRight)
            val second = app.paneList.last()
            assertEquals(listOf(first, second), app.paneList)
            assertSame(second, app.focusedPane)
            val (width, height) = app.window.clientSize
            val left = first.viewport
            val right = second.viewport
            assertEquals(listOf(0, 0, height), listOf(left.x, left.y, left.height))
            assertTrue(right.x > left.width, "no divider between $left and $right")
            assertEquals(width, right.x + right.width)
            val half = first.sessionSize.first.cols

            app.waitFor("no prompt in the new pane") { it.contains(">") }
            app.command("echo right")
            app.waitFor("no echo") { screen -> screen.lines().any { it.trimEnd() == "right" } }
            assertTrue(first.screenText().lines().none { it.trimEnd() == "right" }, "the left pane took the keys")

            // A click focuses the pane under it.
            val point = (left.x + 4).toLong() or ((left.y + 4).toLong() shl 16)
            SendMessageW(app.window.hwnd, WM_LBUTTONDOWN.convert(), MK_LBUTTON.convert(), point)
            SendMessageW(app.window.hwnd, WM_LBUTTONUP.convert(), 0u, point)
            assertSame(first, app.focusedPane)
            app.perform(Action.NextPane)
            assertSame(second, app.focusedPane)

            app.perform(Action.ClosePane)
            assertEquals(listOf(first), app.paneList)
            assertEquals(width, first.viewport.width)
            assertTrue(first.sessionSize.first.cols > half, "the pane left kept half the window")
            app.command("echo left")
            app.waitFor("the first shell stopped") { screen -> screen.lines().any { it.trimEnd() == "left" } }
        }
    }

    @Test
    fun aShellThatExitsClosesItsPaneAndTheLastOneTheWindow() {
        var closed: App? = null
        withShell(onClosed = { closed = it }) { app ->
            val first = app.focusedPane
            app.perform(Action.SplitDown)
            app.waitFor("no prompt below") { it.contains(">") }
            app.command("exit")
            app.pumpUntil("the pane outlived its shell") { app.paneList.size == 1 }
            assertSame(first, app.focusedPane)
            assertNull(closed, "a pane's exit closed the window")
            app.command("exit")
            app.pumpUntil("the window outlived its last shell") { closed != null }
            assertSame(app, closed)
            assertEquals(0, IsWindow(app.window.hwnd))
        }
    }

    @Test
    fun aNewWindowIsTheOwnersToOpen() {
        var asked = 0
        withShell(onNewWindow = { asked++ }) { app ->
            app.perform(Action.NewWindow)
            assertEquals(1, asked)
            assertEquals(1, app.tabCount, "a new window took a tab of this one")
        }
    }

    @Test
    fun aTabRunsItsOwnShellUnderAStripThatSelectsTabs() {
        withShell { app ->
            val first = assertNotNull(app.focusedPane)
            assertEquals(0, app.stripHeight, "a strip over one tab")
            app.perform(Action.NewTab)
            assertEquals(2, app.tabCount)
            assertEquals(1, app.selectedTab)
            val second = assertNotNull(app.focusedPane)
            assertNotEquals(first, second)
            assertEquals(listOf(second), app.paneList, "the first tab's pane shows in the second")
            val top = app.stripHeight
            assertTrue(top > 0, "no strip over two tabs")
            assertEquals(listOf(top, top), listOf(first.viewport.y, second.viewport.y))
            assertEquals(app.window.clientSize.second - top, second.viewport.height)

            app.waitFor("no prompt in the new tab") { it.contains(">") }
            app.command("echo second")
            app.waitFor("no echo") { screen -> screen.lines().any { it.trimEnd() == "second" } }
            assertTrue(first.screenText().lines().none { it.trimEnd() == "second" }, "the hidden tab took the keys")
            app.paint()

            // The first label starts at the strip's left edge, past its padding.
            val point = (top / 2).toLong() or ((top / 2).toLong() shl 16)
            SendMessageW(app.window.hwnd, WM_LBUTTONDOWN.convert(), MK_LBUTTON.convert(), point)
            SendMessageW(app.window.hwnd, WM_LBUTTONUP.convert(), 0u, point)
            assertEquals(0, app.selectedTab)
            assertSame(first, app.focusedPane)
            app.command("echo first")
            app.waitFor("the first tab's shell stopped") { screen -> screen.lines().any { it.trimEnd() == "first" } }
        }
    }

    @Test
    fun theLastPaneOfATabClosesTheTabAndTheLastTabTheWindow() {
        var closed: App? = null
        withShell(onClosed = { closed = it }) { app ->
            val first = assertNotNull(app.focusedPane)
            app.perform(Action.NewTab)
            app.perform(Action.SplitRight)
            assertEquals(2, app.paneList.size)
            app.perform(Action.ClosePane)
            assertEquals(2, app.tabCount, "a pane closed its tab while another was left")
            app.perform(Action.ClosePane)
            assertEquals(1, app.tabCount)
            assertNull(closed, "a tab closed the window")
            assertSame(first, app.focusedPane)
            assertEquals(0, app.stripHeight)
            assertEquals(listOf(0, app.window.clientSize.second), listOf(first.viewport.y, first.viewport.height))

            // A shell that exits closes its tab too.
            app.perform(Action.NewTab)
            app.waitFor("no prompt in the new tab") { it.contains(">") }
            val exiting = assertNotNull(app.focusedPane)
            app.command("exit")
            app.pumpUntil("the tab outlived its shell") { app.tabCount == 1 }
            assertSame(first, app.focusedPane)
            assertNull(exiting.session)
            app.perform(Action.ClosePane)
            assertSame(app, closed)
        }
    }

    @Test
    fun aScreenReaderFindsEveryPaneAndReadsItsText() {
        withShell { app ->
            app.command("echo vesper")
            app.waitFor("no echo") { screen -> screen.lines().any { it.trimEnd() == "vesper" } }
            app.perform(Action.SplitRight)
            app.waitFor("no prompt in the new pane") { it.contains(">") }
            // What UI Automation does with a request it did not send is its own business; the window makes its root.
            SendMessageW(app.window.hwnd, WM_GETOBJECT.convert(), 0u, UiaRootObjectId.toLong())
            assertNotNull(app.automation, "no root object")

            val root = RootProvider(app, assertNotNull(UiaCore.loaded))
            val left = assertNotNull(root.pointer(fragmentFace).navigate(NavigateDirection_FirstChild))
            val right = assertNotNull(left.navigate(NavigateDirection_NextSibling))
            assertNull(right.navigate(NavigateDirection_NextSibling), "two panes")
            val parent = assertNotNull(right.navigate(NavigateDirection_Parent))
            assertEquals(root.pointer(fragmentFace), parent)
            val simple = left.ask(simpleFace)
            assertEquals("Terminal, pane 1", simple.property(NAME))
            assertEquals(DOCUMENT_CONTROL, simple.property(CONTROL_TYPE))

            val text = assertNotNull(simple.pattern(TEXT_PATTERN))
            val document = text.documentRange()
            assertTrue(document.read().lines().any { it.trimEnd() == "vesper" }, document.read())
            // The first match is on the command line, which the line unit reads whole.
            val found = assertNotNull(document.findText("vesper"))
            assertEquals("vesper", found.read())
            found.expand(TextUnit.Line)
            assertTrue(found.read().trimEnd().endsWith(">echo vesper"), found.read())
            var same = false
            assertEquals(HResult.OK, found.compare(found) { same = it })
            assertTrue(same)
            assertEquals(HResult.INVALID_ARG, found.compare(simple), "an element is no range")

            // Selecting a range goes through the terminal and comes back as the pane's selection.
            val word = assertNotNull(document.findText("vesper"))
            word.select()
            assertEquals("vesper", text.selectionText())
            assertEquals(app.text.font.family, word.attribute(AttributeId.FONT_NAME))
            assertEquals(false, word.attribute(AttributeId.IS_ITALIC))
            assertEquals(root.core.notSupported, word.attribute(AttributeId.IS_READ_ONLY + 1), "an attribute the terminal does not report")
            val plain = assertNotNull(document.findAttribute(AttributeId.IS_ITALIC, false), "upright text")
            assertNull(document.findAttribute(AttributeId.IS_ITALIC, true), "nothing is italic")
            // A paint raises the events; with no client listening nothing is read, and nothing fails.
            root.refresh()

            root.close()
            assertEquals(HResult.ELEMENT_NOT_AVAILABLE, simple.propertyResult(NAME), "the window let go")
            listOf(plain, word, found, document, text, simple, parent, right, left).forEach(::release)
            root.release()
        }
    }

    @Test
    fun aCompositionShowsInTheFocusedPaneAndItsTextGoesToTheShell() {
        withShell { app ->
            val first = assertNotNull(app.focusedPane)
            app.inputMethod.preedit("日本", 1, listOf(PreeditClause(0, 1, PreeditKind.Target)))
            assertEquals(4, assertNotNull(first.frame.preedit, "no preedit in the pane").cols, "two wide characters")

            val inPane = first.compositionBox()
            assertEquals(4 * app.cell.width * app.scale, inPane.width, 0.5, "the candidate box spans the composition")
            memScoped {
                val origin = alloc<POINT>()
                ClientToScreen(app.window.hwnd, origin.ptr)
                assertEquals(inPane.copy(x = inPane.x + origin.x, y = inPane.y + origin.y), app.inputMethod.compositionBox(), "on screen")
            }
            val dpi = (app.scale * 96).roundToInt()
            app.dpiChanged(dpi * 2)
            assertEquals(inPane.width * 2, first.compositionBox().width, 0.5, "the box follows the DPI")
            app.dpiChanged(dpi)

            app.perform(Action.SplitRight)
            app.waitFor("no prompt in the new pane") { it.contains(">") }
            val second = assertNotNull(app.focusedPane)
            app.inputMethod.preedit("か", 1, emptyList())
            assertNull(first.frame.preedit, "the text leaves the pane that showed it")
            assertNotNull(second.frame.preedit, "for the one with the keys")
            app.inputMethod.preedit("", 0, emptyList())
            assertNull(second.frame.preedit)

            app.inputMethod.commit("echo composed")
            app.press(VK_RETURN, '\r')
            app.waitFor("the finished text did not reach the shell") { screen -> screen.lines().any { it.trimEnd() == "composed" } }
        }
    }

    @Test
    fun withComTheWindowRunsTsfAndMovingTheKeysEndsAComposition() {
        // The window's thread is a single-threaded apartment in the app; here the test makes it one.
        CoInitializeEx(null, COINIT_APARTMENTTHREADED.convert())
        try {
            withShell { app ->
                val tsf = assertNotNull(app.tsf, "TSF did not start")
                app.focusChanged(true)
                val first = assertNotNull(app.focusedPane)
                val sink = tsf.pointer(compositionFace).reinterpret<ITfContextOwnerCompositionSink>()
                memScoped {
                    sink.pointed.lpVtbl!!
                        .pointed.OnStartComposition!!(sink, null, alloc<IntVar>().ptr)
                }
                app.inputMethod.preedit("かな", 2, emptyList())
                assertNotNull(first.frame.preedit)
                // The input method hears that the text moved; a move of the window says so too.
                tsf.layoutChanged()
                SendMessageW(app.window.hwnd, WM_MOVE.convert(), 0u, 0)

                app.perform(Action.SplitRight)
                app.waitFor("no prompt in the new pane") { it.contains(">") }
                assertFalse(tsf.composing, "the composition ended with the keys")
                assertNull(first.frame.preedit, "and its text left the pane it was in")
                app.focusChanged(false)
            }
        } finally {
            CoUninitialize()
        }
    }

    @Test
    fun ctrlUnderlinesTheLinkUnderThePointerAndCtrlClickOpensOnlyAllowedOnes() {
        val path = (getenv("TEMP")?.toKString() ?: ".") + "\\vesper-links-${GetCurrentProcessId()}.txt"
        val file = assertNotNull(fopen(path, "wb"))
        fputs(LINKS, file)
        fclose(file)
        try {
            // cmd types the file before its prompt: the escapes reach the screen through ConPTY as the program wrote them.
            withShell(args = listOf("/k", "type", path)) { app ->
                val hwnd = app.window.hwnd
                val pane = assertNotNull(app.focusedPane)
                val row = app.screenText().lines().indexOfFirst { it.startsWith("abc de f") }
                assertTrue(row >= 0, app.screenText())
                val opened = mutableListOf<LinkTarget>()
                pane.input.launch = { opened += it }

                fun at(col: Int): Long {
                    val x = pane.viewport.x + ((PADDING + (col + 0.5) * app.cell.width) * app.scale).toInt()
                    val y = pane.viewport.y + ((PADDING + (row + 0.5) * app.cell.height) * app.scale).toInt()
                    return x.toLong() or (y.toLong() shl 16)
                }

                fun move(col: Int) = SendMessageW(hwnd, WM_MOUSEMOVE.convert(), 0u, at(col))

                fun linked() = (0 until 8).joinToString("") { if (pane.frame.cell(row, it).flags and FrameCell.LINK != 0) "L" else "." }

                fun press(
                    message: Int,
                    col: Int,
                ) = SendMessageW(hwnd, message.convert(), MK_LBUTTON.convert(), at(col))

                app.focusChanged(true)
                try {
                    move(1)
                    assertEquals("........", linked(), "not without Ctrl")
                    holdCtrl(true)
                    move(2)
                    assertEquals(".LL.....", linked())
                    move(4)
                    assertEquals("....LL..", linked(), "a link that may not open is still a link")
                    move(3)
                    assertEquals("........", linked(), "off the links")

                    move(1)
                    holdCtrl(false)
                    SendMessageW(hwnd, WM_KEYUP.convert(), VK_CONTROL.convert(), RELEASED)
                    assertEquals("........", linked(), "Ctrl let go")
                    holdCtrl(true)
                    SendMessageW(hwnd, WM_KEYDOWN.convert(), VK_CONTROL.convert(), 1)
                    assertEquals(".LL.....", linked(), "Ctrl over a still pointer")
                    SendMessageW(hwnd, WM_MOUSELEAVE.convert(), 0u, 0)
                    assertEquals("........", linked(), "the pointer left")
                    move(1)
                    app.focusChanged(false)
                    assertEquals("........", linked(), "the window lost the keys")
                    app.focusChanged(true)

                    holdCtrl(false)
                    press(WM_LBUTTONDOWN, 1)
                    press(WM_LBUTTONUP, 1)
                    assertTrue(opened.isEmpty(), "a plain click opens nothing")
                    holdCtrl(true)
                    press(WM_LBUTTONDOWN, 1)
                    assertTrue(pane.input.anyHeld, "the link press keeps the mouse")
                    move(2)
                    press(WM_LBUTTONUP, 2)
                    assertEquals(listOf<LinkTarget>(LinkTarget.Web("https://example.com/x")), opened)
                    assertFalse(pane.input.anyHeld, "until its release, which goes nowhere else")
                    press(WM_LBUTTONDOWN, 4)
                    press(WM_LBUTTONUP, 4)
                    assertEquals(1, opened.size, "a refused URI opens nothing")
                    press(WM_LBUTTONDOWN, 7)
                    press(WM_LBUTTONUP, 7)
                    assertEquals(1, opened.size, "no link there")
                } finally {
                    holdCtrl(false)
                    app.focusChanged(false)
                }
            }
        } finally {
            remove(path)
        }
    }
}
