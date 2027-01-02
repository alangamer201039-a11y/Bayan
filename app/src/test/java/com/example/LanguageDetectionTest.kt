package com.example

import com.example.data.remote.NewsTranslationFilter.Companion.detectLanguage
import com.example.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageDetectionTest {
    @Test
    fun `Kurdish headline with Arabic words is Kurdish`() {
        val title = "لوفتهانزا گەشتەکانی إلى أربيل و بغداد راگرت"
        assertEquals(AppLanguage.KURDISH, detectLanguage(title))
        assertEquals(AppLanguage.KURDISH, detectLanguage("$title $title"))
    }

    @Test
    fun `Arabic headline stays Arabic even with one Kurdish name`() {
        assertEquals(AppLanguage.ARABIC, detectLanguage("وزارة الكهرباء تعلن زيادة ساعات التجهيز في بغداد"))
        assertEquals(AppLanguage.ARABIC, detectLanguage("محافظ هەولێر يعلن عن مشروع جديد في المحافظة"))
    }
}
