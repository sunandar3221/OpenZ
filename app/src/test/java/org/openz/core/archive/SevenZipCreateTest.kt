package org.openz.core.archive

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

class SevenZipCreateTest {

    @Test
    fun writesReadableSevenZipWithDirectories() {
        val root = Files.createTempDirectory("openz-7z").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            File(src, "a.txt").writeText("alpha")
            File(src, "sub").mkdirs()
            File(src, "sub/b.txt").writeText("beta")
            val dest = File(root, "out.7z")

            ArchiveService.create(
                sources = listOf(src),
                dest = dest,
                format = ArchiveFormat.SEVEN_ZIP,
                password = null,
                level = 5,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(false)
            )

            assertTrue("archive not created", dest.length() > 0)
            val names = ArrayList<Pair<String, Boolean>>()
            SevenZFile(dest).use { archive ->
                var entry = archive.nextEntry
                while (entry != null) {
                    names += entry.name to entry.isDirectory
                    entry = archive.nextEntry
                }
            }
            val sorted = names.map { it.first }.sorted()
            assertEquals(
                listOf("src", "src/a.txt", "src/sub", "src/sub/b.txt"),
                sorted.map { it.trimEnd('/') }
            )
            assertEquals(true, names.first { it.first.trimEnd('/') == "src/sub" }.second)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = UnsupportedEncryptionException::class)
    fun refusesSevenZipEncryption() {
        val root = Files.createTempDirectory("openz-7z-enc").toFile()
        try {
            val src = File(root, "a.txt").apply { writeText("alpha") }
            ArchiveService.create(
                sources = listOf(src),
                dest = File(root, "enc.7z"),
                format = ArchiveFormat.SEVEN_ZIP,
                password = "secret",
                level = 5,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(false)
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
