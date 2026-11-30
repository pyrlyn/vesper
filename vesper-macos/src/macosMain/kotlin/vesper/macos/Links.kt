package vesper.macos

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.AppKit.NSWorkspace
import platform.Foundation.NSURL
import platform.posix.gethostname
import vesper.host.LinkTarget

// OSC 8 links on macOS: Cmd+click opens one through the workspace, never a shell. What may open at
// all is LinkTarget's call, since the URI is whatever the program in the terminal wrote.

private const val HOST_NAME_MAX = 256

/**
 * This Mac's name as shells write it into file URLs; LinkTarget also takes its first label.
 * gethostname rather than NSProcessInfo's hostName, which may wait on DNS.
 */
internal val machineName: String by lazy {
    memScoped {
        val buf = allocArray<ByteVar>(HOST_NAME_MAX + 1)
        buf[HOST_NAME_MAX] = 0
        if (gethostname(buf, HOST_NAME_MAX.convert()) == 0) buf.toKString() else ""
    }
}

/** Hands [target] to the workspace: a page or address opens, a directory opens in Finder, a file is only selected there. */
internal fun openLink(target: LinkTarget) {
    val workspace = NSWorkspace.sharedWorkspace
    when (target) {
        is LinkTarget.Web -> NSURL.URLWithString(target.uri)?.let(workspace::openURL)

        is LinkTarget.Mail -> NSURL.URLWithString(target.uri)?.let(workspace::openURL)

        // Rooted at the path rather than opened: an .app bundle is a directory too, and opening it would run it.
        is LinkTarget.Directory -> workspace.selectFile(null, inFileViewerRootedAtPath = target.path)

        is LinkTarget.File -> workspace.activateFileViewerSelectingURLs(listOf(NSURL.fileURLWithPath(target.path)))
    }
}
