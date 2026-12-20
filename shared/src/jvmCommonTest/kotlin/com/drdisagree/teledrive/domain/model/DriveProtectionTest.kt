package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Avisos dos discos nas 8 línguas do Teldra, iguais aos do PC (src/canais.js, LINGUAS). */
class DriveProtectionTest {

    @Test
    fun `cada lingua da app tem os seus avisos`() {
        val codes = mapOf(
            "pt-PT" to "pt", "pt-BR" to "pt-BR", "en" to "en", "zh-CN" to "zh",
            "es" to "es", "it" to "it", "id" to "id", "in-ID" to "id", "ru" to "ru", "de" to "en",
        )
        for ((code, lang) in codes) assertEquals(code, lang, DriveProtection.languageOf(code))
        for (code in AppLanguage.entries.filter { it != AppLanguage.SYSTEM }.map { it.code }) {
            val lang = DriveProtection.languageOf(code)
            assertTrue(code, lang == "en" || DriveProtection.texts(lang) !== DriveProtection.texts("en"))
        }
    }

    @Test
    fun `o fim do titulo sai em qualquer lingua`() {
        for (lang in listOf("pt", "pt-BR", "en", "zh", "es", "it", "id", "ru")) {
            val title = DriveProtection.protectedTitle("TeleDrive Fotos", lang)
            assertEquals("TeleDrive Fotos", DriveProtection.stripSuffix(title))
            assertTrue(DriveProtection.pinnedText(lang).endsWith(DriveProtection.PINNED_MARK))
        }
    }
}
