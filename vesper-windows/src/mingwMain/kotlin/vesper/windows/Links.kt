package vesper.windows

import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.cinterop.wcstr
import platform.posix.getenv
import platform.windows.ILCreateFromPathW
import platform.windows.ILFree
import platform.windows.SHOpenFolderAndSelectItems
import platform.windows.SW_SHOWNORMAL
import platform.windows.ShellExecuteW
import vesper.host.LinkTarget

// OSC 8 links on Windows: Ctrl+click opens one through the shell's verbs, never a command line. What
// may open at all is LinkTarget's call, since the URI is whatever the program in the terminal wrote.

/** This computer's name as shells write it into file URLs. */
internal val computerName: String by lazy { getenv("COMPUTERNAME")?.toKString().orEmpty() }

/** Hands [target] to the shell: a page or address opens, a directory opens in Explorer, a file is only selected there. */
internal fun openLink(target: LinkTarget) {
    when (target) {
        is LinkTarget.Web -> ShellExecuteW(null, "open", target.uri, null, null, SW_SHOWNORMAL)

        is LinkTarget.Mail -> ShellExecuteW(null, "open", target.uri, null, null, SW_SHOWNORMAL)

        // Explored rather than opened: a folder's default verb may belong to whatever registered it.
        is LinkTarget.Directory -> ShellExecuteW(null, "explore", target.path, null, null, SW_SHOWNORMAL)

        is LinkTarget.File -> selectInExplorer(target.path)
    }
}

private fun selectInExplorer(path: String) {
    val item = memScoped { ILCreateFromPathW(path.wcstr.ptr) } ?: return
    try {
        SHOpenFolderAndSelectItems(item, 0u, null, 0u)
    } finally {
        ILFree(item)
    }
}
