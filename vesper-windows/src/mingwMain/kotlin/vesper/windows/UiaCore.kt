package vesper.windows

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.BSTR
import platform.windows.GetProcAddress
import platform.windows.HMODULE
import platform.windows.HWND
import platform.windows.LOAD_LIBRARY_SEARCH_SYSTEM32
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.LoadLibraryExW
import platform.windows.SAFEARRAY
import platform.windows.SafeArrayAccessData
import platform.windows.SafeArrayCreateVector
import platform.windows.SafeArrayUnaccessData
import platform.windows.SysAllocStringLen
import platform.windows.SysStringLen
import platform.windows.VARIANT
import platform.windows.VARIANT_TRUE
import platform.windows.VT_BOOL
import platform.windows.VT_BSTR
import platform.windows.VT_EMPTY
import platform.windows.VT_I4
import platform.windows.VT_R8
import platform.windows.VT_UNKNOWN
import platform.windows.WPARAM

private const val E_OUTOFMEMORY = 0x8007000EL.toInt()

/**
 * The functions of UIAutomationCore.dll the providers call. Kotlin/Native's mingw sysroot has no
 * import library for it, so they are looked up; [loaded] is null where that fails, and the window
 * then answers WM_GETOBJECT as it would without a provider.
 */
internal class UiaCore private constructor(
    module: HMODULE,
) {
    private val returnProvider =
        module.named<CFunction<(HWND?, WPARAM, LPARAM, COpaquePointer?) -> LRESULT>>("UiaReturnRawElementProvider")
    private val hostFromHwnd = module.named<CFunction<(HWND?, CPointer<COpaquePointerVar>?) -> Int>>("UiaHostProviderFromHwnd")
    private val disconnect = module.named<CFunction<(COpaquePointer?) -> Int>>("UiaDisconnectProvider")
    private val notSupportedValue = module.named<CFunction<(CPointer<COpaquePointerVar>?) -> Int>>("UiaGetReservedNotSupportedValue")
    private val mixedValue = module.named<CFunction<(CPointer<COpaquePointerVar>?) -> Int>>("UiaGetReservedMixedAttributeValue")
    private val raise = module.named<CFunction<(COpaquePointer?, Int) -> Int>>("UiaRaiseAutomationEvent")
    private val clientsListening = module.named<CFunction<() -> Int>>("UiaClientsAreListening")

    /** WM_GETOBJECT's answer for [provider]; a null provider tells UI Automation the window's is going. */
    fun returnProvider(
        hwnd: HWND,
        wParam: WPARAM,
        lParam: LPARAM,
        provider: COpaquePointer?,
    ): LRESULT = returnProvider.invoke(hwnd, wParam, lParam, provider)

    /** The provider Windows gives every window, which supplies the window's own name, frame and patterns. */
    fun hostProvider(hwnd: HWND): COpaquePointer? =
        memScoped {
            val out = alloc<COpaquePointerVar>()
            checkHr(hostFromHwnd.invoke(hwnd, out.ptr), "UiaHostProviderFromHwnd")
            out.value
        }

    /** Drops the references clients hold on [provider], whose element has gone. */
    fun disconnect(provider: COpaquePointer) {
        disconnect.invoke(provider)
    }

    /** The value that answers an attribute the terminal does not report; the core keeps it alive, so it is not released. */
    val notSupported: COpaquePointer? by lazy { reserved(notSupportedValue) }

    /** The value that answers an attribute a range's characters differ in; kept alive by the core too. */
    val mixed: COpaquePointer? by lazy { reserved(mixedValue) }

    /** Whether any client listens for any event, so a host skips the work of finding out what changed. */
    val listening: Boolean get() = clientsListening.invoke() != 0

    /** Tells the listening clients event [id] happened on [provider]; a failure is theirs, not the window's. */
    fun raise(
        provider: COpaquePointer,
        id: Int,
    ) {
        raise.invoke(provider, id)
    }

    private fun reserved(get: CPointer<CFunction<(CPointer<COpaquePointerVar>?) -> Int>>): COpaquePointer? =
        memScoped {
            val out = alloc<COpaquePointerVar>()
            if (get.invoke(out.ptr) < 0) null else out.value
        }

    companion object {
        // From System32 only: the DLL is no KnownDLL, so the default search would try the app's folder first.
        val loaded: UiaCore? by lazy {
            val module = LoadLibraryExW("UIAutomationCore.dll", null, LOAD_LIBRARY_SEARCH_SYSTEM32.convert())
            module?.let { runCatching { UiaCore(it) }.getOrNull() }
        }
    }
}

private fun <T : CFunction<*>> HMODULE.named(name: String): CPointer<T> =
    GetProcAddress(this, name)?.reinterpret() ?: throw ComException("GetProcAddress($name)", HResult.FAIL)

/** [text] as a BSTR, which the caller (a client, through COM) frees. */
internal fun bstr(text: String): BSTR =
    SysAllocStringLen(text.wcstr, text.length.convert()) ?: throw ComException("SysAllocStringLen", E_OUTOFMEMORY)

/** A client's BSTR as text, by its length rather than up to a NUL; null reads as empty. */
internal fun BSTR?.text(): String {
    val from = this ?: return ""
    return CharArray(SysStringLen(from).toInt()) { from[it].toInt().toChar() }.concatToString()
}

private fun safeArray(
    type: UInt,
    count: Int,
    fill: (COpaquePointer) -> Unit,
): CPointer<SAFEARRAY> {
    val array = SafeArrayCreateVector(type.convert(), 0, count.convert()) ?: throw ComException("SafeArrayCreateVector", E_OUTOFMEMORY)
    if (count > 0) {
        memScoped {
            val data = alloc<COpaquePointerVar>()
            checkHr(SafeArrayAccessData(array, data.ptr), "SafeArrayAccessData")
            try {
                fill(data.value!!)
            } finally {
                SafeArrayUnaccessData(array)
            }
        }
    }
    return array
}

/** A SAFEARRAY of interface pointers, which takes over the reference each one carries. */
internal fun unknowns(pointers: List<COpaquePointer>): CPointer<SAFEARRAY> =
    safeArray(VT_UNKNOWN, pointers.size) { data -> pointers.forEachIndexed { i, p -> data.reinterpret<COpaquePointerVar>()[i] = p } }

internal fun doubles(values: List<Double>): CPointer<SAFEARRAY> =
    safeArray(VT_R8, values.size) { data -> values.forEachIndexed { i, v -> data.reinterpret<DoubleVar>()[i] = v } }

internal fun ints(values: List<Int>): CPointer<SAFEARRAY> =
    safeArray(VT_I4, values.size) { data -> values.forEachIndexed { i, v -> data.reinterpret<IntVar>()[i] = v } }

/** A client's VARIANT as an Int, Double, Boolean or String; null for any other type. */
internal fun CPointer<VARIANT>.load(): Any? {
    val variant = pointed
    return when (variant.vt.toUInt()) {
        VT_I4 -> variant.lVal
        VT_R8 -> variant.dblVal
        VT_BOOL -> variant.boolVal.toInt() != 0
        VT_BSTR -> variant.bstrVal.text()
        else -> null
    }
}

/** Stores [value] (an Int, Double, Boolean or String, or null for none) in a VARIANT a client passed. */
internal fun CPointer<VARIANT>.store(value: Any?) {
    val variant = pointed
    when (value) {
        is Int -> {
            variant.vt = VT_I4.convert()
            variant.lVal = value
        }

        is Double -> {
            variant.vt = VT_R8.convert()
            variant.dblVal = value
        }

        is Boolean -> {
            variant.vt = VT_BOOL.convert()
            variant.boolVal = if (value) VARIANT_TRUE else 0
        }

        is String -> {
            variant.bstrVal = bstr(value)
            variant.vt = VT_BSTR.convert()
        }

        else -> {
            variant.vt = VT_EMPTY.convert()
        }
    }
}
