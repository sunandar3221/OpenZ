package org.openz.core.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openz.core.fs.FileOps
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

class ArchiveServiceTest {

    @Test
    fun safeResolveNormalizesAndRejectsTraversal() {
        val root = Files.createTempDirectory("openz-resolve").toFile()
        try {
            val nested = ArchiveService.safeResolve(root, "dir\\sub\\file.txt")
            assertEquals(File(root, "dir/sub/file.txt").absolutePath, nested.absolutePath)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = IllegalStateException::class)
    fun safeResolveRejectsParentTraversal() {
        val root = Files.createTempDirectory("openz-zipslip").toFile()
        try {
            ArchiveService.safeResolve(root, "../escape.txt")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun createCancelledWithScratchDeletesScratchAndSkipsDest() {
        val root = Files.createTempDirectory("openz-cancel").toFile()
        try {
            val src = File(root, "a.txt").apply { writeText("alpha") }
            val scratch = File(root, "scratch").apply { mkdirs() }
            val dest = File(root, "out.zip")

            ArchiveService.create(
                sources = listOf(src),
                dest = dest,
                format = ArchiveFormat.ZIP,
                password = null,
                level = 5,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(true),
                scratchDir = scratch
            )

            assertFalse("dest should not exist when cancelled", dest.exists())
            assertFalse("scratch file should be deleted when cancelled", File(scratch, "out.zip").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun detectsRar5MagicOnly() {
        val root = Files.createTempDirectory("openz-rar5").toFile()
        try {
            val rar5 = File(root, "v5.rar").apply {
                writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00))
            }
            val rar4 = File(root, "v4.rar").apply {
                writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x00))
            }
            val empty = File(root, "empty.rar").apply { writeBytes(byteArrayOf()) }

            assertTrue(Rar5Archive.isRar5(rar5))
            assertFalse(Rar5Archive.isRar5(rar4))
            assertFalse(Rar5Archive.isRar5(empty))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun zipCreateAndExtractReportPercentageProgress() {
        val root = Files.createTempDirectory("openz-zip-prog").toFile()
        try {
            val src = File(root, "hello.txt").apply { writeText("hello openz ".repeat(500)) }
            val zipFile = File(root, "out.zip")
            val createTotals = ArrayList<Int>()
            ArchiveService.create(
                sources = listOf(src),
                dest = zipFile,
                format = ArchiveFormat.ZIP,
                password = null,
                level = 5,
                report = { _, _, total -> createTotals += total },
                cancelled = AtomicBoolean(false)
            )
            assertTrue(zipFile.exists() && zipFile.length() > 0)
            assertTrue(createTotals.any { it == 100 })

            val outDir = File(root, "out").apply { mkdirs() }
            val extractTotals = ArrayList<Int>()
            val errors = ArchiveService.extract(
                file = zipFile,
                format = ArchiveFormat.ZIP,
                password = null,
                destDir = outDir,
                report = { _, _, total -> extractTotals += total },
                cancelled = AtomicBoolean(false)
            )
            assertTrue(errors.isEmpty())
            assertTrue(extractTotals.any { it == 100 })
            assertEquals(src.readText(), File(outDir, "hello.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fileOpsCreateFileAndRejectSelfCopy() {
        val root = Files.createTempDirectory("openz-fileops").toFile()
        try {
            val created = FileOps.createFile(root, "notes.txt")
            assertTrue(created.exists() && created.isFile)

            val folder = File(root, "sub").apply { mkdirs() }
            val errors = FileOps.copyOrMove(
                sources = listOf(folder),
                targetDir = folder,
                move = false,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(false)
            )
            assertEquals(1, errors.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun zipDirectEditAddUpdateDeleteWorks() {
        val root = Files.createTempDirectory("openz-zip-edit").toFile()
        try {
            val a = File(root, "a.txt").apply { writeText("v1") }
            val b = File(root, "b.txt").apply { writeText("added") }
            val zipFile = File(root, "edit.zip")
            ArchiveService.create(
                sources = listOf(a),
                dest = zipFile,
                format = ArchiveFormat.ZIP,
                password = null,
                level = 5,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(false)
            )
            a.writeText("v2")
            ArchiveService.updateZipEntry(zipFile, "a.txt", a, null)
            ArchiveService.addFileToZip(zipFile, b, "b.txt", null, 5)
            ArchiveService.deleteZipEntries(zipFile, listOf("a.txt"), null)

            val nodes = ArchiveService.open(zipFile, ArchiveFormat.ZIP, null, { _, _, _ -> }, AtomicBoolean(false))
            assertEquals(listOf("b.txt"), nodes.map { it.fullName })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = PasswordRequiredException::class)
    fun extractEncryptedZipWithoutPasswordThrowsPasswordRequired() {
        val root = Files.createTempDirectory("openz-zip-pw").toFile()
        try {
            val src = File(root, "secret.txt").apply { writeText("top-secret") }
            val zipFile = File(root, "locked.zip")
            ArchiveService.create(
                sources = listOf(src),
                dest = zipFile,
                format = ArchiveFormat.ZIP,
                password = "pass",
                level = 5,
                report = { _, _, _ -> },
                cancelled = AtomicBoolean(false)
            )
            val outDir = File(root, "out").apply { mkdirs() }
            ArchiveService.extract(zipFile, ArchiveFormat.ZIP, null, outDir, { _, _, _ -> }, AtomicBoolean(false))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedZipDetectionAndEntryExtractionFlow() {
        val root = Files.createTempDirectory("openz-zip-entry-pw").toFile()
        try {
            val src = File(root, "secret.txt").apply { writeText("top-secret") }
            val plainZip = File(root, "plain.zip")
            val lockedZip = File(root, "locked.zip")
            ArchiveService.create(listOf(src), plainZip, ArchiveFormat.ZIP, null, 5, { _, _, _ -> }, AtomicBoolean(false))
            ArchiveService.create(listOf(src), lockedZip, ArchiveFormat.ZIP, "pass", 5, { _, _, _ -> }, AtomicBoolean(false))

            assertFalse(ArchiveService.isEncrypted(plainZip, ArchiveFormat.ZIP))
            assertTrue(ArchiveService.isEncrypted(lockedZip, ArchiveFormat.ZIP))

            val nodes = ArchiveService.open(lockedZip, ArchiveFormat.ZIP, null, { _, _, _ -> }, AtomicBoolean(false))
            assertEquals(1, nodes.size)
            assertTrue(nodes.first().encrypted)

            val dest = File(root, "extracted.txt")
            val missingPw = runCatching {
                ArchiveService.extractEntry(lockedZip, ArchiveFormat.ZIP, null, "secret.txt", dest)
            }.exceptionOrNull()
            assertTrue(missingPw is PasswordRequiredException)
            assertFalse(dest.exists())

            val wrongPw = runCatching {
                ArchiveService.extractEntry(lockedZip, ArchiveFormat.ZIP, "wrong", "secret.txt", dest)
            }.exceptionOrNull()
            assertTrue(wrongPw is WrongPasswordException)
            assertFalse(dest.exists())

            assertTrue(ArchiveService.extractEntry(lockedZip, ArchiveFormat.ZIP, "pass", "secret.txt", dest))
            assertEquals("top-secret", dest.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encryptedSevenZipDetection() {
        val root = Files.createTempDirectory("openz-7z-pw").toFile()
        try {
            val src = File(root, "secret.txt").apply { writeText("top-secret") }
            val plain7z = File(root, "plain.7z")
            val locked7z = File(root, "locked.7z")
            ArchiveService.create(listOf(src), plain7z, ArchiveFormat.SEVEN_ZIP, null, 5, { _, _, _ -> }, AtomicBoolean(false))
            ArchiveService.create(listOf(src), locked7z, ArchiveFormat.SEVEN_ZIP, "pass", 5, { _, _, _ -> }, AtomicBoolean(false))

            assertFalse(ArchiveService.isEncrypted(plain7z, ArchiveFormat.SEVEN_ZIP))
            assertTrue(ArchiveService.isEncrypted(locked7z, ArchiveFormat.SEVEN_ZIP))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun stripExtensionHandlesCompoundAndSingleFormats() {
        assertEquals("backup", ArchiveFormat.stripExtension("backup.tar.gz"))
        assertEquals("backup", ArchiveFormat.stripExtension("backup.tar.bz2"))
        assertEquals("backup", ArchiveFormat.stripExtension("backup.tar.xz"))
        assertEquals("backup", ArchiveFormat.stripExtension("backup.7z"))
        assertEquals("backup", ArchiveFormat.stripExtension("backup.zip"))
        assertEquals("my.v2.app", ArchiveFormat.stripExtension("my.v2.app.tar.gz"))
        assertEquals("my.v2.app.zip", ArchiveFormat.suggestedName(ArchiveFormat.ZIP, ArchiveFormat.stripExtension("my.v2.app.tar.gz")))
    }

    @Test
    fun numberedNameAndUniqueNamePreserveExtension() {
        assertEquals("notes (1).txt", FileOps.numberedName("notes.txt", 1))
        assertEquals("notes (2).txt", FileOps.numberedName("notes.txt", 2))
        assertEquals("backup (1).tar.gz", FileOps.numberedName("backup.tar.gz", 1))
        assertEquals("README (1)", FileOps.numberedName("README", 1))
        val existing = setOf("Notes.txt", "notes (1).txt")
        assertEquals("notes (2).txt", FileOps.uniqueName(existing, "notes.txt"))
    }

    @Test(expected = WrongPasswordException::class)
    fun extractEncryptedSevenZipWithWrongPasswordThrowsWrongPassword() {
        val root = Files.createTempDirectory("openz-7z-wrongpw").toFile()
        try {
            val src = File(root, "secret.txt").apply { writeText("top-secret") }
            val locked7z = File(root, "locked.7z")
            ArchiveService.create(listOf(src), locked7z, ArchiveFormat.SEVEN_ZIP, "pass", 5, { _, _, _ -> }, AtomicBoolean(false))
            val outDir = File(root, "out").apply { mkdirs() }
            ArchiveService.extract(locked7z, ArchiveFormat.SEVEN_ZIP, "wrong", outDir, { _, _, _ -> }, AtomicBoolean(false))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cacheCleanerPrunesTempDirsAndCapsImageCache() {
        val root = Files.createTempDirectory("openz-cache-clean").toFile()
        try {
            val saf = File(root, "saf").apply { mkdirs() }
            val install = File(root, "install").apply { mkdirs() }
            File(saf, "a.tmp").writeBytes(ByteArray(1024))
            File(install, "b.apk").writeBytes(ByteArray(2048))
            org.openz.core.fs.CacheCleaner.pruneEphemeral(root)
            assertFalse(saf.exists())
            assertFalse(install.exists())

            val imgCache = File(root, "image_cache").apply { mkdirs() }
            val oldFile = File(imgCache, "old.bin").apply {
                writeBytes(ByteArray(500))
                setLastModified(1000L)
            }
            val newFile = File(imgCache, "new.bin").apply {
                writeBytes(ByteArray(500))
                setLastModified(2000L)
            }
            org.openz.core.fs.CacheCleaner.pruneDirectory(imgCache, 600L)
            assertFalse(oldFile.exists())
            assertTrue(newFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun extractSelectedCopiesFolderAndDetectsPassword() {
        val root = Files.createTempDirectory("openz-extract-sel").toFile()
        try {
            val dir = File(root, "dir").apply { mkdirs() }
            File(dir, "a.txt").writeText("alpha")
            File(dir, "b.txt").writeText("beta")
            val other = File(root, "other.txt").apply { writeText("gamma") }
            val zip = File(root, "locked.zip")
            ArchiveService.create(listOf(dir, other), zip, ArchiveFormat.ZIP, "pass", 5, { _, _, _ -> }, AtomicBoolean(false))

            val outDir = File(root, "out").apply { mkdirs() }
            val missing = runCatching {
                ArchiveService.extractSelected(zip, ArchiveFormat.ZIP, null, "", listOf("dir" to true), outDir, { _, _, _ -> }, AtomicBoolean(false))
            }.exceptionOrNull()
            assertTrue(missing is PasswordRequiredException)

            val wrong = runCatching {
                ArchiveService.extractSelected(zip, ArchiveFormat.ZIP, "wrong", "", listOf("dir" to true), outDir, { _, _, _ -> }, AtomicBoolean(false))
            }.exceptionOrNull()
            assertTrue(wrong is WrongPasswordException)

            val errs = ArchiveService.extractSelected(zip, ArchiveFormat.ZIP, "pass", "", listOf("dir" to true), outDir, { _, _, _ -> }, AtomicBoolean(false))
            assertTrue(errs.isEmpty())
            assertEquals("alpha", File(outDir, "dir/a.txt").readText())
            assertEquals("beta", File(outDir, "dir/b.txt").readText())
            assertFalse(File(outDir, "other.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
