package org.openz.core.priv

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuShellParseTest {

    @Test
    fun parsesStatLinesWithSpacesAndTimestamps() {
        val lines = listOf(
            "directory\t4096\t1700000000\tcom.example.app",
            "regular file\t12345\t1700000123\tmy file name.txt",
            "regular empty file\t0\t1700000200\tempty.log",
            "badline"
        )
        val parsed = ShizukuShell.parseStatLines(lines)
        assertEquals(3, parsed.size)
        assertEquals("com.example.app", parsed[0].name)
        assertEquals(true, parsed[0].isDirectory)
        assertEquals(0L, parsed[0].size)
        assertEquals(1700000000000L, parsed[0].modified)

        assertEquals("my file name.txt", parsed[1].name)
        assertEquals(false, parsed[1].isDirectory)
        assertEquals(12345L, parsed[1].size)
        assertEquals(1700000123000L, parsed[1].modified)
    }

    @Test
    fun parsesFiveFieldStatLinesWithChildCount() {
        val lines = listOf(
            "directory\t4096\t1700000000\t12\tDownload",
            "directory\t4096\t1700000050\t0\tEmptyDir",
            "regular file\t512\t1700000100\t-1\treadme.txt"
        )
        val parsed = ShizukuShell.parseStatLines(lines)
        assertEquals(3, parsed.size)
        assertEquals(12, parsed[0].childCount)
        assertEquals(0, parsed[1].childCount)
        assertEquals(-1, parsed[2].childCount)
    }

    @Test
    fun skipsDotsAndDeduplicatesNames() {
        val lines = listOf(
            "directory\t4096\t1700000000\t.",
            "directory\t4096\t1700000000\t..",
            "directory\t4096\t1700000000\t.hidden",
            "directory\t4096\t1700000000\t.hidden",
            "regular file\t10\t1700000000\ta.zip"
        )
        val parsed = ShizukuShell.parseStatLines(lines)
        assertEquals(listOf(".hidden", "a.zip"), parsed.map { it.name })
    }
}
