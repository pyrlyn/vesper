package vesper.host

import okio.FileSystem
import okio.Path
import vesper.term.MAX_URI_BYTES
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

// What a click on an OSC 8 link may open: the rules on a fixed path style with every local path
// a file, then the real file system.

private fun sort(uri: String): LinkTarget? = sort(uri, "MyMac.local", windows = false) { false }

private fun local(uri: String): String? = (sort(uri) as? LinkTarget.File)?.path

private fun onWindows(uri: String): String? = fileUrlPath(uri, "MYPC", windows = true)

class LinkTargetTest {
    @Test
    fun webAndMailLinksPassInAnySchemeCase() {
        for (uri in listOf("https://example.com/a?b=1#c", "HTTP://example.com", "https://[::1]:8080/x")) {
            assertEquals(LinkTarget.Web(uri), sort(uri), uri)
        }
        assertEquals(LinkTarget.Mail("MailTo:a@example.com"), sort("MailTo:a@example.com"))
    }

    @Test
    fun otherSchemesAndHostlessWebLinksAreRefused() {
        for (uri in listOf(
            "javascript:alert(1)",
            "ftp://example.com",
            "data:text/html,x",
            "x-apple.systempreferences:",
            "ms-settings:",
            "search-ms:query=x",
            "https://",
            "https:example.com",
            "https://:80/x",
            "mailto:",
            "/etc/passwd",
            "C:\\Windows",
            "not a url",
            "",
        )) {
            assertNull(sort(uri), uri)
        }
    }

    @Test
    fun userinfoWhitespaceControlsBidiAndLongUrisAreRefused() {
        for (uri in listOf(
            "https://a@b.example",
            "https://bank.example:x@evil.example/",
            "https://example.com/a b",
            "https://example.com/\u00a0",
            "https://example.com/\u0007",
            "https://example.com/\u0085",
            "https://example.com/\u202e",
            "https://example.com/\u2067",
            "file:///tmp/a\tb",
        )) {
            assertNull(sort(uri), uri)
        }
        assertNull(sort("https://example.com/" + "a".repeat(MAX_URI_BYTES)))
        assertNotNull(sort("https://example.com/" + "a".repeat(MAX_URI_BYTES - 20)))
        assertNull(sort("https://example.com/" + "ü".repeat(MAX_URI_BYTES / 2)), "the cap counts bytes")
    }

    @Test
    fun aFileUrlNamingThisMachineIsItsDecodedPath() {
        assertEquals("/tmp/a b", local("file:///tmp/a%20b"))
        assertEquals("/tmp/ü", local("file:///tmp/%C3%BC"))
        assertEquals("/tmp/x", local("file://localhost/tmp/x"))
        assertEquals("/tmp/x", local("file://MYMAC/tmp/x"))
        assertEquals("/tmp/x", local("FILE://mymac.local/tmp/x?q#f"))
        assertNull(local("file://other/tmp/x"), "another machine's path")
        assertNull(local("file://mymac.evil/tmp/x"))
        assertNull(local("file:/tmp/x"))
        assertNull(local("file://"))
        assertNull(local("file:///tmp/%00x"))
        assertNull(local("file:///tmp/%FFx"), "not UTF-8")
        for (broken in listOf("%2", "%zz", "%+1", "%-1", "%\u0661\u0662")) {
            assertNull(local("file:///tmp/a$broken"), "a broken escape: $broken")
        }
    }

    @Test
    fun anEmptyMachineNameMatchesNoHost() {
        assertNull(fileUrlPath("file://x/tmp", "", windows = false))
        assertEquals("/tmp", fileUrlPath("file:///tmp", "", windows = false))
    }

    @Test
    fun aPathThatCouldNameAShareIsRefused() {
        for (uri in listOf(
            "file:////h/s/x",
            "file://localhost//h/s/x",
            "file:///\\\\h\\s\\x",
            "file:///%5C%5Ch/s",
            "file:///%2F%2Fh/s",
            "file:///C:/a\\..\\b",
        )) {
            assertNull(sort(uri), uri)
            assertNull(onWindows(uri), uri)
        }
    }

    @Test
    fun windowsPathsNeedADrive() {
        assertEquals("C:\\Users\\me\\a b", onWindows("file:///C:/Users/me/a%20b"))
        assertEquals("C:\\Program Files\\ü", onWindows("file:///C:/Program%20Files/%C3%BC"))
        assertEquals("d:\\x", onWindows("file://mypc/d:/x"))
        assertEquals("C:\\Users\\me", onWindows("file://localhost/C:/Users/me"))
        assertEquals("C:\\", onWindows("file:///C:"))
        assertEquals("C:\\", onWindows("file:///C:/"))
        assertNull(onWindows("http:///C:/x"))
        // Another machine's directory, and WSL's Linux paths.
        assertNull(onWindows("file://server/C:/x"))
        assertNull(onWindows("file://wsl/home/me"))
        assertNull(onWindows("file:///home/me"))
        assertNull(onWindows("file:///C:x"))
        assertNull(onWindows("file:///1:/x"))
    }

    @Test
    fun theFileSystemTellsADirectoryFromAFileAndDropsAMissingPath() {
        val fs = FileSystem.SYSTEM
        val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "vesper-link-${Random.nextLong().toULong()}"
        val file = dir / "a b.txt"
        fs.createDirectories(dir)
        try {
            fs.write(file) { writeUtf8("x") }
            assertEquals(LinkTarget.Directory(dir.toString()), LinkTarget.of(url(dir), ""))
            assertEquals(LinkTarget.File(file.toString()), LinkTarget.of(url(file), ""))
            assertNull(LinkTarget.of(url(dir / "missing"), ""))
            assertEquals(LinkTarget.Web("https://example.com"), LinkTarget.of("https://example.com", ""))
            assertNull(LinkTarget.of("javascript:x", ""))
        } finally {
            fs.deleteRecursively(dir)
        }
    }
}

private fun url(path: Path): String {
    val text = path.toString().replace('\\', '/').replace(" ", "%20")
    return if (text.startsWith('/')) "file://$text" else "file:///$text"
}
