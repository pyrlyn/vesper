package vesper.windows

import vesper.term.TextRange
import vesper.unicode.GraphemeState

// The ITextRangeProvider moves as pure functions of a range over one read of a pane's text, so they
// are tested on every runner without a window. Ported from Scull.Core's ScreenText and TextUnits.

/** A UI Automation text unit; [id] is its `TextUnit` value. */
enum class TextUnit(
    val id: Int,
) {
    Character(0),
    Format(1),
    Word(2),
    Line(3),
    Paragraph(4),
    Page(5),
    Document(6),
    ;

    companion object {
        /** The unit a client named; null for a value UI Automation has no unit for. */
        fun of(id: Int): TextUnit? = entries.firstOrNull { it.id == id }
    }
}

/** Which end of a range moves; [id] is its `TextPatternRangeEndpoint` value. */
enum class TextEndpoint(
    val id: Int,
) {
    Start(0),
    End(1),
    ;

    companion object {
        fun of(id: Int): TextEndpoint? = entries.firstOrNull { it.id == id }
    }
}

fun TextRange.at(endpoint: TextEndpoint): Int = if (endpoint == TextEndpoint.Start) start else end

/** `CompareEndpoints`: negative, zero or positive as this range's [endpoint] lies before, at or after [other]'s. */
fun TextRange.compareEndpoints(
    endpoint: TextEndpoint,
    other: TextRange,
    otherEndpoint: TextEndpoint,
): Int = at(endpoint).compareTo(other.at(otherEndpoint))

/** [endpoint] put at [position]; an end that crosses the other drags it along, as UI Automation moves endpoints. */
fun TextRange.withEndpoint(
    endpoint: TextEndpoint,
    position: Int,
): TextRange =
    if (endpoint == TextEndpoint.Start) TextRange(position, maxOf(end, position)) else TextRange(minOf(start, position), position)

/** Where a move left a range, and the units it went; UI Automation tells the client when an edge stopped it short. */
data class Moved(
    val range: TextRange,
    val units: Int,
)

/** A pane's text, a line per row, as UI Automation ranges move over it: in UTF-16 offsets, by unit. */
class UiaText(
    val text: String,
) {
    val length: Int get() = text.length

    /** The whole text. */
    val document: TextRange get() = TextRange(0, length)

    // Built on first use: most clients ask for one or two units of a read.
    private val bounds = arrayOfNulls<IntArray>(TextUnit.entries.size)

    private fun bounds(unit: TextUnit): IntArray = bounds[unit.ordinal] ?: boundaries(text, unit).also { bounds[unit.ordinal] = it }

    /** [range] inside the text, its end at or after its start. */
    fun clamp(range: TextRange): TextRange {
        val start = range.start.coerceIn(0, length)
        return TextRange(start, range.end.coerceIn(start, length))
    }

    /** The text of [range], cut to [maxLength] UTF-16 units unless that is negative. */
    fun textOf(
        range: TextRange,
        maxLength: Int = -1,
    ): String {
        val (start, end) = clamp(range)
        return text.substring(start, if (maxLength < 0) end else minOf(end, start + minOf(maxLength, end - start)))
    }

    /**
     * `ExpandToEnclosingUnit`: the start goes back to the start of its unit and the end on to the end
     * of its own, so whole units stay as they are. An empty range becomes the unit it is in.
     */
    fun expand(
        range: TextRange,
        unit: TextUnit,
    ): TextRange {
        if (length == 0) return TextRange(0, 0)
        val b = bounds(unit)
        val (start, end) = clamp(range)
        // At the very end the caret sits after the last unit, which is the one it expands to.
        val first = if (start == length) b.size - 2 else floor(b, start)
        val last = if (start == end) first + 1 else ceiling(b, end)
        return TextRange(b[first], b[minOf(last, b.size - 1)])
    }

    /** `Move`: the range becomes the unit [count] units from the one it expands to, stopping at the text's edges. */
    fun move(
        range: TextRange,
        unit: TextUnit,
        count: Int,
    ): Moved {
        val expanded = expand(range, unit)
        if (length == 0) return Moved(expanded, 0)
        val b = bounds(unit)
        val from = floor(b, expanded.start)
        val to = (from.toLong() + count).coerceIn(0L, (b.size - 2).toLong()).toInt()
        return Moved(TextRange(b[to], b[to + 1]), to - from)
    }

    /** `MoveEndpointByUnit`: [endpoint] moves by whole units, onto the unit boundaries around it. */
    fun moveEndpoint(
        range: TextRange,
        endpoint: TextEndpoint,
        unit: TextUnit,
        count: Int,
    ): Moved {
        val b = bounds(unit)
        val clamped = clamp(range)
        var position = clamped.at(endpoint)
        var moved = 0
        while (moved < count) {
            val next = floor(b, position) + 1
            if (next >= b.size) break
            position = b[next]
            moved++
        }
        while (moved > count) {
            val previous = ceiling(b, position) - 1
            if (previous < 0) break
            position = b[previous]
            moved--
        }
        return Moved(clamped.withEndpoint(endpoint, position), moved)
    }

    /** `FindText`: the first match of [needle] inside [within] (the last when [backward]), by UTF-16 unit; null for none. */
    fun find(
        within: TextRange,
        needle: String,
        backward: Boolean,
        ignoreCase: Boolean,
    ): TextRange? {
        val (start, end) = clamp(within)
        if (needle.isEmpty() || end - start < needle.length) return null
        val inside = text.substring(start, end)
        val at = if (backward) inside.lastIndexOf(needle, ignoreCase = ignoreCase) else inside.indexOf(needle, ignoreCase = ignoreCase)
        return if (at < 0) null else TextRange(start + at, start + at + needle.length)
    }
}

/** The index of the last boundary at or before [offset]. */
private fun floor(
    b: IntArray,
    offset: Int,
): Int {
    var low = 0
    var high = b.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (b[mid] <= offset) low = mid + 1 else high = mid
    }
    return low - 1
}

/** The index of the first boundary at or after [offset]. */
private fun ceiling(
    b: IntArray,
    offset: Int,
): Int {
    val at = floor(b, offset)
    return if (at >= 0 && b[at] == offset) at else at + 1
}

/** The sorted offsets [unit]s start at, then the text's length: unit i is `b[i]` until `b[i + 1]`. An empty text has only 0. */
private fun boundaries(
    text: String,
    unit: TextUnit,
): IntArray =
    when (unit) {
        TextUnit.Character -> characters(text)

        TextUnit.Word -> words(text)

        TextUnit.Line, TextUnit.Paragraph -> lines(text)

        // A terminal has no formatting runs and shows one page, so the rest are the whole text.
        TextUnit.Format, TextUnit.Page, TextUnit.Document -> if (text.isEmpty()) intArrayOf(0) else intArrayOf(0, text.length)
    }

/** The code point at [at] and its UTF-16 length; a lone surrogate is one replacement character, as a decoder reads it. */
private fun codePointAt(
    text: String,
    at: Int,
): Pair<Int, Int> {
    val c = text[at]
    if (c.isHighSurrogate() && at + 1 < text.length && text[at + 1].isLowSurrogate()) {
        return ((c.code - 0xD800 shl 10) + (text[at + 1].code - 0xDC00) + 0x10000) to 2
    }
    return (if (c.isSurrogate()) 0xFFFD else c.code) to 1
}

// Extended grapheme clusters, as the terminal clusters what it prints.
private fun characters(text: String): IntArray {
    val b = ArrayList<Int>()
    val graphemes = GraphemeState()
    var i = 0
    while (i < text.length) {
        val (cp, size) = codePointAt(text, i)
        if (graphemes.next(cp)) b += i
        i += size
    }
    b += text.length
    return b.toIntArray()
}

private fun lines(text: String): IntArray {
    val b = arrayListOf(0)
    var i = text.indexOf('\n')
    while (i >= 0 && i + 1 < text.length) {
        b += i + 1
        i = text.indexOf('\n', i + 1)
    }
    // A text that ends in a newline ends in an empty line, which has no unit of its own.
    if (text.isNotEmpty()) b += text.length
    return b.toIntArray()
}

// A word is a run of letters and digits, or of anything else that is not blank, with the blanks
// after it. A newline and each ideograph or kana stand alone: those scripts have no spaces to break
// on, and a screen reader that read a whole row as one word would be of no use.
private fun words(text: String): IntArray {
    val b = arrayListOf(0)
    var i = 0
    while (i < text.length) {
        val (first, size) = codePointAt(text, i)
        when {
            first == '\n'.code -> {
                i++
            }

            isBlank(first) -> {
                i = skip(text, i, ::isBlank)
            }

            else -> {
                i += size
                if (!isSyllabary(first)) {
                    val letters = isLetter(first)
                    i = skip(text, i) { !isBlank(it) && it != '\n'.code && !isSyllabary(it) && isLetter(it) == letters }
                }
                i = skip(text, i, ::isBlank)
            }
        }
        b += i
    }
    return b.toIntArray()
}

private fun skip(
    text: String,
    from: Int,
    belongs: (Int) -> Boolean,
): Int {
    var at = from
    while (at < text.length) {
        val (cp, size) = codePointAt(text, at)
        if (!belongs(cp)) break
        at += size
    }
    return at
}

private fun isBlank(cp: Int): Boolean = cp != '\n'.code && cp < 0x10000 && cp.toChar().isWhitespace()

// Kotlin's character classes cover one UTF-16 unit, so a letter past the BMP outside the ideographs
// counts as punctuation: it still forms a word, only not one with the letters beside it.
private fun isLetter(cp: Int): Boolean {
    if (cp >= 0x10000) return false
    val c = cp.toChar()
    return c.isLetterOrDigit() || c == '_' ||
        c.category in setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK)
}

/** Hiragana and katakana, the CJK ideographs, their extensions and compatibility forms. */
private fun isSyllabary(cp: Int): Boolean =
    cp in 0x3040..0x30FF || cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0xF900..0xFAFF || cp in 0x20000..0x3FFFF
