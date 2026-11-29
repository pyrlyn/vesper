package vesper.windows

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.posix._GUID
import platform.windows.CLSCTX_INPROC_SERVER
import platform.windows.CoCreateInstance
import platform.windows.HWND
import platform.windows.RECT
import platform.windows.VARIANT
import platform.windows.VariantClear
import vesper.input.isInputMethodKey
import vesper.term.PreeditClause
import vesper.windows.tsf.IEnumTfRanges
import vesper.windows.tsf.ITfCategoryMgr
import vesper.windows.tsf.ITfContext
import vesper.windows.tsf.ITfContextOwnerCompositionServices
import vesper.windows.tsf.ITfContextOwnerCompositionSinkVtbl
import vesper.windows.tsf.ITfContextOwnerServices
import vesper.windows.tsf.ITfDisplayAttributeInfo
import vesper.windows.tsf.ITfDisplayAttributeMgr
import vesper.windows.tsf.ITfDocumentMgr
import vesper.windows.tsf.ITfEditSessionVtbl
import vesper.windows.tsf.ITfProperty
import vesper.windows.tsf.ITfRange
import vesper.windows.tsf.ITfSource
import vesper.windows.tsf.ITfTextEditSinkVtbl
import vesper.windows.tsf.ITfThreadMgrEx
import vesper.windows.tsf.TF_AE_START
import vesper.windows.tsf.TF_ANCHOR_END
import vesper.windows.tsf.TF_ANCHOR_START
import vesper.windows.tsf.TF_DEFAULT_SELECTION
import vesper.windows.tsf.TF_DISPLAYATTRIBUTE
import vesper.windows.tsf.TF_ES_ASYNC
import vesper.windows.tsf.TF_ES_READWRITE
import vesper.windows.tsf.TF_ES_SYNC
import vesper.windows.tsf.TF_HALTCOND
import vesper.windows.tsf.TF_INVALID_COOKIE
import vesper.windows.tsf.TF_POPF_ALL
import vesper.windows.tsf.TF_SELECTION
import vesper.windows.tsf.TF_TF_MOVESTART
import vesper.windows.tsf.TS_SS_NOHIDDENTEXT
import vesper.windows.tsf.TS_SS_TRANSITORY
import vesper.windows.tsf.TS_STATUS
import kotlin.math.roundToInt

/** What the terminal answers the input method, and what it does with the composition. */
internal interface TsfClient {
    /** The window the input method's candidate list belongs to. */
    val hwnd: HWND

    /** The composing text's cells in screen pixels: where the candidate window goes. */
    fun compositionBox(): PixelRect

    /** The terminal's visible area in screen pixels. */
    fun viewport(): PixelRect

    /** The composing text changed, empty when there is none; [caret] and [clauses] are UTF-16 offsets into it. */
    fun preedit(
        text: String,
        caret: Int,
        clauses: List<PreeditClause>,
    )

    /** Text the input method finished. */
    fun commit(text: String)
}

/**
 * Text Services Framework for the terminal, the way Windows Terminal does it (`src/tsf/Implementation.cpp`
 * in microsoft/terminal): the terminal owns a TSF context but keeps no text store, as it has no document
 * to answer for. The input method composes inside the context; an edit session reads the composition
 * back and [CompositionSplit] divides it into what is sent and what is shown. Every call comes on the
 * window's thread.
 */
internal class TsfInput private constructor(
    private val client: TsfClient,
) : ComObject(listOf(ownerFace, compositionFace, editSinkFace, sessionFace)) {
    private val tracker = CompositionTracker()
    private var threadMgr: CPointer<ITfThreadMgrEx>? = null
    private var documentMgr: CPointer<ITfDocumentMgr>? = null
    private var context: CPointer<ITfContext>? = null
    private var source: CPointer<ITfSource>? = null

    // Made on the first composition that marks its text, and kept: a lookup per key would be a call into COM for each.
    private var categories: CPointer<ITfCategoryMgr>? = null
    private var displays: CPointer<ITfDisplayAttributeMgr>? = null
    private var clientId = 0u
    private var ownerCookie = TF_INVALID_COOKIE
    private var editCookie = TF_INVALID_COOKIE
    private var activated = false
    private var pushed = false
    private var associated = false
    private var requested = false
    private var closed = false

    /** A composition is open: the keys it takes and the characters it makes are not the terminal's. */
    val composing: Boolean get() = tracker.active

    private fun activate() =
        memScoped {
            val manager =
                create<ITfThreadMgrEx>(threadManagerClass, threadManagerExId)
                    ?: throw ComException("CoCreateInstance(CLSID_TF_ThreadMgr)", HResult.FAIL)
            threadMgr = manager
            val id = alloc<UIntVar>()
            checkHr(manager.v.ActivateEx!!(manager, id.ptr, ACTIVATION_FLAGS), "ITfThreadMgrEx::ActivateEx")
            clientId = id.value
            activated = true

            val document = alloc<CPointerVar<ITfDocumentMgr>>()
            checkHr(manager.v.CreateDocumentMgr!!(manager, document.ptr), "ITfThreadMgr::CreateDocumentMgr")
            val documents = document.value!!
            documentMgr = documents

            val created = alloc<CPointerVar<ITfContext>>()
            val cookie = alloc<UIntVar>()
            checkHr(
                documents.v.CreateContext!!(documents, clientId, 0u, pointer(compositionFace).reinterpret(), created.ptr, cookie.ptr),
                "ITfDocumentMgr::CreateContext",
            )
            val made = created.value!!
            context = made

            val sinks = query<ITfSource>(made, sourceId, "ITfContext::QueryInterface(ITfSource)")
            source = sinks
            checkHr(sinks.v.AdviseSink!!(sinks, ownerFace.id, pointer(ownerFace).reinterpret(), cookie.ptr), "ITfSource::AdviseSink(owner)")
            ownerCookie = cookie.value
            checkHr(
                sinks.v.AdviseSink!!(sinks, editSinkFace.id, pointer(editSinkFace).reinterpret(), cookie.ptr),
                "ITfSource::AdviseSink(edit)",
            )
            editCookie = cookie.value

            checkHr(documents.v.Push!!(documents, made), "ITfDocumentMgr::Push")
            pushed = true
        }

    // A call below that fails is dropped: the next focus or composition starts afresh.

    /** The window has the keyboard: TSF sends composition to this context. */
    fun focus() {
        val manager = threadMgr ?: return
        val documents = documentMgr ?: return
        if (!associated) {
            memScoped {
                val previous = alloc<CPointerVar<ITfDocumentMgr>>()
                associated = manager.v.AssociateFocus!!(manager, client.hwnd, documents, previous.ptr) >= 0
                release(previous.value)
            }
        }
        manager.v.SetFocus!!(manager, documents)
    }

    /** The window lost the keyboard: a composition left open is ended, and its text is shown no more. */
    fun unfocus() {
        if (!tracker.active && !tracker.pending) return
        tracker.reset()
        client.preedit("", 0, emptyList())
        ask<ITfContextOwnerCompositionServices>(compositionServicesId) { it.v.TerminateComposition!!(it, null) }
    }

    /** The text moved on screen: the input method asks for the composition box again and moves its candidate window. */
    fun layoutChanged() {
        if (tracker.active) ask<ITfContextOwnerServices>(ownerServicesId) { it.v.OnLayoutChange!!(it) }
    }

    // Calls [call] with another of the context's interfaces; nothing when it has none.
    private inline fun <reified T : CPointed> ask(
        id: CPointer<_GUID>,
        call: (CPointer<T>) -> Unit,
    ) {
        val made = context ?: return
        val asked =
            try {
                query<T>(made, id, "ITfContext::QueryInterface")
            } catch (_: ComException) {
                return
            }
        try {
            call(asked)
        } finally {
            release(asked)
        }
    }

    /**
     * First thing for a key: true when the key is the input method's and says nothing to the terminal.
     * Otherwise a finished composition is read first, so the text the key committed goes out before the
     * key does: Enter reaches the window at once while TSF hands over the text a moment later.
     */
    fun intercept(vk: Int): Boolean {
        if (isInputMethodKey(vk)) return true
        if (tracker.pending && !tracker.active) editSession(TF_ES_READWRITE or TF_ES_SYNC)
        return false
    }

    // The session may only be asked for once the sink call that allows it has returned, hence async.
    private fun request() {
        if (!requested) requested = editSession(TF_ES_READWRITE or TF_ES_ASYNC)
    }

    private fun editSession(flags: Int): Boolean =
        memScoped {
            val made = context ?: return false
            val result = alloc<IntVar>()
            made.v.RequestEditSession!!(made, clientId, pointer(sessionFace).reinterpret(), flags.convert(), result.ptr) >= 0 &&
                result.value >= 0
        }

    // Everything is read from the context as it is now, so a late or repeated session is harmless.
    private fun read(ec: UInt): Unit =
        memScoped {
            requested = false
            tracker.read()
            val made = context ?: return
            val whole = start(ec, made)
            val split: CompositionSplit
            val marked: List<Triple<Int, Int, Int>>
            try {
                val moved = alloc<IntVar>()
                checkHr(whole.v.ShiftEnd!!(whole, ec, Int.MAX_VALUE, moved.ptr, null), "ITfRange::ShiftEnd")
                val runs = ArrayList<Pair<String, Boolean>>()
                eachRange(ec, made, composingProperty, whole) { property, range ->
                    val value = alloc<VARIANT>()
                    checkHr(property.v.GetValue!!(property, ec, range, value.ptr), "ITfProperty::GetValue")
                    val composing = (value.ptr.load() as? Int ?: 0) != 0
                    VariantClear(value.ptr)
                    runs += textOf(ec, range) to composing
                }
                marked = attributes(ec, made, whole)
                split = CompositionSplit.of(runs, caret(ec, made))
            } finally {
                release(whole)
            }
            if (split.finished.isNotEmpty()) {
                // Finished text leaves the context, so it is not read again as the start of the next composition.
                val done = start(ec, made)
                try {
                    val moved = alloc<IntVar>()
                    checkHr(done.v.ShiftEnd!!(done, ec, split.finished.length, moved.ptr, null), "ITfRange::ShiftEnd")
                    checkHr(done.v.SetText!!(done, ec, 0u, null, 0), "ITfRange::SetText")
                } finally {
                    release(done)
                }
            }
            client.preedit(split.active, split.caret, split.clauses(marked))
            if (split.finished.isNotEmpty()) client.commit(split.finished)
        }

    // Where the input method marked the text as input, converted or being converted, as (start, end,
    // TF_ATTR_*) in characters from the document's start. A failed lookup marks nothing: the text then
    // shows as one plain clause, which is also what an input method that marks nothing gets.
    private fun MemScope.attributes(
        ec: UInt,
        made: CPointer<ITfContext>,
        whole: CPointer<ITfRange>,
    ): List<Triple<Int, Int, Int>> {
        val found = ArrayList<Triple<Int, Int, Int>>()
        try {
            eachRange(ec, made, attributeProperty, whole) { property, range ->
                try {
                    val value = alloc<VARIANT>()
                    checkHr(property.v.GetValue!!(property, ec, range, value.ptr), "ITfProperty::GetValue")
                    val atom = value.ptr.load() as? Int
                    VariantClear(value.ptr)
                    val attribute = atom?.let { displayAttribute(it.toUInt()) }
                    if (attribute != null) {
                        found += Triple(position(ec, made, range, TF_ANCHOR_START), position(ec, made, range, TF_ANCHOR_END), attribute)
                    }
                } catch (_: ComException) {
                    // One range whose attribute TSF cannot name is left plain; the others still count.
                }
            }
        } catch (_: ComException) {
        }
        return found
    }

    // TF_DISPLAYATTRIBUTE.bAttr of the attribute a guid atom stands for; null when TSF cannot say.
    private fun displayAttribute(atom: UInt): Int? =
        memScoped {
            val names = categories ?: create<ITfCategoryMgr>(categoryClass, categoryManagerId)?.also { categories = it } ?: return null
            val looks = displays ?: create<ITfDisplayAttributeMgr>(displayClass, displayManagerId)?.also { displays = it } ?: return null
            val id = alloc<_GUID>()
            checkHr(names.v.GetGUID!!(names, atom, id.ptr), "ITfCategoryMgr::GetGUID")
            val info = alloc<CPointerVar<ITfDisplayAttributeInfo>>()
            val owner = alloc<_GUID>()
            checkHr(
                looks.v.GetDisplayAttributeInfo!!(looks, id.ptr, info.ptr, owner.ptr),
                "ITfDisplayAttributeMgr::GetDisplayAttributeInfo",
            )
            val found = info.value ?: return null
            try {
                val attribute = alloc<TF_DISPLAYATTRIBUTE>()
                checkHr(found.v.GetAttributeInfo!!(found, attribute.ptr), "ITfDisplayAttributeInfo::GetAttributeInfo")
                attribute.bAttr
            } finally {
                release(found)
            }
        }

    // The caret as a count of characters from the start of the document; past the end when there is none.
    private fun MemScope.caret(
        ec: UInt,
        made: CPointer<ITfContext>,
    ): Int {
        val selection = alloc<TF_SELECTION>()
        val count = alloc<UIntVar>()
        if (made.v.GetSelection!!(made, ec, TF_DEFAULT_SELECTION.convert(), 1u, selection.ptr, count.ptr) < 0 || count.value != 1u) {
            return Int.MAX_VALUE
        }
        val range = selection.range ?: return Int.MAX_VALUE
        try {
            return position(ec, made, range, if (selection.style.ase == TF_AE_START) TF_ANCHOR_START else TF_ANCHOR_END)
        } finally {
            release(range)
        }
    }

    /** Takes the context out of TSF and lets go of it; the object goes when TSF's references do. */
    fun close() {
        if (closed) return
        closed = true
        source?.let { sinks ->
            if (editCookie != TF_INVALID_COOKIE) sinks.v.UnadviseSink!!(sinks, editCookie)
            if (ownerCookie != TF_INVALID_COOKIE) sinks.v.UnadviseSink!!(sinks, ownerCookie)
        }
        val manager = threadMgr
        if (associated && manager != null) {
            memScoped {
                val previous = alloc<CPointerVar<ITfDocumentMgr>>()
                manager.v.AssociateFocus!!(manager, client.hwnd, null, previous.ptr)
                release(previous.value)
            }
        }
        documentMgr?.let { if (pushed) it.v.Pop!!(it, TF_POPF_ALL.convert()) }
        if (activated && manager != null) manager.v.Deactivate!!(manager)
        listOf(displays, categories, source, context, documentMgr, threadMgr).forEach { release(it) }
        displays = null
        categories = null
        source = null
        context = null
        documentMgr = null
        threadMgr = null
        release()
    }

    companion object {
        /** TSF for [client]'s window, or null when it cannot start: the window then runs without an input method. */
        fun start(client: TsfClient): TsfInput? {
            val input = TsfInput(client)
            return try {
                input.activate()
                input
            } catch (_: ComException) {
                input.close()
                null
            }
        }

        private fun of(self: COpaquePointer?): TsfInput = ComObject.of(self) as TsfInput

        internal val onStartComposition =
            staticCFunction { self: COpaquePointer?, _: COpaquePointer?, accept: CPointer<IntVar>? ->
                comCall {
                    of(self).tracker.started()
                    accept.required()[0] = 1
                    HResult.OK
                }
            }

        internal val onEndComposition =
            staticCFunction { self: COpaquePointer?, _: COpaquePointer? ->
                comCall {
                    val input = of(self)
                    if (input.tracker.ended()) input.request()
                    HResult.OK
                }
            }

        // While one composition is open every edit of it changes the text on show.
        internal val onEndEdit =
            staticCFunction { self: COpaquePointer?, _: COpaquePointer?, _: UInt, _: COpaquePointer? ->
                comCall {
                    val input = of(self)
                    if (input.tracker.onlyOne) input.request()
                    HResult.OK
                }
            }

        internal val doEditSession =
            staticCFunction { self: COpaquePointer?, ec: UInt ->
                comCall {
                    of(self).read(ec)
                    HResult.OK
                }
            }

        // The candidate window goes under the composing text whatever range is asked for.
        internal val getTextExt =
            staticCFunction { self: COpaquePointer?, _: Int, _: Int, rect: CPointer<RECT>?, clipped: CPointer<IntVar>? ->
                comCall {
                    rect.required().pointed.fill(of(self).client.compositionBox())
                    clipped.required()[0] = 0
                    HResult.OK
                }
            }

        internal val getScreenExt =
            staticCFunction { self: COpaquePointer?, rect: CPointer<RECT>? ->
                comCall {
                    rect.required().pointed.fill(of(self).client.viewport())
                    HResult.OK
                }
            }

        internal val getStatus =
            staticCFunction { _: COpaquePointer?, status: CPointer<TS_STATUS>? ->
                comCall {
                    val to = status.required().pointed
                    to.dwDynamicFlags = 0u
                    to.dwStaticFlags = STATIC_FLAGS
                    HResult.OK
                }
            }

        internal val getWnd =
            staticCFunction { self: COpaquePointer?, out: CPointer<COpaquePointerVar>? ->
                comCall {
                    out.required()[0] = of(self).client.hwnd
                    HResult.OK
                }
            }

        // No attribute is supported; an empty variant says so.
        internal val getAttribute =
            staticCFunction { _: COpaquePointer?, _: CPointer<_GUID>?, value: CPointer<VARIANT>? ->
                comCall {
                    value.required().store(null)
                    HResult.OK
                }
            }
    }
}

// TF_TMAE_CONSOLE makes the context behave like a console's: no interim characters for Korean, which
// would send half-finished syllables to the shell. The tip is not activated at once and the keyboard
// layout is left alone, as in conhost. Windows Terminal drops CONSOLE only for WPF, which vesper lacks.
// The flags are macros the cinterop does not carry.
private const val TF_TMAE_NOACTIVATETIP = 0x1u
private const val TF_TMAE_NOACTIVATEKEYBOARDLAYOUT = 0x20u
private const val TF_TMAE_CONSOLE = 0x40u
private val ACTIVATION_FLAGS = TF_TMAE_NOACTIVATETIP or TF_TMAE_NOACTIVATEKEYBOARDLAYOUT or TF_TMAE_CONSOLE

// TS_SS_TRANSITORY: finished text is not expected to stay in the document, which also makes TSF treat
// this like a legacy IME client that works. TS_SS_NOHIDDENTEXT: no markup.
private val STATIC_FLAGS = (TS_SS_TRANSITORY or TS_SS_NOHIDDENTEXT).toUInt()

private const val BATCH = 8
private const val TEXT_CHUNK = 128

// The class, interface and property ids are in no import library here, so they are spelled out from
// msctf.h (ITfContextOwner from the Windows SDK's, which the mingw one lacks).
private val threadManagerClass = interfaceId(0x529a9e6bu, 0x6587u, 0x4f23u, 0xab9e9c7d683e3c50uL)
private val categoryClass = interfaceId(0xa4b544a1u, 0x438du, 0x4b41u, 0x9325869523e2d6c7uL)
private val displayClass = interfaceId(0x3ce74de4u, 0x53d3u, 0x4d74u, 0x8b83431b3828ba53uL)
private val threadManagerExId = interfaceId(0x3e90ade3u, 0x7594u, 0x4cb0u, 0xbb5869628f5f458cuL)
private val categoryManagerId = interfaceId(0xc3acefb5u, 0xf69du, 0x4905u, 0x938ffcadcf4be830uL)
private val displayManagerId = interfaceId(0x8ded7393u, 0x5db1u, 0x475cu, 0x9e71a39111b0ff67uL)
private val sourceId = interfaceId(0x4ea48a35u, 0x60aeu, 0x446fu, 0x8fd6e6a8d82459f7uL)
private val compositionServicesId = interfaceId(0x86462810u, 0x593bu, 0x4916u, 0x976419c08e9ce110uL)
private val ownerServicesId = interfaceId(0xb23eb630u, 0x3e1cu, 0x11d3u, 0xa7450050040ab407uL)
private val composingProperty = interfaceId(0xe12ac060u, 0xaf15u, 0x11d2u, 0xafc500105a2799b5uL)
private val attributeProperty = interfaceId(0x34b45670u, 0x7526u, 0x11d2u, 0xa14700105a2799b5uL)

// ITfContextOwner is missing from the mingw header, so its vtable is the nine pointers of the SDK's.
private val ownerTable: CPointer<COpaquePointerVar> =
    nativeHeap.allocArray<COpaquePointerVar>(9).also {
        it[0] = unknownQuery
        it[1] = unknownAddRef
        it[2] = unknownRelease
        it[3] = staticCFunction { _: COpaquePointer?, _: COpaquePointer?, _: UInt, _: CPointer<IntVar>? -> HResult.NOT_IMPLEMENTED }
        it[4] = TsfInput.getTextExt
        it[5] = TsfInput.getScreenExt
        it[6] = TsfInput.getStatus
        it[7] = TsfInput.getWnd
        it[8] = TsfInput.getAttribute
    }

private val compositionTable =
    nativeHeap.alloc<ITfContextOwnerCompositionSinkVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        OnStartComposition = TsfInput.onStartComposition.reinterpret()
        OnUpdateComposition = staticCFunction { _: COpaquePointer?, _: COpaquePointer?, _: COpaquePointer? -> HResult.OK }.reinterpret()
        OnEndComposition = TsfInput.onEndComposition.reinterpret()
    }

private val editSinkTable =
    nativeHeap.alloc<ITfTextEditSinkVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        OnEndEdit = TsfInput.onEndEdit.reinterpret()
    }

private val sessionTable =
    nativeHeap.alloc<ITfEditSessionVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        DoEditSession = TsfInput.doEditSession.reinterpret()
    }

internal val ownerFace = ComInterface(interfaceId(0xaa80e80cu, 0x2021u, 0x11d2u, 0x93e00060b067b86euL), ownerTable)
internal val compositionFace = ComInterface(interfaceId(0x5f20aa40u, 0xb57au, 0x4f34u, 0x96ab3576f377cc79uL), compositionTable.ptr)
internal val editSinkFace = ComInterface(interfaceId(0x8127d409u, 0xccd3u, 0x4683u, 0x967ab43d5b482bf7uL), editSinkTable.ptr)
internal val sessionFace = ComInterface(interfaceId(0xaa80e803u, 0x2021u, 0x11d2u, 0x93e00060b067b86euL), sessionTable.ptr)

private fun RECT.fill(box: PixelRect) {
    left = box.x.roundToInt()
    top = box.y.roundToInt()
    right = (box.x + box.width).roundToInt()
    bottom = (box.y + box.height).roundToInt()
}

private inline fun <reified T : CPointed> create(
    type: CPointer<_GUID>,
    id: CPointer<_GUID>,
): CPointer<T>? =
    memScoped {
        val out = alloc<COpaquePointerVar>()
        if (CoCreateInstance(type, null, CLSCTX_INPROC_SERVER.convert(), id, out.ptr) < 0) null else out.value?.reinterpret()
    }

private fun MemScope.start(
    ec: UInt,
    made: CPointer<ITfContext>,
): CPointer<ITfRange> {
    val out = alloc<CPointerVar<ITfRange>>()
    checkHr(made.v.GetStart!!(made, ec, out.ptr), "ITfContext::GetStart")
    return out.value!!
}

// The characters from the start of the document to one end of [target].
private fun MemScope.position(
    ec: UInt,
    made: CPointer<ITfContext>,
    target: CPointer<ITfRange>,
    anchor: UInt,
): Int {
    val from = start(ec, made)
    try {
        val halt = alloc<TF_HALTCOND>()
        halt.pHaltRange = target
        halt.aHaltPos = anchor
        halt.dwFlags = 0u
        val moved = alloc<IntVar>()
        checkHr(from.v.ShiftEnd!!(from, ec, Int.MAX_VALUE, moved.ptr, halt.ptr), "ITfRange::ShiftEnd")
        return moved.value
    } finally {
        release(from)
    }
}

private fun MemScope.textOf(
    ec: UInt,
    range: CPointer<ITfRange>,
): String {
    val text = StringBuilder()
    val buffer = allocArray<UShortVar>(TEXT_CHUNK)
    val read = alloc<UIntVar>()
    do {
        read.value = 0u
        checkHr(range.v.GetText!!(range, ec, TF_TF_MOVESTART.convert(), buffer, TEXT_CHUNK.convert(), read.ptr), "ITfRange::GetText")
        for (i in 0 until minOf(read.value.toInt(), TEXT_CHUNK)) text.append(Char(buffer[i]))
    } while (read.value == TEXT_CHUNK.toUInt())
    return text.toString()
}

/** Calls [body] with [id]'s property and each of its ranges within [within], releasing each after. */
private fun MemScope.eachRange(
    ec: UInt,
    made: CPointer<ITfContext>,
    id: CPointer<_GUID>,
    within: CPointer<ITfRange>,
    body: (CPointer<ITfProperty>, CPointer<ITfRange>) -> Unit,
) {
    val out = alloc<CPointerVar<ITfProperty>>()
    checkHr(made.v.GetProperty!!(made, id, out.ptr), "ITfContext::GetProperty")
    val property = out.value!!
    try {
        val listed = alloc<CPointerVar<IEnumTfRanges>>()
        checkHr(property.v.EnumRanges!!(property, ec, listed.ptr, within), "ITfProperty::EnumRanges")
        val ranges = listed.value!!
        try {
            val batch = allocArray<CPointerVar<ITfRange>>(BATCH)
            val fetched = alloc<UIntVar>()
            do {
                fetched.value = 0u
                checkHr(ranges.v.Next!!(ranges, BATCH.convert(), batch, fetched.ptr), "IEnumTfRanges::Next")
                val count = minOf(fetched.value.toInt(), BATCH)
                for (i in 0 until count) {
                    val range = batch[i] ?: continue
                    try {
                        body(property, range)
                    } finally {
                        release(range)
                    }
                }
            } while (fetched.value == BATCH.toUInt())
        } finally {
            release(ranges)
        }
    } finally {
        release(property)
    }
}

// Each interface's vtable, for the calls above.
private val CPointer<ITfThreadMgrEx>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfDocumentMgr>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfContext>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfSource>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfRange>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfProperty>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<IEnumTfRanges>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfCategoryMgr>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfDisplayAttributeMgr>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfDisplayAttributeInfo>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfContextOwnerCompositionServices>.v get() = pointed.lpVtbl!!.pointed
private val CPointer<ITfContextOwnerServices>.v get() = pointed.lpVtbl!!.pointed
