package com.example

import com.example.model.NewsCategorizer
import com.example.model.NewsCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class NewsCategorizerTest {

    private fun sections(title: String) = NewsCategorizer.sectionsOf(title, "")

    @Test
    fun sportsStayOutOfOtherSections() {
        assertEquals(setOf(NewsCategory.SPORTS), sections("المنتخب العراقي يفوز على الأردن في البصرة"))
        assertEquals(setOf(NewsCategory.SPORTS), sections("نادي النفط يتعادل في الدوري العراقي"))
    }

    @Test
    fun holidaysNeedAHolidayNotJustAMinistry() {
        assertEquals(setOf(NewsCategory.HOLIDAYS), sections("تعطيل الدوام الرسمي يوم الأحد"))
        assertEquals(emptySet<NewsCategory>(), sections("وزارة التربية تفتتح مدرسة جديدة"))
    }

    @Test
    fun wordsAreMatchedWhole() {
        assertEquals(emptySet<NewsCategory>(), sections("استقرار الأوضاع الأمنية"))
        assertEquals(setOf(NewsCategory.ECONOMY), sections("ارتفاع أسعار الدولار"))
        assertEquals(setOf(NewsCategory.GOVERNORATES), sections("حريق في سوق بالموصل"))
        assertEquals(setOf(NewsCategory.GOVERNORATES), sections("خدمات جديدة للبصرة"))
    }

    @Test
    fun kurdishSuffixes() {
        assertEquals(setOf(NewsCategory.HOLIDAYS), sections("پشووی فەرمی ڕاگەیەندرا"))
    }

    @Test
    fun provinceNamesMatchWithPrefixes() {
        assertEquals(true, NewsCategorizer.mentionsProvince("مشروع جديد للموصل", "الموصل (نينوى)", "مووسڵ (نەینەوا)"))
        assertEquals(true, NewsCategorizer.mentionsProvince("أمطار في صلاح الدين", "صلاح الدين", "سەڵاحەدین"))
        assertEquals(false, NewsCategorizer.mentionsProvince("أمطار في البصرة", "بغداد", "بەغدا"))
    }
}
