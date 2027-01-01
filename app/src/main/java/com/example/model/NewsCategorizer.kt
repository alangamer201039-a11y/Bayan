package com.example.model

import java.util.concurrent.ConcurrentHashMap

/**
 * Decides which sections an article belongs to from its own text. The feed that delivered
 * it is not used: general feeds are shared between sections, which mixed them up.
 */
object NewsCategorizer {

    // Arabic words match whole, with the usual attached prefixes (و ف ب ك ل ال).
    private fun arabic(vararg words: String): Regex {
        val alternatives = words.joinToString("|") { phrase ->
            phrase.split(" ").joinToString("\\s+") { "(?:[وف])?(?:(?:[بك])?ال|لل|[بكل])?" + normalize(it) }
        }
        return Regex("(?<![\\p{L}])(?:$alternatives)(?![\\p{L}])")
    }

    // Kurdish attaches suffixes (ەکە، ی، ان), so only the start of the word is fixed.
    private fun kurdish(vararg stems: String): Regex =
        Regex("(?<![\\p{L}])(?:${stems.joinToString("|") { normalize(it) }})")

    private fun normalize(text: String): String = text
        .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ة', 'ه').replace('ى', 'ي')

    private val sports = listOf(
        arabic(
            "رياضة", "رياضي", "رياضية", "منتخب", "المنتخب", "دوري نجوم", "دوري العراقي", "دوري الممتاز",
            "دوري ابطال", "الدوري", "للدوري", "كرة القدم", "كرة السلة", "مباراة", "مباريات", "ملعب", "لاعب", "لاعبين", "مدرب",
            "كأس", "بطولة", "مونديال", "اولمبي", "اولمبية"
        ),
        kurdish("وەرزش", "تۆپی پێ", "هەڵبژاردە", "خولی", "یاریزان", "پاڵەوان")
    )

    private val holidays = listOf(
        arabic(
            "عطلة", "عطلات", "العطل", "تعطيل الدوام", "تعطيل دوام", "يعطل الدوام", "تعطل الدوام",
            "اجازة رسمية"
        ),
        kurdish("پشوو", "ڕاگرتنی دەوام", "دەوام ڕادەگ")
    )

    private val economy = listOf(
        arabic(
            "اقتصاد", "اقتصادي", "اقتصادية", "نفط", "نفطي", "نفطية", "اوبك", "غاز", "البنك المركزي",
            "مصرف", "مصارف", "دولار", "دينار", "موازنة", "رواتب", "استثمار", "اسعار", "تجارة"
        ),
        kurdish("ئابووری", "نەوت", "بودجە", "دینار", "دۆلار", "مووچە", "وەبەرهێنان")
    )

    private val technology = listOf(
        arabic(
            "تكنولوجيا", "تقنية", "تقنيات", "رقمي", "رقمية", "ذكاء اصطناعي", "ذكاء الاصطناعي", "انترنت",
            "مشروع", "مشاريع", "طريق التنمية", "ميناء الفاو", "مترو"
        ),
        kurdish("تەکنەلۆژیا", "پڕۆژە", "دیجیتاڵ", "ئینتەرنێت")
    )

    private val decisions = listOf(
        arabic(
            "مجلس الوزراء", "مجلس وزراء", "قرار", "قرارا", "قرارات", "يقرر", "تقرر", "مرسوم",
            "انتاج", "الانتاج الوطني"
        ),
        kurdish("بڕیار", "ئەنجومەنی وەزیران", "بەرهەمهێنان")
    )

    private val international = listOf(
        arabic(
            "ايران", "طهران", "تركيا", "انقرة", "السعودية", "امريكا", "امريكي", "امريكية", "واشنطن",
            "ترامب", "سوريا", "الاردن", "الكويت", "روسيا", "الصين", "اسرائيل", "غزة", "لبنان", "قطر",
            "الامارات", "مصر", "اوروبا", "الامم المتحدة", "مجلس الامن"
        ),
        kurdish("ئێران", "تورکیا", "ئەمریکا", "سووریا", "ڕووسیا", "نێودەوڵەتی")
    )

    private val governorates: List<Regex> by lazy {
        val arabicNames = IraqiProvinces.all.flatMap { province ->
            province.nameAr.replace(")", "").split(" (").map { it.removePrefix("ال") }
        }
        val kurdishNames = IraqiProvinces.all.flatMap { province ->
            province.nameCkb.replace(")", "").split(" (")
        }
        listOf(
            arabic(*(arabicNames + listOf("محافظة", "محافظ", "محافظات")).toTypedArray()),
            kurdish(*(kurdishNames + "پارێزگا").toTypedArray())
        )
    }

    private val cache = ConcurrentHashMap<Pair<String, String>, Set<NewsCategory>>()

    /** Sections this article belongs to, most specific first. Empty means "All" only. */
    fun sectionsOf(title: String, summary: String): Set<NewsCategory> {
        val key = title to summary
        cache[key]?.let { return it }

        val headline = normalize(title)
        val text = headline + " \n " + normalize(summary.take(160))
        fun List<Regex>.found(value: String) = any { it.containsMatchIn(value) }

        val result = LinkedHashSet<NewsCategory>()
        if (sports.found(text)) {
            // Team names contain province and industry words (نادي النفط، اربيل).
            result.add(NewsCategory.SPORTS)
        } else {
            if (holidays.found(text)) result.add(NewsCategory.HOLIDAYS)
            if (economy.found(text)) result.add(NewsCategory.ECONOMY)
            if (technology.found(text)) result.add(NewsCategory.TECH_PROJECTS)
            if (decisions.found(text)) result.add(NewsCategory.DECISIONS_PROD)
            if (international.found(headline)) result.add(NewsCategory.INTERNATIONAL)
            if (governorates.found(headline)) result.add(NewsCategory.GOVERNORATES)
        }

        if (cache.size > 2000) cache.clear()
        cache[key] = result
        return result
    }

    private val provinceMatchers = ConcurrentHashMap<String, List<Regex>>()

    /** True when the headline names the province, in Arabic or Kurdish. */
    fun mentionsProvince(title: String, nameAr: String, nameCkb: String): Boolean {
        val matchers = provinceMatchers.getOrPut(nameAr) {
            fun names(value: String) = value.replace(")", "").split(" (")
            listOf(
                arabic(*names(nameAr).map { it.removePrefix("ال") }.toTypedArray()),
                kurdish(*names(nameCkb).toTypedArray())
            )
        }
        val headline = normalize(title)
        return matchers.any { it.containsMatchIn(headline) }
    }

    fun label(title: String, summary: String, language: AppLanguage): String =
        sectionsOf(title, summary).firstOrNull()?.label(language) ?: when (language) {
            AppLanguage.ARABIC -> "أخبار العراق"
            AppLanguage.KURDISH -> "هەواڵی عێراق"
        }
}
