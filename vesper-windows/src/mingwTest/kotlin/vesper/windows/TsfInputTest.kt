package vesper.windows

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.posix._GUID
import platform.windows.COINIT_APARTMENTTHREADED
import platform.windows.CoInitializeEx
import platform.windows.CoUninitialize
import platform.windows.GetDesktopWindow
import platform.windows.HWND
import platform.windows.RECT
import platform.windows.VARIANT
import platform.windows.VT_EMPTY
import platform.windows.VT_I4
import vesper.term.PreeditClause
import vesper.windows.tsf.ITfContextOwnerCompositionSink
import vesper.windows.tsf.TS_SS_NOHIDDENTEXT
import vesper.windows.tsf.TS_SS_TRANSITORY
import vesper.windows.tsf.TS_STATUS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// ITfContextOwner's methods by their place in its vtable, which the mingw header does not declare.
private const val GET_ACP_FROM_POINT = 3
private const val GET_TEXT_EXT = 4
private const val GET_SCREEN_EXT = 5
private const val GET_STATUS = 6
private const val GET_WND = 7
private const val GET_ATTRIBUTE = 8

private class RecordingClient(
    override val hwnd: HWND,
) : TsfClient {
    val preedits = ArrayList<String>()

    override fun compositionBox() = PixelRect(130.0, 90.0, 60.0, 20.0)

    override fun viewport() = PixelRect(100.0, 50.0, 800.0, 600.0)

    override fun preedit(
        text: String,
        caret: Int,
        clauses: List<PreeditClause>,
    ) {
        preedits += text
    }

    override fun commit(text: String) {}
}

private inline fun <reified F : Function<*>> COpaquePointer.slot(index: Int): CPointer<CFunction<F>> =
    reinterpret<COpaquePointerVar>()[0]!!.reinterpret<COpaquePointerVar>()[index]!!.reinterpret()

private val RECT.edges get() = listOf(left, top, right, bottom)

class TsfInputTest {
    @Test
    fun theContextOwnerAnswersTsfAndCountsCompositions() {
        // The window's thread is a single-threaded apartment, as TSF needs; the test's is made one.
        CoInitializeEx(null, COINIT_APARTMENTTHREADED.convert())
        try {
            val client = RecordingClient(assertNotNull(GetDesktopWindow()))
            val tsf = assertNotNull(TsfInput.start(client), "TSF did not start")
            try {
                val owner = tsf.pointer(ownerFace)
                memScoped {
                    val window = alloc<COpaquePointerVar>()
                    assertEquals(HResult.OK, owner.slot<(COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>(GET_WND)(owner, window.ptr))
                    assertEquals(client.hwnd, window.value)

                    val status = alloc<TS_STATUS>()
                    assertEquals(HResult.OK, owner.slot<(COpaquePointer?, CPointer<TS_STATUS>?) -> Int>(GET_STATUS)(owner, status.ptr))
                    assertEquals((TS_SS_TRANSITORY or TS_SS_NOHIDDENTEXT).toUInt(), status.dwStaticFlags, "no text kept, no markup")

                    val box = alloc<RECT>()
                    val clipped = alloc<IntVar>()
                    clipped.value = 1
                    val textExt = owner.slot<(COpaquePointer?, Int, Int, CPointer<RECT>?, CPointer<IntVar>?) -> Int>(GET_TEXT_EXT)
                    assertEquals(HResult.OK, textExt(owner, 0, 1, box.ptr, clipped.ptr))
                    assertEquals(listOf(130, 90, 190, 110), box.edges, "the composition box, whatever range is asked")
                    assertEquals(0, clipped.value)

                    assertEquals(HResult.OK, owner.slot<(COpaquePointer?, CPointer<RECT>?) -> Int>(GET_SCREEN_EXT)(owner, box.ptr))
                    assertEquals(listOf(100, 50, 900, 650), box.edges)

                    val value = alloc<VARIANT>()
                    value.vt = VT_I4.convert()
                    val attribute = owner.slot<(COpaquePointer?, CPointer<_GUID>?, CPointer<VARIANT>?) -> Int>(GET_ATTRIBUTE)
                    assertEquals(HResult.OK, attribute(owner, null, value.ptr))
                    assertEquals(VT_EMPTY, value.vt.toUInt(), "no attribute is supported")

                    val fromPoint = owner.slot<(COpaquePointer?, COpaquePointer?, UInt, CPointer<IntVar>?) -> Int>(GET_ACP_FROM_POINT)
                    assertEquals(HResult.NOT_IMPLEMENTED, fromPoint(owner, null, 0u, null))
                }

                val sink = query<ITfContextOwnerCompositionSink>(owner, compositionFace.id, "QueryInterface(composition sink)")
                assertEquals(tsf.pointer(compositionFace), sink, "one object behind every interface")
                release(sink)
                val sinks = sink.pointed.lpVtbl!!.pointed

                tsf.unfocus()
                assertEquals(emptyList(), client.preedits, "nothing open, nothing to clear")

                memScoped {
                    val accept = alloc<IntVar>()
                    assertEquals(HResult.OK, sinks.OnStartComposition!!(sink, null, accept.ptr))
                    assertEquals(1, accept.value)
                }
                assertTrue(tsf.composing)
                assertTrue(tsf.intercept(0xE5), "VK_PROCESSKEY is the input method's")
                assertFalse(tsf.intercept(0x41))

                tsf.unfocus()
                assertFalse(tsf.composing, "a lost focus ends the composition")
                assertEquals(listOf(""), client.preedits, "and clears its text")

                memScoped { sinks.OnStartComposition!!(sink, null, alloc<IntVar>().ptr) }
                assertEquals(HResult.OK, sinks.OnEndComposition!!(sink, null))
                assertFalse(tsf.composing)
            } finally {
                tsf.close()
            }
        } finally {
            CoUninitialize()
        }
    }
}
