package vesper.windows

import vesper.grid.Attrs
import vesper.grid.Style
import vesper.grid.Underline
import vesper.host.Palette
import vesper.term.TextRange

/**
 * What a client needs to read a pane's cell styles as text attributes: the [palette] that turns a
 * style into the colours on screen, and the font the pane shows.
 */
data class TextLook(
    val palette: Palette,
    val fontName: String,
    val fontPoints: Double,
)

/** The UI Automation text attribute ids the terminal answers (`UIA_*AttributeId` in UIAutomationClient.h). */
object AttributeId {
    const val BACKGROUND_COLOR: Int = 40001
    const val FONT_NAME: Int = 40005
    const val FONT_SIZE: Int = 40006
    const val FONT_WEIGHT: Int = 40007
    const val FOREGROUND_COLOR: Int = 40008
    const val IS_HIDDEN: Int = 40013
    const val IS_ITALIC: Int = 40014
    const val IS_READ_ONLY: Int = 40015
    const val OVERLINE_STYLE: Int = 40024
    const val STRIKETHROUGH_STYLE: Int = 40026
    const val UNDERLINE_STYLE: Int = 40030

    internal val supported =
        setOf(
            BACKGROUND_COLOR,
            FONT_NAME,
            FONT_SIZE,
            FONT_WEIGHT,
            FOREGROUND_COLOR,
            IS_HIDDEN,
            IS_ITALIC,
            IS_READ_ONLY,
            OVERLINE_STYLE,
            STRIKETHROUGH_STYLE,
            UNDERLINE_STYLE,
        )
}

/** How a range answers one attribute. */
sealed interface AttributeResult {
    /** The terminal does not report this attribute. */
    data object Unsupported : AttributeResult

    /** The characters of the range differ in it. */
    data object Mixed : AttributeResult

    /** All the characters agree: an Int (colours as 0x00BBGGRR, weights, line styles), Double, Boolean or String, as UI Automation takes it. */
    data class Value(
        val value: Any,
    ) : AttributeResult
}

// TextDecorationLineStyle in UIAutomationTypes.h.
private const val LINE_NONE = 0
private const val LINE_SINGLE = 1
private const val LINE_DOUBLE = 3
private const val LINE_DOT = 4
private const val LINE_DASH = 5
private const val LINE_WAVY = 8
private const val WEIGHT_NORMAL = 400
private const val WEIGHT_BOLD = 700

/** A character of the text, from [start] until [end], and the style of its cell. */
private data class Styled(
    val start: Int,
    val end: Int,
    val style: Style,
)

/**
 * The cells of a [TextSnapshot] read as UI Automation text attributes: the pane's font, the colours a
 * cell shows, bold, italic, the line styles, hidden and read-only. A range whose characters differ
 * answers mixed, and [find] looks for a run of one value.
 */
class TextAttributes internal constructor(
    private val snapshot: TextSnapshot,
    private val look: TextLook,
) {
    /** The attribute over [range]: the style of the character at an empty range, else of every character it touches. */
    fun get(
        range: TextRange,
        attribute: Int,
    ): AttributeResult {
        if (attribute !in AttributeId.supported) return AttributeResult.Unsupported
        val values = characters(range, nonEmpty = false).map { of(it.style, attribute) }
        val first = values.firstOrNull() ?: of(Style.DEFAULT, attribute)
        return if (values.all { same(it, first) }) AttributeResult.Value(first) else AttributeResult.Mixed
    }

    /**
     * The first run, from the start of [range] or backward from its end, whose characters all have
     * [value] for the attribute, cut to the range; null for none, for an empty range and for an
     * attribute the terminal does not report.
     */
    fun find(
        range: TextRange,
        attribute: Int,
        value: Any,
        backward: Boolean,
    ): TextRange? {
        if (attribute !in AttributeId.supported) return null
        val characters = characters(range, nonEmpty = true)
        val matches = characters.map { same(of(it.style, attribute), value) }
        val at = if (backward) matches.lastIndexOf(true) else matches.indexOf(true)
        if (at < 0) return null
        var from = at
        var to = at
        while (from > 0 && matches[from - 1]) from--
        while (to + 1 < matches.size && matches[to + 1]) to++
        return TextRange(characters[from].start, characters[to].end)
    }

    private fun of(
        style: Style,
        attribute: Int,
    ): Any {
        val attrs = style.attrs
        return when (attribute) {
            AttributeId.FOREGROUND_COLOR -> colorRef(look.palette.colors(style).fg)

            AttributeId.BACKGROUND_COLOR -> colorRef(look.palette.colors(style).bg)

            AttributeId.FONT_NAME -> look.fontName

            AttributeId.FONT_SIZE -> look.fontPoints

            AttributeId.FONT_WEIGHT -> if (attrs and Attrs.BOLD != 0) WEIGHT_BOLD else WEIGHT_NORMAL

            AttributeId.IS_ITALIC -> attrs and Attrs.ITALIC != 0

            AttributeId.IS_HIDDEN -> attrs and Attrs.HIDDEN != 0

            // The pane is a view of the program's screen: a client cannot type into it as text.
            AttributeId.IS_READ_ONLY -> false

            AttributeId.STRIKETHROUGH_STYLE -> if (attrs and Attrs.STRIKE != 0) LINE_SINGLE else LINE_NONE

            AttributeId.OVERLINE_STYLE -> if (attrs and Attrs.OVERLINE != 0) LINE_SINGLE else LINE_NONE

            else -> lineStyle(style.underline)
        }
    }

    // The characters the range touches, or for an empty range the one it sits on: past a row's last
    // character that is the last one, and a row with none has none.
    private fun characters(
        range: TextRange,
        nonEmpty: Boolean,
    ): List<Styled> {
        val viewport = snapshot.viewport
        val (start, end) = snapshot.text.clamp(range)
        val empty = start == end
        if (empty && nonEmpty) return emptyList()
        val found = ArrayList<Styled>()
        // The newline that ends a range belongs to the row before it.
        for (line in viewport.lineOf(start)..viewport.lineOf(maxOf(start, end - 1))) {
            val row = ArrayList<Styled>()
            var at = viewport.lineRange(line)?.start ?: continue
            while (true) {
                val character = viewport.characterAt(at) ?: break
                val cell = viewport.cellAt(at) ?: break
                row += Styled(character.start, character.end, snapshot.styleAt(cell.row, cell.col))
                at = character.end
            }
            if (empty) {
                (row.firstOrNull { start < it.end } ?: row.lastOrNull())?.let { found += it }
            } else {
                row.filterTo(found) { it.start < end && it.end > start }
            }
        }
        return found
    }
}

private fun lineStyle(underline: Underline): Int =
    when (underline) {
        Underline.Single -> LINE_SINGLE
        Underline.Double -> LINE_DOUBLE
        Underline.Curly -> LINE_WAVY
        Underline.Dotted -> LINE_DOT
        Underline.Dashed -> LINE_DASH
        Underline.None -> LINE_NONE
    }

// A COLORREF, 0x00BBGGRR, as UI Automation hands colours around.
private fun colorRef(rgb: Int): Int = ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF)

// A client's value is whatever number type it boxed: a VT_I4 colour and a VT_R8 one are the same colour.
private fun same(
    a: Any,
    b: Any,
): Boolean = a == b || (a is Number && b is Number && a.toDouble() == b.toDouble())
