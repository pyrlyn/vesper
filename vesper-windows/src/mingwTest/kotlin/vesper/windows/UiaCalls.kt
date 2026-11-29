package vesper.windows

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CStructVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.windows.SysFreeString
import platform.windows.VARIANT
import platform.windows.VT_BOOL
import platform.windows.VT_BSTR
import platform.windows.VT_I4
import vesper.windows.uia.IRawElementProviderFragmentVtbl
import vesper.windows.uia.IRawElementProviderSimpleVtbl
import vesper.windows.uia.ITextProviderVtbl
import vesper.windows.uia.ITextRangeProviderVtbl

// The calls a UI Automation client makes, through the vtables as the client would, for the tests.

private inline fun <reified T : CStructVar> COpaquePointer.vtable(): T = reinterpret<COpaquePointerVar>()[0]!!.reinterpret<T>().pointed

/** A call that hands back an interface pointer, which the test releases; null when it handed back none. */
private fun handedBack(
    call: String,
    body: (CPointer<COpaquePointerVar>) -> Int,
): COpaquePointer? =
    memScoped {
        val out = alloc<COpaquePointerVar>()
        checkHr(body(out.ptr), call)
        out.value
    }

/** [this] asked for another interface of its object. */
internal fun COpaquePointer.ask(face: ComInterface): COpaquePointer = query(this, face.id, "QueryInterface")

internal fun COpaquePointer.navigate(direction: UInt): COpaquePointer? =
    handedBack("Navigate") { vtable<IRawElementProviderFragmentVtbl>().Navigate!!(reinterpret(), direction, it.reinterpret()) }

internal fun COpaquePointer.pattern(id: Int): COpaquePointer? =
    handedBack("GetPatternProvider") { vtable<IRawElementProviderSimpleVtbl>().GetPatternProvider!!(reinterpret(), id, it.reinterpret()) }

/** A property as an Int, String or Boolean; null for one left to the default. */
internal fun COpaquePointer.property(id: Int): Any? =
    memScoped {
        val value = alloc<VARIANT>()
        checkHr(vtable<IRawElementProviderSimpleVtbl>().GetPropertyValue!!(reinterpret(), id, value.ptr), "GetPropertyValue")
        when (value.vt.toUInt()) {
            VT_I4 -> value.lVal
            VT_BOOL -> value.boolVal.toInt() != 0
            VT_BSTR -> value.bstrVal.text().also { SysFreeString(value.bstrVal) }
            else -> null
        }
    }

/** The HRESULT of asking for a property, for a call that is meant to fail. */
internal fun COpaquePointer.propertyResult(id: Int): Int =
    memScoped { vtable<IRawElementProviderSimpleVtbl>().GetPropertyValue!!(reinterpret(), id, alloc<VARIANT>().ptr) }

internal fun COpaquePointer.documentRange(): COpaquePointer =
    handedBack("get_DocumentRange") { vtable<ITextProviderVtbl>().get_DocumentRange!!(reinterpret(), it.reinterpret()) }!!

internal fun COpaquePointer.read(maxLength: Int = -1): String {
    val text = handedBack("GetText") { vtable<ITextRangeProviderVtbl>().GetText!!(reinterpret(), maxLength, it.reinterpret()) }
    return text?.reinterpret<UShortVar>().text().also { SysFreeString(text?.reinterpret()) }
}

internal fun COpaquePointer.findText(needle: String): COpaquePointer? {
    val asked = bstr(needle)
    return try {
        handedBack("FindText") { vtable<ITextRangeProviderVtbl>().FindTextA!!(reinterpret(), asked, 0, 0, it.reinterpret()) }
    } finally {
        SysFreeString(asked)
    }
}

internal fun COpaquePointer.expand(unit: TextUnit) {
    checkHr(vtable<ITextRangeProviderVtbl>().ExpandToEnclosingUnit!!(reinterpret(), unit.id.toUInt()), "ExpandToEnclosingUnit")
}

/** The HRESULT of comparing with [other], for a call that is meant to fail; [same] gets the answer. */
internal fun COpaquePointer.compare(
    other: COpaquePointer?,
    same: (Boolean) -> Unit = {},
): Int =
    memScoped {
        val answer = alloc<IntVar>()
        vtable<ITextRangeProviderVtbl>().Compare!!(reinterpret(), other?.reinterpret(), answer.ptr).also { same(answer.value != 0) }
    }
