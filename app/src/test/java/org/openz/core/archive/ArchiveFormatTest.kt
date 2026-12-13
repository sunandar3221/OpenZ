package org.openz.core.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveFormatTest {

    @Test
    fun detectsChainedTarSuffixesFirst() {
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.detect("backup.tar.gz"))
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.detect("backup.TGZ"))
        assertEquals(ArchiveFormat.TAR_BZ2, ArchiveFormat.detect("a.tar.bz2"))
        assertEquals(ArchiveFormat.TAR_BZ2, ArchiveFormat.detect("a.tbz2"))
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormat.detect("a.txz"))
        assertEquals(ArchiveFormat.TAR, ArchiveFormat.detect("a.tar"))
        assertEquals(ArchiveFormat.GZIP, ArchiveFormat.detect("a.gz"))
    }

    @Test
    fun detectsZipFamily() {
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.detect("app.apk"))
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.detect("book.epub"))
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.detect("Files.ZIP"))
        assertEquals(ArchiveFormat.SEVEN_ZIP, ArchiveFormat.detect("x.7z"))
        assertEquals(ArchiveFormat.RAR, ArchiveFormat.detect("x.rar"))
    }

    @Test
    fun ignoresUnknownAndNull() {
        assertNull(ArchiveFormat.detect("photo.jpg"))
        assertNull(ArchiveFormat.detect(""))
        assertNull(ArchiveFormat.detect(null))
    }

    @Test
    fun creationSuffixMatchesFormat() {
        assertEquals("name.zip", ArchiveFormat.suggestedName(ArchiveFormat.ZIP, "name"))
        assertEquals("name.tar.gz", ArchiveFormat.suggestedName(ArchiveFormat.TAR_GZ, "name"))
        assertEquals("name.zip", ArchiveFormat.suggestedName(ArchiveFormat.ZIP, "name.zip"))
    }

    @Test
    fun createFormatsAreWritableContainers() {
        val formats = ArchiveFormat.createFormats
        assertEquals(true, formats.contains(ArchiveFormat.ZIP))
        assertEquals(true, formats.contains(ArchiveFormat.SEVEN_ZIP))
        assertEquals(false, formats.contains(ArchiveFormat.RAR))
        assertEquals(false, formats.contains(ArchiveFormat.GZIP))
    }

    @Test
    fun zipAndSevenZipEncrypt() {
        assertEquals(true, ArchiveFormat.ZIP.encryptable)
        assertEquals(true, ArchiveFormat.SEVEN_ZIP.encryptable)
        assertEquals(false, ArchiveFormat.TAR_GZ.encryptable)
    }
}
