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
}
