package org.openz.ui.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStringsTest {

    @Test
    fun allFiveLanguagesHaveNonBlankCoreLabels() {
        val codes = listOf("en", "id", "ja", "ko", "es", "auto")
        for (code in codes) {
            val s = stringsForCode(code)
            assertTrue("search blank for $code", s.search.isNotBlank())
            assertTrue("settings blank for $code", s.settings.isNotBlank())
            assertTrue("createArchive blank for $code", s.createArchive.isNotBlank())
            assertTrue("delete blank for $code", s.delete.isNotBlank())
        }
    }

    @Test
    fun explicitCodesResolveToExpectedLanguage() {
        assertEquals(AppLanguage.EN, resolveLanguage("en"))
        assertEquals(AppLanguage.ID, resolveLanguage("id"))
        assertEquals(AppLanguage.JA, resolveLanguage("ja"))
        assertEquals(AppLanguage.KO, resolveLanguage("ko"))
        assertEquals(AppLanguage.ES, resolveLanguage("es"))
    }

    @Test
    fun conflictStringsPresentInAllLanguages() {
        val locales = listOf(
            AppLanguage.EN,
            AppLanguage.ID,
            AppLanguage.JA,
            AppLanguage.KO,
            AppLanguage.ES
        )
        for (lang in locales) {
            val s = stringsFor(lang)
            assertTrue("$lang.overwrite blank", s.overwrite.isNotBlank())
            assertTrue("$lang.merge blank", s.merge.isNotBlank())
            assertTrue("$lang.skip blank", s.skip.isNotBlank())
            assertTrue("$lang.keepBoth blank", s.keepBoth.isNotBlank())
            assertTrue("$lang.applyToAll blank", s.applyToAll.isNotBlank())
            assertTrue("$lang.fileExistsTitle blank", s.fileExistsTitle.isNotBlank())
            assertTrue("$lang.folderExistsTitle blank", s.folderExistsTitle.isNotBlank())
            assertTrue("$lang.fileExistsMessage blank", s.fileExistsMessage("demo.txt").contains("demo.txt"))
            assertTrue("$lang.chooseDestinationFolder blank", s.chooseDestinationFolder.isNotBlank())
            assertTrue("$lang.share blank", s.share.isNotBlank())
        }
    }
}
