package vesper.windows

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.posix.getenv
import platform.windows.AppendMenuW
import platform.windows.COINIT_APARTMENTTHREADED
import platform.windows.ClientToScreen
import platform.windows.CoInitializeEx
import platform.windows.GetSystemMenu
import platform.windows.HWND
import platform.windows.HWND__
import platform.windows.InvalidateRect
import platform.windows.MB_OK
import platform.windows.MF_SEPARATOR
import platform.windows.MF_STRING
import platform.windows.MessageBeep
import platform.windows.POINT
import platform.windows.PostMessageW
import platform.windows.PostQuitMessage
import platform.windows.ScreenToClient
import platform.windows.SetWindowTextW
import platform.windows.TME_LEAVE
import platform.windows.TRACKMOUSEEVENT
import platform.windows.TrackMouseEvent
import platform.windows.VK_CONTROL
import platform.windows.WM_APP
import platform.windows.WM_CAPTURECHANGED
import platform.windows.WM_CHAR
import platform.windows.WM_ENTERSIZEMOVE
import platform.windows.WM_EXITSIZEMOVE
import platform.windows.WM_GETOBJECT
import platform.windows.WM_KEYDOWN
import platform.windows.WM_KEYUP
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import platform.windows.WM_MBUTTONDOWN
import platform.windows.WM_MBUTTONUP
import platform.windows.WM_MOUSEHWHEEL
import platform.windows.WM_MOUSELEAVE
import platform.windows.WM_MOUSEMOVE
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_MOVE
import platform.windows.WM_RBUTTONDOWN
import platform.windows.WM_RBUTTONUP
import platform.windows.WM_SIZING
import platform.windows.WM_SYSCOMMAND
import platform.windows.WM_SYSKEYDOWN
import platform.windows.WM_SYSKEYUP
import platform.windows.WM_XBUTTONDOWN
import platform.windows.WM_XBUTTONUP
import vesper.config.Action
import vesper.config.Font
import vesper.config.LiveConfig
import vesper.config.Settings
import vesper.config.defaultConfigPath
import vesper.host.CellSize
import vesper.host.Cells
import vesper.host.KeyBindings
import vesper.host.PADDING
import vesper.host.Palette
import vesper.host.PaneSet
import vesper.host.PaneTree
import vesper.host.SplitAxis
import vesper.host.TabStrip
import vesper.host.cellAt
import vesper.host.gridSize
import vesper.host.paneAt
import vesper.host.promptDirection
import vesper.host.scrollDelta
import vesper.host.viewSize
import vesper.host.zoomedSize
import vesper.input.KeyEvent
import vesper.pty.PtyException
import vesper.session.Session
import vesper.term.PreeditClause
import vesper.term.TextCell
import vesper.windows.uia.UiaRootObjectId
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Posted from a PTY's thread when a pane's session has output or events to look at. */
internal const val WM_WAKE = WM_APP

/** Posted from the config watcher's thread when the file's settings or its error changed. */
private const val WM_CONFIG = WM_APP + 1

/** The system menu's Settings item; WM_SYSCOMMAND keeps the low four bits of an id for itself. */
private const val SC_SETTINGS = 0x0010

/** The window's title until the shell sets one, and again when it clears its own. */
private const val TITLE = "Vesper"

// A DIP is 1/96 inch and a point 1/72: UI Automation reports font sizes in points.
private const val POINTS_PER_DIP = 72.0 / 96.0

/** `%APPDATA%\vesper\config.toml`, or null when the environment has no APPDATA. */
fun defaultConfigFile(): String? = defaultConfigPath(windows = true) { getenv(it)?.toKString() }

private val BUTTON_DOWN = setOf(WM_LBUTTONDOWN, WM_RBUTTONDOWN, WM_MBUTTONDOWN, WM_XBUTTONDOWN)
private val BUTTON_UP = setOf(WM_LBUTTONUP, WM_RBUTTONUP, WM_MBUTTONUP, WM_XBUTTONUP)
private val KEYS = setOf(WM_KEYDOWN, WM_SYSKEYDOWN, WM_KEYUP, WM_SYSKEYUP)

/**
 * One terminal window: tabs of panes, each pane's shell in a session, the selected tab's panes
 * drawn with Direct3D into viewports of the window's one swap chain under a strip of tab labels
 * that shows once there are two tabs. The keyboard goes to the focused pane and the mouse to the
 * pane under it; a click focuses that pane, and a click on a label selects its tab. A pane whose
 * program exits closes alone, the last one of a tab closes the tab, and the last tab the window. The config file at [configPath] (none when null) is watched, and its settings apply as
 * soon as it changes. [onNewWindow] opens another window; without it, asking for one beeps.
 */
@OptIn(ExperimentalAtomicApi::class)
class App(
    private val gpu: Gpu,
    private val quitOnClose: Boolean = true,
    configPath: String? = defaultConfigFile(),
    private val onNewWindow: (() -> Unit)? = null,
    // Told once the window is gone, so whoever keeps the windows can let go of this one.
    private val onClosed: (App) -> Unit = {},
) : WindowListener,
    InputTarget,
    PaneWindow,
    AutomationSource,
    AutoCloseable {
    // The window's handle once there is one, for the watcher's thread to post to; until then a
    // change is only missed, since the window applies the latest snapshot as it is made.
    private val configTarget = AtomicLong(0)
    private val live =
        configPath?.let { path ->
            LiveConfig(path) {
                val hwnd = configTarget.load()
                if (hwnd != 0L) PostMessageW(hwnd.toCPointer<HWND__>(), WM_CONFIG.convert(), 0u, 0)
            }
        }

    /** The settings in force: the file's when it was read. */
    internal var applied = live?.snapshot()?.settings ?: Settings.DEFAULT
        private set
    private var palette = Palette(applied.colors)
    private val fonts = FontSystem.create()

    /** The text in use, at the zoomed size after a zoom. */
    internal var text =
        TextStyle.of(fonts, applied.font) ?: run {
            fonts.close()
            live?.close()
            error("neither Consolas nor Courier New is installed")
        }
        private set
    private val renderer = D3DRenderer.create(gpu, text, palette)
    private var bindings = KeyBindings(applied.bindings)

    /** The settings dialog once opened. */
    internal var settingsDialog: SettingsDialog? = null
        private set
    private var windowFocused = false
    private val liveResize = LiveResize()

    // What every pane of the window runs, from [start].
    private var program: String? = null
    private var args = emptyList<String>()

    // Declared before the window: WM_SIZE arrives inside CreateWindowExW, before there is a chain or a pane.
    private var chain: SwapChain? = null
    private val tabs = ArrayList<PaneSet<TerminalPane>>()
    private var selected: PaneSet<TerminalPane>? = null
    private val strip = TabStrip()
    private val stripQuads = renderer.paneQuads()

    // The selected tab's panes, which every pane action works on.
    private val panes: PaneSet<TerminalPane>? get() = selected

    // The pane a button went down in, which takes the mouse until every button is up.
    private var pressed: TerminalPane? = null

    // The pane the pointer is over, which alone may underline a link, and whether Windows will say when the pointer leaves.
    private var hovering: TerminalPane? = null
    private var leaveTracked = false
    val window = Window(TITLE, 960, 600, this)

    // Kept from WM_DPICHANGED rather than asked of the window, which tests cannot move between monitors.
    private var dpi = window.dpi
    internal val swapChain: SwapChain get() = chain!!

    // Null while CreateWindowExW sends its first messages, before the window is assigned.
    private var input: WindowInput? = null

    // The input method's composition goes to the focused pane: shown there, and sent to its program once finished.
    internal val inputMethod: TsfClient =
        object : TsfClient {
            override val hwnd: HWND get() = window.hwnd

            override fun compositionBox(): PixelRect = onScreen(focusedPane?.compositionBox() ?: PixelRect(0.0, 0.0, 0.0, 0.0))

            override fun viewport(): PixelRect {
                val (width, height) = window.clientSize
                return onScreen(PixelRect(0.0, 0.0, width.toDouble(), height.toDouble()))
            }

            // The pane that shows the composition, which keeps it until it is cleared even if the keys move on.
            private var shown: TerminalPane? = null

            override fun preedit(
                text: String,
                caret: Int,
                clauses: List<PreeditClause>,
            ) {
                val pane = if (text.isEmpty()) null else focusedPane
                if (shown !== pane) shown?.setPreedit("", 0, emptyList())
                pane?.setPreedit(text, caret, clauses)
                shown = pane
            }

            override fun commit(text: String) {
                focusedPane?.session?.text(text)
            }
        }

    /** Null when TSF cannot start: typing and dead keys still work, only composition does not. */
    internal var tsf: TsfInput? = null
        private set

    /** The window in the automation tree, once a client has asked for it. */
    internal var automation: RootProvider? = null
        private set

    init {
        val (width, height) = window.clientSize
        chain = SwapChain.create(gpu, window.hwnd, width, height)
        input = WindowInput(window.hwnd, this)
        tsf = TsfInput.start(inputMethod)
        selected = newTab().also { tabs += it }
        layout()
        if (live != null) {
            val menu = GetSystemMenu(window.hwnd, 0)
            AppendMenuW(menu, MF_SEPARATOR.convert(), 0u, null)
            AppendMenuW(menu, MF_STRING.convert(), SC_SETTINGS.convert(), "Settings…\tCtrl+,")
            configTarget.store(window.hwnd.toLong())
            configChanged()
        }
    }

    override val hwnd: HWND get() = window.hwnd

    override val scale: Double get() = dpi.toDouble() / DEFAULT_DPI

    override val cell: CellSize get() = text.cell

    /** The panes in reading order. */
    internal val paneList: List<TerminalPane> get() = panes?.let { set -> set.tree.panes.mapNotNull { set[it] } }.orEmpty()

    /** Every tab's panes, the hidden ones' too: their programs keep running. */
    private val allPanes: List<TerminalPane> get() = tabs.flatMap { set -> set.tree.panes.mapNotNull { set[it] } }

    /** How many tabs the window has; for tests. */
    internal val tabCount: Int get() = tabs.size

    /** The selected tab's place in the strip; for tests. */
    internal val selectedTab: Int get() = tabs.indexOf(selected)

    /** The strip's height in physical pixels: none while there is one tab. */
    internal val stripHeight: Int
        get() = if (tabs.size < 2) 0 else ceil(viewSize(Cells(1, 1), text.cell).second * scale).toInt()

    /** The pane that takes the keys; null once the window is closed. */
    internal val focusedPane: TerminalPane? get() = panes?.let { it[it.tree.focused] }

    /**
     * Starts [program] with [args] (the user's shell, `COMSPEC`, when null) in the first pane; every
     * split runs the same.
     */
    fun start(
        program: String? = null,
        args: List<String> = emptyList(),
    ) {
        this.program = program
        this.args = args
        focusedPane?.start(program, args, applied.scrollback)
    }

    /** What the focused pane shows, one line per row; for tests. */
    internal fun screenText(): String = focusedPane?.screenText().orEmpty()

    /** The grid and the cell's pixels the focused pane's session was last told; for tests. */
    internal val sessionSize: Pair<Cells, Pair<Int, Int>> get() = focusedPane!!.sessionSize

    /** The focused pane's shell directory, from its last OSC 7. */
    val directory: String? get() = focusedPane?.directory

    override val session: Session? get() = focusedPane?.session

    override fun resized(
        width: Int,
        height: Int,
    ) {
        chain?.resize(width, height)
        layout()
        tsf?.layoutChanged()
        if (liveResize.held) invalidate() else fit()
    }

    // The WM_SIZE that Window's SetWindowPos sends next refits the grid at this DPI.
    override fun dpiChanged(dpi: Int) {
        this.dpi = dpi
    }

    override fun paint() {
        val chain = chain ?: return
        val draws =
            paneList.filter { it.session != null }.map {
                val v = it.viewport
                PaneDraw(it.quads, it.frame, it.sources, v.x, v.y, v.width, v.height, it.focused)
            }
        val top = stripHeight
        val strips = if (top == 0) emptyList() else listOf(PaneDraw(stripQuads, strip.frame, strip.sources, 0, 0, chain.width, top, false))
        if (draws.isEmpty()) {
            chain.clear(palette.background)
        } else {
            renderer.render(chain.view, chain.width, chain.height, scale, strips + draws)
        }
        chain.present()
        // Every change a client hears of (output, a selection, the keys moving) ends in a paint.
        automation?.refresh()
    }

    override fun reply(
        message: Int,
        wParam: ULong,
        lParam: Long,
    ): Long? = if (message == WM_GETOBJECT) automationRoot(wParam, lParam) else super<WindowListener>.reply(message, wParam, lParam)

    // Made at the first request; only the client area's own object is ours, the other ids (the
    // caret's, the system menu's) and a system without UIAutomationCore keep the default answer.
    private fun automationRoot(
        wParam: ULong,
        lParam: Long,
    ): Long? {
        if (lParam.toInt() != UiaRootObjectId || tabs.isEmpty()) return null
        val root = automation ?: RootProvider(this, UiaCore.loaded ?: return null).also { automation = it }
        return root.core.returnProvider(window.hwnd, wParam, lParam, root.pointer(simpleFace))
    }

    override fun automationPanes(): List<PaneElement> = paneElements(paneList.map { it.viewport }, panes?.tree?.focused ?: -1)

    override fun snapshot(pane: Int): TextSnapshot? =
        paneList.firstOrNull { it.id == pane }?.snapshot(TextLook(palette, text.font.family, text.font.size * POINTS_PER_DIP))

    override fun select(
        pane: Int,
        cells: Pair<TextCell, TextCell>?,
    ) {
        val target = paneList.firstOrNull { it.id == pane } ?: return
        target.session?.selectCells(cells)
        target.refresh()
    }

    override fun focusPane(pane: Int) {
        if (paneList.any { it.id == pane }) focus(pane)
    }

    override val hasFocus: Boolean get() = windowFocused

    override fun message(
        message: Int,
        wParam: ULong,
        lParam: Long,
    ): Boolean {
        // The sizing loop's messages are only watched: the default handler still runs them.
        when (message) {
            WM_WAKE -> {
                // A pane may close on the way, so the list is the one from before.
                allPanes.forEach { it.refresh() }
                return true
            }

            WM_CONFIG -> {
                configChanged()
                return true
            }

            WM_SYSCOMMAND -> {
                if (wParam.toInt() and 0xFFF0 != SC_SETTINGS) return false
                openSettings()
                return true
            }

            WM_ENTERSIZEMOVE -> {
                liveResize.enter()
            }

            WM_SIZING -> {
                if (liveResize.sizing()) allPanes.forEach { it.session?.pauseOutput() }
            }

            WM_MOVE -> {
                tsf?.layoutChanged()
            }

            WM_EXITSIZEMOVE -> {
                if (liveResize.exit()) {
                    fit()
                    allPanes.forEach { it.session?.resumeOutput() }
                }
            }

            else -> {
                // Ctrl going down or up shows or hides the link under the pointer; the key still goes on.
                if (message in KEYS && wParam.toInt() == VK_CONTROL) hovering?.input?.hoverLink()
                if (inputMethodTakes(message, wParam)) return true
                return mouse(message, wParam, lParam) ?: input?.handle(message, wParam, lParam) ?: false
            }
        }
        return false
    }

    /**
     * Whether the input method takes [message]: its own keys, and the characters of an open composition,
     * which belong to it. Any other key first sends a composition that has just finished.
     */
    private fun inputMethodTakes(
        message: Int,
        wParam: ULong,
    ): Boolean {
        val method = tsf ?: return false
        return when (message) {
            WM_KEYDOWN, WM_SYSKEYDOWN, WM_KEYUP, WM_SYSKEYUP -> method.intercept(wParam.toInt())
            WM_CHAR -> method.composing
            else -> false
        }
    }

    // Client-area pixels to the screen's, which TSF places its windows in.
    private fun onScreen(box: PixelRect): PixelRect =
        memScoped {
            val origin = alloc<POINT>()
            ClientToScreen(window.hwnd, origin.ptr)
            box.copy(x = box.x + origin.x, y = box.y + origin.y)
        }

    /** Hands a mouse message to its pane; null when [message] is not the mouse's. */
    private fun mouse(
        message: Int,
        wParam: ULong,
        lParam: Long,
    ): Boolean? {
        if (message == WM_MOUSEMOVE) pointerAt(loWord(lParam).toShort().toInt(), hiWord(lParam).toShort().toInt())
        if (message == WM_MOUSELEAVE) {
            leaveTracked = false
            leave()
            return true
        }
        if (message in BUTTON_DOWN && hiWord(lParam).toShort() < stripHeight) {
            if (message == WM_LBUTTONDOWN) tabAt(loWord(lParam).toShort().toInt())?.let { select(tabs[it]) }
            return true
        }
        val pane =
            when (message) {
                in BUTTON_DOWN -> paneAt(lParam)?.also { pane -> if (pane.id != panes?.tree?.focused) focus(pane.id) }
                in BUTTON_UP, WM_MOUSEMOVE -> pressed ?: paneAt(lParam)
                WM_MOUSEWHEEL, WM_MOUSEHWHEEL -> paneAtScreen(lParam)
                WM_CAPTURECHANGED -> pressed
                else -> return null
            } ?: return true
        if (message in BUTTON_DOWN) pressed = pane
        val handled = pane.input.handle(message, wParam, lParam)
        if (message == WM_CAPTURECHANGED || (message in BUTTON_UP && !pane.input.anyHeld)) pressed = null
        return handled
    }

    /** Tells the pane under client point ([x], [y]) where the pointer is, and the one it came from that it left. */
    private fun pointerAt(
        x: Int,
        y: Int,
    ) {
        val under = paneAt(x, y)
        if (under !== hovering) leave()
        hovering = under
        under?.input?.pointerOver(x to y)
        if (leaveTracked) return
        memScoped {
            val track = alloc<TRACKMOUSEEVENT>()
            track.cbSize = sizeOf<TRACKMOUSEEVENT>().convert()
            track.dwFlags = TME_LEAVE.convert()
            track.hwndTrack = window.hwnd
            leaveTracked = TrackMouseEvent(track.ptr) != 0
        }
    }

    /** The pointer left the pane it was over, so no link there stays underlined. */
    private fun leave() {
        hovering?.input?.pointerOver(null)
        hovering = null
    }

    /** The pane under client point [lParam]; null over a divider. */
    private fun paneAt(lParam: Long): TerminalPane? = paneAt(loWord(lParam).toShort().toInt(), hiWord(lParam).toShort().toInt())

    // Wheel messages carry the pointer in screen coordinates.
    private fun paneAtScreen(lParam: Long): TerminalPane? =
        memScoped {
            val point = alloc<POINT>()
            point.x = loWord(lParam).toShort().toInt()
            point.y = hiWord(lParam).toShort().toInt()
            ScreenToClient(window.hwnd, point.ptr)
            paneAt(point.x, point.y)
        }

    private fun paneAt(
        x: Int,
        y: Int,
    ): TerminalPane? {
        val set = panes ?: return null
        return paneList.map { it.viewport }.paneAt(x.toDouble(), y.toDouble())?.let { set[it] }
    }

    /** The tab whose label is under client x [x]. */
    private fun tabAt(x: Int): Int? {
        val grid = gridSize((chain?.width ?: 0) / scale, stripHeight / scale, text.cell)
        return strip.tabAt(cellAt(x / scale, PADDING, text.cell, grid).cols)
    }

    override fun closed() {
        // TSF lets go of the window before it goes.
        tsf?.close()
        tsf = null
        automation?.let {
            // Clients are told the window's elements are gone, and UI Automation lets go of the root.
            it.core.returnProvider(window.hwnd, 0u, 0, null)
            it.close()
            it.release()
        }
        automation = null
        // The children end now; the GPU's objects go when the owner closes this.
        tabs.forEach { it.close() }
        pressed = null
        hovering = null
        onClosed(this)
        if (quitOnClose) PostQuitMessage(0)
    }

    override fun place(
        x: Int,
        y: Int,
    ): Place = focusedPane?.place(x, y) ?: Place(0, 0, 0, 0)

    override val pageRows: Int get() = focusedPane?.pageRows ?: 1

    override fun frameChanged() {
        focusedPane?.refresh()
    }

    override fun focusChanged(focused: Boolean) {
        windowFocused = focused
        focusedPane?.focusChanged(focused)
        // The keys' state is this thread's only while the window has them.
        hovering?.input?.hoverLink()
        if (focused) tsf?.focus() else tsf?.unfocus()
    }

    override fun shortcut(event: KeyEvent): Boolean {
        val action = bindings.action(event)
        if (action != null) {
            perform(action)
            return true
        }
        if (!isSettings(event.key, event.mods)) return false
        openSettings()
        return true
    }

    /** Runs a key binding's [action]. */
    internal fun perform(action: Action) {
        zoomedSize(action, text.font.size, applied.font.size)?.let { size ->
            TextStyle.of(fonts, Font(applied.font.family, size))?.let { restyle(it, palette) }
            return
        }
        val pane = focusedPane ?: return
        scrollDelta(action, pane.pageRows)?.let { rows ->
            pane.session?.scrollDisplay(rows)
            pane.refresh()
            return
        }
        promptDirection(action)?.let { forward ->
            if (pane.session?.scrollToPrompt(forward) == true) pane.refresh() else MessageBeep(MB_OK.convert())
            return
        }
        when (action) {
            Action.Paste -> readClipboardText(window.hwnd)?.let { pane.session?.paste(it) }

            Action.SplitRight -> split(SplitAxis.Horizontal)

            Action.SplitDown -> split(SplitAxis.Vertical)

            Action.ClosePane -> closePane(pane)

            Action.NextPane -> focusNext(1)

            Action.PreviousPane -> focusNext(-1)

            Action.NewWindow -> onNewWindow?.invoke() ?: MessageBeep(MB_OK.convert())

            Action.NewTab -> openTab()

            // The zoom, scroll and prompt actions returned above, and None binds nothing.
            else -> return
        }
    }

    /** Splits the focused pane and starts the new pane's program; a beep, and no new pane, when it cannot start. */
    internal fun split(axis: SplitAxis) {
        val set = panes ?: return
        val before = focusedPane
        val id = set.split(axis)
        layout()
        val pane = set[id] ?: return
        try {
            pane.start(program, args, applied.scrollback)
        } catch (_: PtyException) {
            set.close(id)
            // Closing a pane focuses its neighbour, which need not be the pane that was split.
            before?.let { set.tree.focus(it.id) }
            layout()
            MessageBeep(MB_OK.convert())
            return
        }
        if (windowFocused) before?.focus(false)
        focused()
        fit()
    }

    /** Closes [pane], which may be in a hidden tab; the last one of a tab closes the tab. */
    internal fun closePane(pane: TerminalPane) {
        val set = tabs.firstOrNull { it[pane.id] === pane } ?: return
        if (pressed === pane) pressed = null
        if (hovering === pane) hovering = null
        if (set.tree.panes.size == 1) {
            closeTab(set)
            return
        }
        val wasFocused = set === selected && pane.id == set.tree.focused
        set.close(pane.id)
        layout()
        if (wasFocused) focused()
        fit()
    }

    private fun newTab() = PaneSet { id -> TerminalPane(id, this, renderer.paneQuads()) }

    /** Opens a tab after the others and starts its program; a beep, and no tab, when it cannot start. */
    internal fun openTab() {
        val before = selected
        val set = newTab()
        tabs += set
        // The program starts at its pane's grid, which the strip that may appear now takes rows from.
        layout()
        try {
            set.focused.start(program, args, applied.scrollback)
        } catch (_: PtyException) {
            tabs.remove(set)
            set.close()
            layout()
            fit()
            MessageBeep(MB_OK.convert())
            return
        }
        before?.let { if (windowFocused) it.focused.focus(false) }
        selected = set
        focused()
        fit()
    }

    /** Shows [set]'s panes and gives its focused pane the keys. */
    private fun select(set: PaneSet<TerminalPane>) {
        if (set === selected) return
        if (windowFocused) focusedPane?.focus(false)
        pressed = null
        leave()
        selected = set
        focused()
    }

    /** Closes [set] and every pane of it; the last tab closes the window. */
    private fun closeTab(set: PaneSet<TerminalPane>) {
        if (tabs.size == 1) {
            window.close()
            return
        }
        val index = tabs.indexOf(set)
        tabs.removeAt(index)
        set.close()
        if (set === selected) {
            pressed = null
            hovering = null
            selected = tabs[minOf(index, tabs.lastIndex)]
            focused()
        }
        // The strip goes with the second to last tab, and the panes take its rows back.
        layout()
        fit()
    }

    override fun exited(pane: TerminalPane) = closePane(pane)

    /** Moves the keys [step] panes along the reading order. */
    internal fun focusNext(step: Int) = moveFocus { it.focusNext(step) }

    private fun focus(id: Int) = moveFocus { it.focus(id) }

    private fun moveFocus(change: (PaneTree) -> Unit) {
        val set = panes ?: return
        if (windowFocused) focusedPane?.focus(false)
        change(set.tree)
        focused()
    }

    // The focused pane has just changed: it takes the keys if the window has them, and names the window and its tab.
    // A composition belongs to the pane it was typed in, so one still open there ends.
    private fun focused() {
        tsf?.unfocus()
        if (windowFocused) focusedPane?.focus(true)
        updateTitle()
        updateStrip()
        invalidate()
    }

    override fun titleChanged(pane: TerminalPane) {
        if (pane === focusedPane) updateTitle()
        updateStrip()
    }

    /** Labels every tab with its focused pane's title. */
    private fun updateStrip() {
        val top = stripHeight
        if (top == 0) return
        val cols = gridSize((chain?.width ?: 0) / scale, top / scale, text.cell).cols
        strip.show(tabs.map { it.focused.title ?: TITLE }, tabs.indexOf(selected), cols)
        invalidate()
    }

    private fun updateTitle() {
        SetWindowTextW(window.hwnd, focusedPane?.title ?: TITLE)
    }

    /**
     * Takes [settings] as they are: the bindings at once, the scrollback for the next session, and
     * the font and colours redrawn. A colour change keeps a zoom; a font change replaces it.
     */
    internal fun apply(settings: Settings) {
        if (settings == applied) return
        val previous = applied
        applied = settings
        bindings = KeyBindings(settings.bindings)
        val font = if (settings.font != previous.font) TextStyle.of(fonts, settings.font) else null
        if (font != null || settings.colors != previous.colors) restyle(font ?: text, Palette(settings.colors))
    }

    private fun configChanged() {
        val snapshot = live?.snapshot() ?: return
        apply(snapshot.settings)
        settingsDialog?.show(snapshot)
    }

    /** Opens the settings dialog, made the first time; a beep when there is no config file to write. */
    internal fun openSettings() {
        val config = live
        if (config == null) {
            MessageBeep(MB_OK.convert())
            return
        }
        (settingsDialog ?: SettingsDialog(config, window.hwnd).also { settingsDialog = it }).present(window.hwnd)
    }

    private fun restyle(
        next: TextStyle,
        colors: Palette,
    ) {
        val old = text
        text = next
        palette = colors
        renderer.restyle(next, colors)
        if (old !== next) old.close()
        // The strip is a row of the new cell, so the panes below it may move.
        layout()
        fit()
        invalidate()
    }

    /** Cuts the client area under the strip into every tab's viewports, a divider of one DIP between panes. */
    private fun layout() {
        // WM_SIZE arrives inside CreateWindowExW, before the window is assigned and the first tab made.
        if (tabs.isEmpty()) return
        val (width, height) = window.clientSize
        val top = stripHeight
        val divider = maxOf(1, scale.roundToInt())
        for (set in tabs) {
            for (v in set.tree.layout(width, maxOf(0, height - top), divider)) set[v.pane]?.viewport = v.copy(y = v.y + top)
        }
        updateStrip()
    }

    /** Tells each pane's session, the hidden tabs' too, its grid and cell pixels when either changed. */
    private fun fit() {
        allPanes.forEach { it.fit() }
    }

    override fun invalidate() {
        InvalidateRect(window.hwnd, null, 0)
    }

    override fun close() {
        // Stopped first, so no change is posted to a window on its way out.
        live?.close()
        tsf?.close()
        tsf = null
        settingsDialog?.close()
        settingsDialog = null
        tabs.forEach { it.close() }
        tabs.clear()
        selected = null
        stripQuads.close()
        chain?.close()
        chain = null
        window.close()
        renderer.close()
        text.close()
        fonts.close()
    }
}

/**
 * Every window of the process, each with its own panes; the process quits when the last one closes.
 * A closed window's GPU objects go at the next open or at the end, outside its own messages.
 */
private class AppWindows(
    private val gpu: Gpu,
) : AutoCloseable {
    private val open = ArrayList<App>()
    private val gone = ArrayList<App>()

    /** Shows a new window running the user's shell; a beep, and no window, when the shell cannot start. */
    fun open() {
        gone.forEach { it.close() }
        gone.clear()
        val app =
            App(gpu, quitOnClose = false, onNewWindow = ::open) {
                open.remove(it)
                gone += it
                if (open.isEmpty()) PostQuitMessage(0)
            }
        open += app
        app.window.show()
        try {
            app.start()
        } catch (_: PtyException) {
            app.window.close()
            MessageBeep(MB_OK.convert())
        }
    }

    override fun close() {
        (open + gone).forEach { it.close() }
        open.clear()
        gone.clear()
    }
}

/** Shows a window, runs the user's shell in it and every window's messages until the last closes; the process exits with their code. */
fun run(): Int {
    enablePerMonitorDpi()
    // A single-threaded apartment: UI Automation then calls the providers on this thread, where the
    // panes live. A failure leaves accessibility without a provider and changes nothing else.
    CoInitializeEx(null, COINIT_APARTMENTTHREADED)
    return Gpu.best().use { gpu ->
        AppWindows(gpu).use { windows ->
            windows.open()
            Window.runMessageLoop()
        }
    }
}

fun main() {
    kotlin.system.exitProcess(run())
}
