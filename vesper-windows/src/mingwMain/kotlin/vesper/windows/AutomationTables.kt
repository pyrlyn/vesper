package vesper.windows

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import platform.windows.BSTR
import platform.windows.SAFEARRAY
import platform.windows.VARIANT
import platform.windows.VT_UNKNOWN
import vesper.term.TextRange
import vesper.windows.uia.IRawElementProviderFragmentRootVtbl
import vesper.windows.uia.IRawElementProviderFragmentVtbl
import vesper.windows.uia.IRawElementProviderSimpleVtbl
import vesper.windows.uia.ITextProviderVtbl
import vesper.windows.uia.ITextRangeProviderVtbl
import vesper.windows.uia.ProviderOptions_ServerSideProvider
import vesper.windows.uia.ProviderOptions_UseComThreading
import vesper.windows.uia.SupportedTextSelection_Single
import vesper.windows.uia.UiaPoint
import vesper.windows.uia.UiaRect

/**
 * A range of a pane's text. It keeps the snapshot it was made from, so what a client reads stays
 * consistent while output goes on; the client asks the pane again to see new text.
 */
internal class RangeProvider(
    private val owner: PaneProvider,
    private val snapshot: TextSnapshot,
    private var range: TextRange,
) : ComObject(listOf(rangeFace)) {
    init {
        owner.addRef()
    }

    override fun freed() {
        owner.release()
    }

    private val text get() = snapshot.text

    fun copy(to: TextRange = range): COpaquePointer = RangeProvider(owner, snapshot, to).give(rangeFace)

    fun compare(other: RangeProvider): Boolean = other.owner === owner && other.range == range

    fun compareEndpoints(
        endpoint: TextEndpoint,
        other: RangeProvider,
        otherEndpoint: TextEndpoint,
    ): Int = range.compareEndpoints(endpoint, other.range, otherEndpoint)

    fun expand(unit: TextUnit) {
        range = text.expand(range, unit)
    }

    fun find(
        needle: String,
        backward: Boolean,
        ignoreCase: Boolean,
    ): COpaquePointer? = text.find(range, needle, backward, ignoreCase)?.let(::copy)

    /** Left, top, width and height of each row's part in turn, in screen pixels. */
    fun rectangles(): CPointer<SAFEARRAY> {
        val (left, top) = owner.root.origin()
        return doubles(snapshot.rectangles(range).flatMap { listOf(left + it.x, top + it.y, it.width, it.height) })
    }

    fun enclosing(): COpaquePointer = owner.share(simpleFace)

    fun read(maxLength: Int): BSTR = bstr(text.textOf(range, maxLength))

    fun move(
        unit: TextUnit,
        count: Int,
    ): Int = text.move(range, unit, count).also { range = it.range }.units

    fun moveEndpoint(
        endpoint: TextEndpoint,
        unit: TextUnit,
        count: Int,
    ): Int = text.moveEndpoint(range, endpoint, unit, count).also { range = it.range }.units

    fun moveEndpoint(
        endpoint: TextEndpoint,
        other: RangeProvider,
        otherEndpoint: TextEndpoint,
    ) {
        range = range.withEndpoint(endpoint, other.range.at(otherEndpoint))
    }

    /** Attribute [id] over the range, from the cell styles the snapshot copied. */
    fun attribute(
        id: Int,
        out: CPointer<VARIANT>,
    ) {
        val core = owner.root.core
        when (val result = snapshot.attributes?.get(range, id) ?: AttributeResult.Unsupported) {
            is AttributeResult.Value -> out.store(result.value)
            AttributeResult.Mixed -> out.storeReserved(core.mixed)
            AttributeResult.Unsupported -> out.storeReserved(core.notSupported)
        }
    }

    /** The first run inside the range whose characters all have [value] for attribute [id]; null for none or a value of a type the terminal never answers. */
    fun findAttribute(
        id: Int,
        value: CPointer<VARIANT>,
        backward: Boolean,
    ): COpaquePointer? {
        val wanted = value.load() ?: return null
        return snapshot.attributes?.find(range, id, wanted, backward)?.let(::copy)
    }

    /** Makes the range the terminal's selection; a range with no character clears it, as the caret has no selection. */
    fun select() = owner.select(snapshot.cellsOf(range))
}

// One of UI Automation's reserved values, which a client tells apart by its pointer.
private fun CPointer<VARIANT>.storeReserved(value: COpaquePointer?) {
    store(null)
    if (value == null) return
    pointed.punkVal = value.reinterpret()
    pointed.vt = VT_UNKNOWN.convert()
}

// Server side, and called on the window's thread by COM's rules: the panes are not thread-safe.
private val options = ProviderOptions_ServerSideProvider or ProviderOptions_UseComThreading

private fun range(self: COpaquePointer?): RangeProvider = ComObject.of(self) as RangeProvider

// A range a client hands back must be one of ours before it is taken apart.
private fun other(pointer: COpaquePointer?): RangeProvider =
    if (ComObject.carries(pointer, rangeFace)) range(pointer) else throw ComException("a range of another provider", HResult.INVALID_ARG)

private fun unitOf(id: Int): TextUnit = TextUnit.of(id) ?: throw ComException("text unit $id", HResult.INVALID_ARG)

private fun endpointOf(id: Int): TextEndpoint = TextEndpoint.of(id) ?: throw ComException("endpoint $id", HResult.INVALID_ARG)

private val simpleTable: IRawElementProviderSimpleVtbl =
    nativeHeap.alloc<IRawElementProviderSimpleVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        get_ProviderOptions = staticCFunction { _: COpaquePointer?, out: CPointer<UIntVar>? -> answerUInt(out) { options } }.reinterpret()
        GetPatternProvider =
            staticCFunction {
                self: COpaquePointer?,
                id: Int,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { fragment(self).pattern(id) }
            }.reinterpret()
        GetPropertyValue =
            staticCFunction { self: COpaquePointer?, id: Int, out: CPointer<VARIANT>? ->
                comCall {
                    val to = out.required()
                    to.store(null)
                    to.store(fragment(self).property(id))
                    HResult.OK
                }
            }.reinterpret()
        get_HostRawElementProvider =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { fragment(self).host() }
            }.reinterpret()
    }

private val fragmentTable: IRawElementProviderFragmentVtbl =
    nativeHeap.alloc<IRawElementProviderFragmentVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        Navigate =
            staticCFunction { self: COpaquePointer?, direction: UInt, out: CPointer<COpaquePointerVar>? ->
                answer(out) { fragment(self).navigate(direction)?.share(fragmentFace) }
            }.reinterpret()
        GetRuntimeId =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { fragment(self).runtimeId() }
            }.reinterpret()
        get_BoundingRectangle =
            staticCFunction { self: COpaquePointer?, out: CPointer<UiaRect>? ->
                comCall {
                    val to = out.required()
                    to.store(null)
                    to.store(fragment(self).bounds())
                    HResult.OK
                }
            }.reinterpret()
        GetEmbeddedFragmentRoots =
            staticCFunction { _: COpaquePointer?, out: CPointer<COpaquePointerVar>? -> answer(out) { null } }.reinterpret()
        SetFocus =
            staticCFunction { self: COpaquePointer? ->
                comCall {
                    fragment(self).focus()
                    HResult.OK
                }
            }.reinterpret()
        get_FragmentRoot =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { fragment(self).root.share(rootFace) }
            }.reinterpret()
    }

private val rootTable: IRawElementProviderFragmentRootVtbl =
    nativeHeap.alloc<IRawElementProviderFragmentRootVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        ElementProviderFromPoint =
            staticCFunction { self: COpaquePointer?, x: Double, y: Double, out: CPointer<COpaquePointerVar>? ->
                answer(out) { root(self).paneAt(x, y)?.share(fragmentFace) }
            }.reinterpret()
        GetFocus =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { root(self).focused()?.share(fragmentFace) }
            }.reinterpret()
    }

private val textTable: ITextProviderVtbl =
    nativeHeap.alloc<ITextProviderVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        // The core has one selection; with none, the caret is what a client reads as the selection.
        GetSelection =
            staticCFunction { self: COpaquePointer?, out: CPointer<COpaquePointerVar>? ->
                answer(out) { unknowns(listOf(pane(self).range { it.selection ?: it.caret })) }
            }.reinterpret()
        GetVisibleRanges =
            staticCFunction { self: COpaquePointer?, out: CPointer<COpaquePointerVar>? ->
                answer(out) { unknowns(listOf(pane(self).range { it.document })) }
            }.reinterpret()
        // A pane has no child elements.
        RangeFromChild =
            staticCFunction {
                _: COpaquePointer?,
                _: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { null }
            }.reinterpret()
        // A UiaPoint is 16 bytes, which the Windows x64 convention passes as a pointer to a copy.
        RangeFromPoint =
            staticCFunction { self: COpaquePointer?, point: CPointer<UiaPoint>?, out: CPointer<COpaquePointerVar>? ->
                answer(out) {
                    val at = point.required().pointed
                    pane(self).rangeAt(at.x, at.y)
                }
            }.reinterpret()
        get_DocumentRange =
            staticCFunction { self: COpaquePointer?, out: CPointer<COpaquePointerVar>? -> answer(out) { pane(self).range { it.document } } }
                .reinterpret()
        get_SupportedTextSelection =
            staticCFunction {
                _: COpaquePointer?,
                out: CPointer<UIntVar>?,
                ->
                answerUInt(out) { SupportedTextSelection_Single }
            }.reinterpret()
    }

private val rangeTable: ITextRangeProviderVtbl =
    nativeHeap.alloc<ITextRangeProviderVtbl>().apply {
        QueryInterface = unknownQuery.reinterpret()
        AddRef = unknownAddRef.reinterpret()
        Release = unknownRelease.reinterpret()
        Clone =
            staticCFunction { self: COpaquePointer?, out: CPointer<COpaquePointerVar>? -> answer(out) { range(self).copy() } }.reinterpret()
        Compare =
            staticCFunction { self: COpaquePointer?, with: COpaquePointer?, out: CPointer<IntVar>? ->
                answerInt(out) { if (range(self).compare(other(with))) 1 else 0 }
            }.reinterpret()
        CompareEndpoints =
            staticCFunction { self: COpaquePointer?, from: Int, with: COpaquePointer?, to: Int, out: CPointer<IntVar>? ->
                answerInt(out) { range(self).compareEndpoints(endpointOf(from), other(with), endpointOf(to)) }
            }.reinterpret()
        ExpandToEnclosingUnit =
            staticCFunction { self: COpaquePointer?, unit: Int ->
                comCall {
                    range(self).expand(unitOf(unit))
                    HResult.OK
                }
            }.reinterpret()
        // The VARIANT is 24 bytes, so it comes as a pointer.
        FindAttribute =
            staticCFunction {
                self: COpaquePointer?,
                id: Int,
                value: CPointer<VARIANT>?,
                backward: Int,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { range(self).findAttribute(id, value.required(), backward != 0) }
            }.reinterpret()
        // FindTextA: the cinterop reads the header with windows.h's FindText macro in force.
        FindTextA =
            staticCFunction { self: COpaquePointer?, needle: BSTR?, backward: Int, ignoreCase: Int, out: CPointer<COpaquePointerVar>? ->
                answer(out) { range(self).find(needle.text(), backward != 0, ignoreCase != 0) }
            }.reinterpret()
        GetAttributeValue =
            staticCFunction { self: COpaquePointer?, id: Int, out: CPointer<VARIANT>? ->
                comCall {
                    range(self).attribute(id, out.required())
                    HResult.OK
                }
            }.reinterpret()
        GetBoundingRectangles =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { range(self).rectangles() }
            }.reinterpret()
        GetEnclosingElement =
            staticCFunction {
                self: COpaquePointer?,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { range(self).enclosing() }
            }.reinterpret()
        GetText =
            staticCFunction {
                self: COpaquePointer?,
                maxLength: Int,
                out: CPointer<COpaquePointerVar>?,
                ->
                answer(out) { range(self).read(maxLength) }
            }.reinterpret()
        Move =
            staticCFunction { self: COpaquePointer?, unit: Int, count: Int, out: CPointer<IntVar>? ->
                answerInt(out) { range(self).move(unitOf(unit), count) }
            }.reinterpret()
        MoveEndpointByUnit =
            staticCFunction { self: COpaquePointer?, which: Int, unit: Int, count: Int, out: CPointer<IntVar>? ->
                answerInt(out) { range(self).moveEndpoint(endpointOf(which), unitOf(unit), count) }
            }.reinterpret()
        MoveEndpointByRange =
            staticCFunction { self: COpaquePointer?, which: Int, with: COpaquePointer?, to: Int ->
                comCall {
                    range(self).moveEndpoint(endpointOf(which), other(with), endpointOf(to))
                    HResult.OK
                }
            }.reinterpret()
        Select =
            staticCFunction { self: COpaquePointer? ->
                comCall {
                    range(self).select()
                    HResult.OK
                }
            }.reinterpret()
        // The terminal has one selection, so there is nothing to add to or take from.
        AddToSelection = staticCFunction { _: COpaquePointer? -> HResult.NOT_IMPLEMENTED }.reinterpret()
        RemoveFromSelection = staticCFunction { _: COpaquePointer? -> HResult.NOT_IMPLEMENTED }.reinterpret()
        // The terminal scrolls by the wheel and the keys, not at a client's request.
        ScrollIntoView = staticCFunction { _: COpaquePointer?, _: Int -> HResult.OK }.reinterpret()
        GetChildren =
            staticCFunction { _: COpaquePointer?, out: CPointer<COpaquePointerVar>? -> answer(out) { unknowns(emptyList()) } }.reinterpret()
    }

internal val simpleFace: ComInterface = ComInterface(interfaceId(0xd6dd68d1u, 0x86fdu, 0x4332u, 0x86669abedea2d24cuL), simpleTable.ptr)
internal val fragmentFace: ComInterface = ComInterface(interfaceId(0xf7063da8u, 0x8359u, 0x439cu, 0x9297bbc5299a7d87uL), fragmentTable.ptr)
internal val rootFace: ComInterface = ComInterface(interfaceId(0x620ce2a5u, 0xab8fu, 0x40a9u, 0x86cbde3c75599b58uL), rootTable.ptr)
internal val textFace: ComInterface = ComInterface(interfaceId(0x3589c92cu, 0x63f3u, 0x4367u, 0x99bbada653b77cf2uL), textTable.ptr)
internal val rangeFace: ComInterface = ComInterface(interfaceId(0x5347ad7bu, 0xc355u, 0x46f8u, 0xaff5909033582f63uL), rangeTable.ptr)
