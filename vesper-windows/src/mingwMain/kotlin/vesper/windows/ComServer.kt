package vesper.windows

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.get
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import platform.posix._GUID
import platform.posix.memcmp
import kotlin.concurrent.AtomicInt

/** The HRESULTs the COM objects written here answer with. */
internal object HResult {
    const val OK: Int = 0
    const val NOT_IMPLEMENTED: Int = 0x80004001L.toInt()
    const val NO_INTERFACE: Int = 0x80004002L.toInt()
    const val POINTER: Int = 0x80004003L.toInt()
    const val FAIL: Int = 0x80004005L.toInt()
    const val INVALID_ARG: Int = 0x80070057L.toInt()

    /** UIA_E_ELEMENTNOTAVAILABLE: the element a client holds has gone, with its pane or window. */
    const val ELEMENT_NOT_AVAILABLE: Int = 0x80040201L.toInt()
}

private val unknownId = interfaceId(0u, 0u, 0u, 0xC000000000000046uL)

private fun sameId(
    a: CPointer<_GUID>,
    b: CPointer<_GUID>,
): Boolean = memcmp(a, b, 16u) == 0

/** One interface a [ComObject] answers: its id and the vtable its pointer carries. */
internal class ComInterface(
    val id: CPointer<_GUID>,
    val vtable: COpaquePointer,
)

/**
 * A COM object written in Kotlin. Each of its interfaces gets a block of two pointers, the vtable
 * and a stable reference to this object, so a call through any of them finds its way back here.
 * The count is COM's: the blocks go when the last reference does.
 */
internal abstract class ComObject(
    private val interfaces: List<ComInterface>,
) {
    private val references = AtomicInt(1)
    private val self = StableRef.create(this)
    private val blocks =
        interfaces.map { face ->
            nativeHeap.allocArray<COpaquePointerVar>(2).also {
                it[0] = face.vtable
                it[1] = self.asCPointer()
            }
        }

    /**
     * The pointer for [id] with a new reference, or null when there is none. The first interface
     * stands for IUnknown too, so every pointer asked for IUnknown gives the same one, as COM's
     * identity rule needs.
     */
    fun query(id: CPointer<_GUID>): COpaquePointer? {
        val at = if (sameId(id, unknownId)) 0 else interfaces.indexOfFirst { sameId(it.id, id) }
        if (at < 0) return null
        addRef()
        return blocks[at]
    }

    /** [face]'s pointer with a new reference, which whoever receives it releases. */
    fun share(face: ComInterface): COpaquePointer = query(face.id)!!

    /** [face]'s pointer for a new object, handing over the reference it was made with. */
    fun give(face: ComInterface): COpaquePointer = share(face).also { release() }

    /** [face]'s pointer without a reference, for a call that does not keep it. */
    fun pointer(face: ComInterface): COpaquePointer = blocks[interfaces.indexOf(face)]

    fun addRef(): Int = references.incrementAndGet()

    fun release(): Int {
        val left = references.decrementAndGet()
        if (left == 0) {
            freed()
            blocks.forEach { nativeHeap.free(it.rawValue) }
            self.dispose()
        }
        return left
    }

    /** The last reference has gone: the object lets go of the references it holds. */
    protected open fun freed() {}

    companion object {
        /** The object behind one of its interface pointers. */
        fun of(pointer: COpaquePointer?): ComObject =
            pointer!!
                .reinterpret<COpaquePointerVar>()[1]!!
                .asStableRef<ComObject>()
                .get()

        /**
         * Whether [pointer], which a client handed in, is one of ours carrying [face]'s vtable. A
         * client may pass any object, so it is checked before it is taken apart.
         */
        fun carries(
            pointer: COpaquePointer?,
            face: ComInterface,
        ): Boolean = pointer != null && pointer.reinterpret<COpaquePointerVar>()[0] == face.vtable
    }
}

/** Runs a COM method's body; an exception becomes its HRESULT, as none may unwind into the caller. */
internal inline fun comCall(body: () -> Int): Int =
    try {
        body()
    } catch (e: ComException) {
        e.hresult
    } catch (_: Throwable) {
        HResult.FAIL
    }

/** An out parameter the caller must pass; E_POINTER when it did not. */
internal fun <T : CPointed> CPointer<T>?.required(): CPointer<T> = this ?: throw ComException("an out parameter", HResult.POINTER)

// IUnknown's three methods, the same for every object; each vtable starts with them.
internal val unknownQuery =
    staticCFunction { self: COpaquePointer?, id: CPointer<_GUID>?, out: CPointer<COpaquePointerVar>? ->
        comCall {
            val to = out.required()
            val found = id?.let { ComObject.of(self).query(it) }
            to[0] = found
            if (found == null) HResult.NO_INTERFACE else HResult.OK
        }
    }

internal val unknownAddRef = staticCFunction { self: COpaquePointer? -> ComObject.of(self).addRef().toUInt() }

internal val unknownRelease = staticCFunction { self: COpaquePointer? -> ComObject.of(self).release().toUInt() }
