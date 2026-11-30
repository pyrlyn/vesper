package vesper.host

import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import vesper.term.MAX_URI_BYTES
import kotlin.experimental.ExperimentalNativeApi

// The URI under a click is whatever the program in the terminal wrote, so only targets a user
// expects a click to reach pass: a web page, a mail address, or a path on this machine. A host
// opens a web or mail target with the system, opens a directory in its file manager and only
// reveals any other file there, so a click never runs a program the terminal's program wrote.

private const val HEX = 16

@OptIn(ExperimentalNativeApi::class)
private val HOST_WINDOWS = Platform.osFamily == OsFamily.WINDOWS

/** What a click on an OSC 8 link may open. */
public sealed interface LinkTarget {
    /** An http or https page. */
    public data class Web(
        val uri: String,
    ) : LinkTarget

    /** A mailto address. */
    public data class Mail(
        val uri: String,
    ) : LinkTarget

    /** A directory on this machine, to open in the file manager. */
    public data class Directory(
        val path: String,
    ) : LinkTarget

    /** Any other existing file on this machine, to reveal in the file manager and never open. */
    public data class File(
        val path: String,
    ) : LinkTarget

    public companion object {
        /**
         * What [uri] may open, or null when it is refused or names a path that does not exist.
         * [machine] is this computer's name, which a file URL may give as its host; a local path
         * comes out in this platform's style.
         */
        public fun of(
            uri: String,
            machine: String,
        ): LinkTarget? = sort(uri, machine, HOST_WINDOWS, ::isDirectory)
    }
}

/** [LinkTarget.of] with the path style and the file system's answer (directory or not, null when missing) given. */
internal fun sort(
    uri: String,
    machine: String,
    windows: Boolean,
    isDirectory: (String) -> Boolean?,
): LinkTarget? {
    // Whitespace, controls and bidi overrides never belong in a URI and are how a link shows the
    // user one thing and opens another.
    if (uri.encodeToByteArray().size > MAX_URI_BYTES || uri.any { it.isISOControl() || it.isWhitespace() || it.isBidi() }) return null
    val colon = uri.indexOf(':')
    if (colon < 0) return null
    val rest = uri.substring(colon + 1)
    return when (uri.substring(0, colon).lowercase()) {
        "http", "https" -> {
            LinkTarget.Web(uri).takeIf { isWeb(rest) }
        }

        "mailto" -> {
            LinkTarget.Mail(uri).takeIf { rest.isNotEmpty() }
        }

        "file" -> {
            fileUrlPath(uri, machine, windows)?.let { path ->
                when (isDirectory(path)) {
                    true -> LinkTarget.Directory(path)
                    false -> LinkTarget.File(path)
                    null -> null
                }
            }
        }

        else -> {
            null
        }
    }
}

private fun Char.isBidi() =
    this == '\u061c' || this == '\u200e' || this == '\u200f' || this in '\u202a'..'\u202e' || this in '\u2066'..'\u2069'

private fun isWeb(rest: String): Boolean {
    if (!rest.startsWith("//")) return false
    val authority =
        rest
            .substring(2)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
    // Userinfo lets a link read as one host and go to another (`https://bank.example@evil.example`).
    return '@' !in authority && authority.substringBefore(':').isNotEmpty()
}

private fun isDirectory(path: String): Boolean? =
    try {
        FileSystem.SYSTEM.metadataOrNull(path.toPath())?.isDirectory
    } catch (_: IOException) {
        // Unreadable is as good as missing: nothing to open or reveal.
        null
    }

/**
 * The local path a `file:` URL names, in Windows style when [windows], or null when it names none
 * on this computer: another scheme or host, a broken escape, bytes that are not UTF-8, a control
 * character, a path that could name a share, or on Windows a path without a drive. The host may be
 * empty, `localhost`, or [machine] by its full name or its first label (shells write either).
 */
public fun fileUrlPath(
    uri: String,
    machine: String,
    windows: Boolean,
): String? {
    if (!uri.startsWith("file://", ignoreCase = true)) return null
    val after = uri.substring("file://".length)
    val slash = after.indexOf('/')
    if (slash < 0) return null
    val host = after.substring(0, slash)
    if (host.isNotEmpty() && !host.equals("localhost", ignoreCase = true) && !names(host, machine)) return null
    val path = percentDecode(after.substring(slash).substringBefore('?').substringBefore('#')) ?: return null
    // A second leading slash or any backslash makes a share path (`\\host\share`) on Windows: one
    // click would reach another machine and hand it the user's credentials.
    if (path.startsWith("//") || '\\' in path || path.any { it.isISOControl() }) return null
    if (!windows) return path
    // `/C:/Users` or `/C:`; a path without a drive would be relative to whichever drive is current.
    if (path.length < 3 || !path[1].isAsciiLetter() || path[2] != ':' || (path.length > 3 && path[3] != '/')) return null
    val drive = path.substring(1).replace('/', '\\')
    return if (drive.length == 2) "$drive\\" else drive
}

private fun names(
    host: String,
    machine: String,
): Boolean =
    machine.isNotEmpty() && (host.equals(machine, ignoreCase = true) || host.equals(machine.substringBefore('.'), ignoreCase = true))

private fun Char.isAsciiLetter() = this in 'A'..'Z' || this in 'a'..'z'

/** [text] with its `%XX` escapes turned back into the UTF-8 they encode; null when either is broken. */
private fun percentDecode(text: String): String? {
    if ('%' !in text) return text
    val bytes = ArrayList<Byte>(text.length)
    var i = 0
    while (i < text.length) {
        if (text[i] == '%') {
            val hi = text.getOrNull(i + 1)?.let(::hexDigit) ?: return null
            val lo = text.getOrNull(i + 2)?.let(::hexDigit) ?: return null
            bytes += (hi * HEX + lo).toByte()
            i += 3
        } else {
            val end = if (text[i].isHighSurrogate() && i + 1 < text.length) i + 2 else i + 1
            bytes += text.substring(i, end).encodeToByteArray().toList()
            i = end
        }
    }
    return try {
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        null
    }
}

// ASCII only: toInt takes a sign (`%+1`) and digitToInt takes any script's digits.
private fun hexDigit(char: Char): Int? =
    when (char) {
        in '0'..'9' -> char - '0'
        in 'a'..'f' -> char - 'a' + 10
        in 'A'..'F' -> char - 'A' + 10
        else -> null
    }
