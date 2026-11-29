package vesper.windows

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import platform.windows.ClientToScreen
import platform.windows.HWND
import platform.windows.POINT
import platform.windows.SAFEARRAY
import vesper.term.TextCell
import vesper.term.TextRange
import vesper.windows.uia.NavigateDirection_FirstChild
import vesper.windows.uia.NavigateDirection_LastChild
import vesper.windows.uia.NavigateDirection_NextSibling
import vesper.windows.uia.NavigateDirection_Parent
import vesper.windows.uia.NavigateDirection_PreviousSibling
import vesper.windows.uia.UiaAppendRuntimeId
import vesper.windows.uia.UiaRect

/** What the automation tree reads from a window: its panes, their text, the keyboard focus. */
internal interface AutomationSource {
    val hwnd: HWND

    /** The selected tab's panes, in reading order. */
    fun automationPanes(): List<PaneElement>

    /** The text [pane] shows now; null for a pane that has gone. */
    fun snapshot(pane: Int): TextSnapshot?

    /** Gives [pane] the keys. */
    fun focusPane(pane: Int)

    /** Selects [cells] of [pane] through its terminal; null clears its selection. */
    fun select(
        pane: Int,
        cells: Pair<TextCell, TextCell>?,
    )

    /** Whether the window has the keyboard focus. */
    val hasFocus: Boolean
}

// UIAutomationClient.h's ids, spelled out: that header is the client's side, which nothing else here needs.
internal const val TEXT_PATTERN = 10014
internal const val CONTROL_TYPE = 30003
internal const val NAME = 30005
private const val HAS_KEYBOARD_FOCUS = 30008
private const val IS_KEYBOARD_FOCUSABLE = 30009
private const val IS_ENABLED = 30010
internal const val AUTOMATION_ID = 30011
private const val CLASS_NAME = 30012
internal const val DOCUMENT_CONTROL = 50030
private const val FOCUS_CHANGED_EVENT = 20005
private const val TEXT_SELECTION_CHANGED_EVENT = 20014
private const val TEXT_CHANGED_EVENT = 20015

/** A fragment of the window's automation tree: the window itself or one of its panes. */
internal sealed class Fragment(
    interfaces: List<ComInterface>,
) : ComObject(interfaces) {
    abstract val root: RootProvider

    /** The provider of control pattern [id] with a reference, or null for one this element lacks. */
    open fun pattern(id: Int): COpaquePointer? = null

    /** Property [id]'s value (see [store]), or null to leave it to UI Automation's default. */
    open fun property(id: Int): Any? = null

    /** The provider of the window this element is, with a reference; null for an element inside it. */
    open fun host(): COpaquePointer? = null

    /** The element in [direction] (a NavigateDirection), or null for none or one the host answers. */
    abstract fun navigate(direction: UInt): Fragment?

    /** The element's runtime id; null for the root, which its window's handle identifies. */
    open fun runtimeId(): CPointer<SAFEARRAY>? = null

    /** The element's place in screen pixels; null for the root, whose host knows its frame. */
    open fun bounds(): PixelRect? = null

    open fun focus() {}
}

/**
 * The window in the automation tree, answered from WM_GETOBJECT. Windows' own provider for the
 * window (the host) supplies its name, frame and window patterns; this adds the panes of the
 * selected tab as its children. A pane keeps its provider while it stays in that tab.
 */
internal class RootProvider(
    source: AutomationSource,
    val core: UiaCore,
) : Fragment(listOf(simpleFace, fragmentFace, rootFace)) {
    private var source: AutomationSource? = source
    private val panes = HashMap<Int, PaneProvider>()
    private val focus = PaneFocusTracker()

    override val root: RootProvider get() = this

    /** The window; a client that calls after it closed is told the element is not available. */
    val window: AutomationSource get() = source ?: throw ComException("the window", HResult.ELEMENT_NOT_AVAILABLE)

    override fun host(): COpaquePointer? = core.hostProvider(window.hwnd)

    // The parent and the siblings are the host's.
    override fun navigate(direction: UInt): Fragment? {
        val elements = elements()
        val child =
            when (direction) {
                NavigateDirection_FirstChild -> elements.firstOrNull()
                NavigateDirection_LastChild -> elements.lastOrNull()
                else -> null
            }
        return child?.let { pane(it.pane) }
    }

    /** The selected tab's panes; the providers of panes no longer among them are let go. */
    fun elements(): List<PaneElement> {
        val now = window.automationPanes()
        val present = now.mapTo(HashSet()) { it.pane }
        panes.keys.filter { it !in present }.forEach { panes.remove(it)?.let(::drop) }
        return now
    }

    fun pane(id: Int): PaneProvider = panes.getOrPut(id) { PaneProvider(this, id) }

    /** The pane under the screen pixel ([x], [y]); null over the strip, a divider or outside. */
    fun paneAt(
        x: Double,
        y: Double,
    ): PaneProvider? {
        val (left, top) = origin()
        return elements().at(x - left, y - top)?.let { pane(it.pane) }
    }

    /** The pane with the keys, or null while the window does not have them. */
    fun focused(): PaneProvider? = if (window.hasFocus) elements().firstOrNull { it.focused }?.let { pane(it.pane) } else null

    /** The client area's top left in screen pixels, which the panes' bounds count from. */
    fun origin(): Pair<Double, Double> =
        memScoped {
            val corner = alloc<POINT>()
            ClientToScreen(window.hwnd, corner.ptr)
            corner.x.toDouble() to corner.y.toDouble()
        }

    /**
     * The window painted: a pane's text, selection or caret may have changed, or the keys moved to
     * another pane or came or went. Tells a listening client; nothing is read while none listens.
     */
    fun refresh() {
        val window = source ?: return
        val listening = core.listening
        val now = elements()
        now.forEach { pane(it.pane).raiseChanges(listening) }
        val announce = focus.observe(window.hasFocus, now.firstOrNull { it.focused }?.pane) ?: return
        if (listening) core.raise(pane(announce).pointer(simpleFace), FOCUS_CHANGED_EVENT)
    }

    /** The window has gone: clients are cut off from every element, and later calls fail as not available. */
    fun close() {
        panes.values.forEach(::drop)
        panes.clear()
        core.disconnect(pointer(simpleFace))
        source = null
    }

    private fun drop(pane: PaneProvider) {
        core.disconnect(pane.pointer(simpleFace))
        pane.release()
    }
}

/** One pane as a UI Automation text document. The text logic is [TextSnapshot]'s, which every runner tests. */
internal class PaneProvider(
    override val root: RootProvider,
    val pane: Int,
) : Fragment(listOf(simpleFace, fragmentFace, textFace)) {
    private val textChanges = TextChangeTracker()
    private val selectionMoves = SelectionTracker()

    init {
        root.addRef()
    }

    override fun freed() {
        root.release()
    }

    // The pane as the window lays it out now; not available once it closed or its tab was hidden.
    private fun element(): PaneElement =
        root.elements().firstOrNull { it.pane == pane } ?: throw ComException("pane $pane", HResult.ELEMENT_NOT_AVAILABLE)

    override fun pattern(id: Int): COpaquePointer? = if (id == TEXT_PATTERN) share(textFace) else null

    override fun property(id: Int): Any? =
        when (id) {
            CONTROL_TYPE -> DOCUMENT_CONTROL
            NAME -> element().name
            AUTOMATION_ID -> "pane-$pane"
            CLASS_NAME -> "TerminalPane"
            HAS_KEYBOARD_FOCUS -> element().focused && root.window.hasFocus
            IS_KEYBOARD_FOCUSABLE, IS_ENABLED -> true
            else -> null
        }

    override fun navigate(direction: UInt): Fragment? =
        when (direction) {
            NavigateDirection_Parent -> root
            NavigateDirection_NextSibling -> root.elements().sibling(pane, 1)?.let { root.pane(it.pane) }
            NavigateDirection_PreviousSibling -> root.elements().sibling(pane, -1)?.let { root.pane(it.pane) }
            else -> null
        }

    override fun runtimeId(): CPointer<SAFEARRAY> = ints(listOf(UiaAppendRuntimeId, pane))

    override fun bounds(): PixelRect {
        val (left, top) = root.origin()
        val b = element().bounds
        return b.copy(x = left + b.x, y = top + b.y)
    }

    override fun focus() = root.window.focusPane(pane)

    /** The pane's text now; each range a client gets keeps the one it was made from. */
    fun snapshot(): TextSnapshot = root.window.snapshot(pane) ?: throw ComException("pane $pane", HResult.ELEMENT_NOT_AVAILABLE)

    fun select(cells: Pair<TextCell, TextCell>?) = root.window.select(pane, cells)

    /** Raises TextChanged and TextSelectionChanged for what changed since the last paint; one snapshot serves both. */
    fun raiseChanges(listening: Boolean) {
        var taken: TextSnapshot? = null
        val now = { taken ?: root.window.snapshot(pane).also { taken = it } }
        // A pane whose program has not started has no text to report yet.
        val text = textChanges.observe(listening && now() != null) { now()!!.viewport.text }
        if (text != null) root.core.raise(pointer(simpleFace), TEXT_CHANGED_EVENT)
        val moved = selectionMoves.observe(listening && now() != null) { now()!!.let { it.selection ?: it.caret } }
        if (moved) root.core.raise(pointer(simpleFace), TEXT_SELECTION_CHANGED_EVENT)
    }

    /** A new range over a fresh snapshot, with its reference handed to the caller. */
    fun range(pick: (TextSnapshot) -> TextRange): COpaquePointer {
        val now = snapshot()
        return RangeProvider(this, now, pick(now)).give(rangeFace)
    }

    /** The range at the screen pixel ([x], [y]). */
    fun rangeAt(
        x: Double,
        y: Double,
    ): COpaquePointer {
        val (left, top) = root.origin()
        return range { it.rangeAt(x - left, y - top) }
    }
}

internal fun fragment(self: COpaquePointer?): Fragment = ComObject.of(self) as Fragment

internal fun root(self: COpaquePointer?): RootProvider = ComObject.of(self) as RootProvider

internal fun pane(self: COpaquePointer?): PaneProvider = ComObject.of(self) as PaneProvider

/** Clears an interface out parameter, then fills it from [body]: a failed call leaves it null, as COM wants. */
internal inline fun answer(
    out: CPointer<COpaquePointerVar>?,
    body: () -> COpaquePointer?,
): Int =
    comCall {
        val to = out.required()
        to[0] = null
        to[0] = body()
        HResult.OK
    }

internal inline fun answerInt(
    out: CPointer<IntVar>?,
    body: () -> Int,
): Int =
    comCall {
        val to = out.required()
        to[0] = 0
        to[0] = body()
        HResult.OK
    }

internal inline fun answerUInt(
    out: CPointer<UIntVar>?,
    body: () -> UInt,
): Int =
    comCall {
        out.required()[0] = body()
        HResult.OK
    }

/** Writes [bounds], empty for none, into a client's UiaRect. */
internal fun CPointer<UiaRect>.store(bounds: PixelRect?) {
    val rect = pointed
    rect.left = bounds?.x ?: 0.0
    rect.top = bounds?.y ?: 0.0
    rect.width = bounds?.width ?: 0.0
    rect.height = bounds?.height ?: 0.0
}
