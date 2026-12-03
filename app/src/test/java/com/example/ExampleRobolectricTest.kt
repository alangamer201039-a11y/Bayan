package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.RssNewsService
import com.example.data.remote.WeatherClient
import com.example.model.AppLanguage
import com.example.model.IraqRelevanceFilter
import com.example.model.IraqiProvinces
import com.example.model.NewsArticle
import com.example.model.NewsCategory
import com.example.model.OfficialFeeds
import com.example.model.ProvinceWeather
import com.example.model.SourceTrustLevel
import com.example.model.TrustedSources
import com.example.ui.LocalAppLanguage
import com.example.ui.LocalLocalizedResources
import com.example.ui.components.NewsArticleCard
import com.example.ui.components.WeatherWidget
import com.example.ui.resourcesForLanguage
import com.example.ui.theme.BayanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read app_name string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("بيان العراق", appName)
  }

  @Test
  fun `Sorani Kurdish localization resolves values-ckb strings, provinces, categories, and weather`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val ckbRes = context.resourcesForLanguage(AppLanguage.KURDISH)
    val arRes = context.resourcesForLanguage(AppLanguage.ARABIC)

    assertEquals("سەرەکی", ckbRes.getString(R.string.tab_home))
    assertEquals("بەپەلە", ckbRes.getString(R.string.tab_breaking))
    assertEquals("پاشەکەوت", ckbRes.getString(R.string.tab_saved))
    assertEquals("ڕێکخستن", ckbRes.getString(R.string.tab_settings))
    assertEquals("زمانی بەرنامە", ckbRes.getString(R.string.settings_language_title))
    assertEquals("الرئيسية", arRes.getString(R.string.tab_home))

    assertEquals("پشووە فەرمییەکان", NewsCategory.HOLIDAYS.label(AppLanguage.KURDISH))
    assertEquals("بڕیار و بەرهەمهێنان", NewsCategory.DECISIONS_PROD.label(AppLanguage.KURDISH))
    assertEquals("هەواڵی پارێزگاکان", NewsCategory.GOVERNORATES.label(AppLanguage.KURDISH))

    assertEquals(19, IraqiProvinces.all.size)
    assertTrue(IraqiProvinces.all.all { it.nameCkb.isNotBlank() })
    assertEquals("هەولێر", IraqiProvinces.findByName("أربيل").displayName(AppLanguage.KURDISH))
    assertEquals("سەڵاحەدین", IraqiProvinces.findByName("صلاح الدين").displayName(AppLanguage.KURDISH))
    assertEquals("سلێمانی", IraqiProvinces.findByName("السليمانية").displayName(AppLanguage.KURDISH))
    assertEquals("هەڵەبجە", IraqiProvinces.findByName("حلبجة").displayName(AppLanguage.KURDISH))

    assertEquals("ئاسمانی ساماڵ", WeatherClient.weatherCodeToLocalized(0, AppLanguage.KURDISH))
    assertEquals("باران", WeatherClient.weatherCodeToLocalized(61, AppLanguage.KURDISH))
  }

  @Test
  fun `Kurdish Sorani feeds include Rudaw Sorani, Kurdistan 24 Sorani, and KRG DMI`() {
    val kurdishBreaking = OfficialFeeds.feedsFor(NewsCategory.BREAKING, AppLanguage.KURDISH)
    assertTrue(kurdishBreaking.any { it.url.contains("rudaw.net/rss") })
    assertTrue(kurdishBreaking.any { it.url.contains("kurdistan24.net/ckb/sitemap.xml") })
    assertTrue(kurdishBreaking.any { it.url.contains("gov.krd/ckb/rss") })

    val displayedKurdish = TrustedSources.displayedForLanguage(AppLanguage.KURDISH)
    assertTrue(displayedKurdish.any { it.id == "rudaw_sorani" && it.nameCkb.contains("ڕووداو") })
    assertTrue(displayedKurdish.any { it.id == "kurdistan24_sorani" && it.nameCkb.contains("کوردستان ٢٤") })
    assertTrue(displayedKurdish.any { it.id == "krg_dmi" && it.nameCkb.contains("فەرمانگەی میدیا و زانیاری") })

    assertTrue(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "ئەنجومەنی وەزیرانی هەرێم پشووی فەرمی لە هەولێر و سلێمانی ڕاگەیاند",
        summary = "بەپێی بڕیاری فەرمانگەی میدیا و زانیاری دەوام ڕادەگیرێت.",
        sourceDomain = "gov.krd"
      )
    )
    assertFalse(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "ئەنجامی خولی تۆپی پێی ئینگلتەرا لە لەندەن",
        summary = "یارییەکانی هەفتەی نوێ لە لەندەن و مانچێستەر بەڕێوەچوون.",
        sourceDomain = "rudaw.net"
      )
    )

    val sampleKurdishRss = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0">
        <channel>
          <item>
            <title>هەولێر پڕۆژەیەکی نوێی خزمەتگوزاری جێبەجێ دەکات</title>
            <link>https://www.rudaw.net/sorani/kurdistan/12345</link>
            <pubDate>Fri, 13 Nov 2026 10:00:00 GMT</pubDate>
            <description>لە شاری هەولێر پڕۆژەی نوێی ڕێگاوبان دەستی پێکرد.</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()
    val rudawSorani = TrustedSources.all.first { it.id == "rudaw_sorani" }
    val parsed = RssNewsService().parseRssXml(
      xml = sampleKurdishRss,
      category = NewsCategory.GOVERNORATES,
      forcedSource = rudawSorani,
      language = AppLanguage.KURDISH
    )
    assertEquals(1, parsed.size)
    assertEquals(AppLanguage.KURDISH.code, parsed.first().languageCode)
    assertEquals(SourceTrustLevel.VERIFIED, parsed.first().trustLevel)
    assertEquals("تۆڕی میدیایی ڕووداو (سۆرانی)", parsed.first().source)
  }

  @Test
  fun `IraqiProvinces contains all 19 Iraqi governorates`() {
    val expected = listOf(
      "صلاح الدين", "بغداد", "البصرة", "أربيل", "الموصل (نينوى)",
      "النجف", "كربلاء", "كركوك", "الأنبار", "السليمانية",
      "بابل", "ذي قار", "ديالى", "واسط", "ميسان",
      "المثنى", "القادسية (الديوانية)", "دهوك", "حلبجة"
    )
    assertEquals(19, IraqiProvinces.all.size)
    assertEquals(expected, IraqiProvinces.all.map { it.nameAr })
  }

  @Test
  fun `official FEEDS contains approved official sources and permanently excludes removed ministries`() {
    val breakingFeeds = OfficialFeeds.FEEDS[NewsCategory.BREAKING].orEmpty()
    assertTrue(breakingFeeds.any { it.url.contains("ina.iq") })
    assertTrue(breakingFeeds.any { it.url.contains("alsabaah.iq") })

    val removedIds = setOf("industry", "zeraa", "moch", "moelc", "oil", "mofa", "cabinet", "goviq")
    assertTrue(TrustedSources.all.none { it.id in removedIds })
    assertTrue(TrustedSources.removedLegacyDomains.containsAll(
      listOf("industry.gov.iq", "zeraa.gov.iq", "moch.gov.iq", "moelc.gov.iq", "oil.gov.iq", "mofa.gov.iq", "cabinet.iq", "gov.iq")
    ))

    val officialSources = TrustedSources.all.filter { it.trustLevel == SourceTrustLevel.OFFICIAL }
    assertEquals(
      setOf("ina", "alsabaah", "pmo", "parliament", "krg_dmi", "moedu", "mohesr", "mof", "cbi", "moh", "moi"),
      officialSources.map { it.id }.toSet()
    )

    val (mofaTrust, _) = TrustedSources.classify("وزارة الخارجية", "", "https://mofa.gov.iq/news/1")
    assertEquals(SourceTrustLevel.GENERAL, mofaTrust)
  }

  @Test
  fun `holidays, decisions, and governorates categories and feeds are configured`() {
    assertEquals("العطل الرسمية", NewsCategory.HOLIDAYS.labelAr)
    assertEquals("القرارات والإنتاج", NewsCategory.DECISIONS_PROD.labelAr)
    assertEquals("أخبار المحافظات", NewsCategory.GOVERNORATES.labelAr)

    val holidayFeeds = OfficialFeeds.FEEDS[NewsCategory.HOLIDAYS].orEmpty()
    assertTrue(holidayFeeds.any { it.url.contains("pmo.iq") && it.url.contains("alsabaah.iq") })
    assertTrue(holidayFeeds.any { it.url.contains("epedu.gov.iq") && it.url.contains("moedu.gov.iq") })

    val decisionFeeds = OfficialFeeds.FEEDS[NewsCategory.DECISIONS_PROD].orEmpty()
    assertTrue(decisionFeeds.any { it.url.contains("pmo.iq") && it.url.contains("ina.iq") && it.url.contains("parliament.iq") })
    assertTrue(decisionFeeds.any {
      it.url.contains("mohesr.gov.iq") &&
        it.url.contains("mof.gov.iq") &&
        it.url.contains("moh.gov.iq") &&
        it.url.contains("moi.gov.iq")
    })

    val officialDomains = listOf(
      "https://www.ina.iq/news/1",
      "https://alsabaah.iq/news/2",
      "https://pmo.iq/news/10",
      "https://parliament.iq/news/11",
      "https://gov.krd/news/12",
      "https://epedu.gov.iq/news/20",
      "https://moedu.gov.iq/news/21",
      "https://mohesr.gov.iq/news/30",
      "https://mof.gov.iq/news/40",
      "https://cbi.iq/news/50",
      "https://moh.gov.iq/news/60",
      "https://moi.gov.iq/news/70"
    )
    officialDomains.forEach { url ->
      val (trust, _) = TrustedSources.classify("مصدر إخباري", "", url)
      assertEquals("Expected OFFICIAL trust for $url", SourceTrustLevel.OFFICIAL, trust)
    }
  }

  @Test
  fun `Kurdistan Region Arabic official and verified sources are integrated across feeds`() {
    val sourceIds = TrustedSources.all.map { it.id }
    assertTrue(sourceIds.containsAll(listOf("rudaw", "kurdistan24", "krg_dmi")))

    val (krgTrust, krgDomain) = TrustedSources.classify(
      "دائرة الإعلام والمعلومات",
      "https://gov.krd/dmi",
      "https://gov.krd/arabic/news/1"
    )
    assertEquals(SourceTrustLevel.OFFICIAL, krgTrust)
    assertEquals("gov.krd", krgDomain)

    val (rudawTrust, rudawDomain) = TrustedSources.classify(
      "شبكة رووداو الإعلامية",
      "https://www.rudawarabia.net",
      "https://www.rudawarabia.net/arabic/kurdistan/1"
    )
    assertEquals(SourceTrustLevel.VERIFIED, rudawTrust)
    assertEquals("rudawarabia.net", rudawDomain)

    val (k24Trust, k24Domain) = TrustedSources.classify(
      "كوردستان 24",
      "https://www.kurdistan24.net/ar",
      "https://www.kurdistan24.net/ar/story/123"
    )
    assertEquals(SourceTrustLevel.VERIFIED, k24Trust)
    assertEquals("kurdistan24.net", k24Domain)

    val holidayFeeds = OfficialFeeds.FEEDS[NewsCategory.HOLIDAYS].orEmpty()
    assertTrue(holidayFeeds.any {
      it.url.contains("gov.krd") &&
        it.url.contains("rudawarabia.net") &&
        it.url.contains("kurdistan24.net")
    })

    val decisionFeeds = OfficialFeeds.FEEDS[NewsCategory.DECISIONS_PROD].orEmpty()
    assertTrue(decisionFeeds.any {
      it.url.contains("gov.krd") &&
        it.url.contains("rudawarabia.net") &&
        it.url.contains("kurdistan24.net")
    })

    val govFeeds = OfficialFeeds.FEEDS[NewsCategory.GOVERNORATES].orEmpty()
    assertTrue(govFeeds.any { it.url.contains("rudawarabia.net") })
    assertTrue(govFeeds.any { it.url.contains("kurdistan24.net") })
    assertTrue(govFeeds.any { it.url.contains("gov.krd") })

    assertTrue(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "دائرة الإعلام والمعلومات تعلن جدول العطل الرسمية في الإقليم",
        summary = "بيان رسمي حول عطلة نهاية الأسبوع والمناسبات الرسمية.",
        sourceDomain = "gov.krd"
      )
    )
  }

  @Test
  fun `IraqRelevanceFilter rejects foreign-only news and keeps Iraq news`() {
    assertFalse(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "ارتفاع مؤشرات البورصة الأوروبية في ختام التداولات",
        summary = "سجلت الأسهم الأوروبية مكاسب جديدة اليوم في باريس ولندن.",
        sourceDomain = "ina.iq"
      )
    )
    assertTrue(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "تأهيل شبكة الطرق الرئيسية في البصرة وبغداد",
        summary = "أعلنت وزارة الإعمار خطة جديدة لتطوير الممرات المرورية.",
        sourceDomain = "ina.iq"
      )
    )
    assertTrue(
      IraqRelevanceFilter.isRelatedToIraq(
        title = "إعلان تعطيل الدوام الرسمي ليوم غد في عموم الدوائر",
        summary = "أعلنت الأمانة العامة لمجلس الوزراء تعطيل الدوام الرسمي.",
        sourceDomain = "cabinet.iq"
      )
    )
  }

  @Test
  fun `parseRssXml extracts official source and trust level`() {
    val sampleRss = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0">
        <channel>
          <item>
            <title>بغداد تفتتح مشروعاً جديداً للنقل الحضري - وكالة الأنباء العراقية</title>
            <link>https://news.google.com/rss/articles/123</link>
            <source url="https://www.ina.iq">وكالة الأنباء العراقية</source>
            <pubDate>Fri, 13 Nov 2026 10:00:00 GMT</pubDate>
            <description>&lt;p&gt;أعلنت الجهات المعنية في بغداد عن إطلاق خطة لتحديث خطوط النقل العام.&lt;/p&gt;</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    val items = RssNewsService().parseRssXml(sampleRss, NewsCategory.GOVERNORATES)
    assertEquals(1, items.size)
    val item = items.first()
    assertEquals("بغداد تفتتح مشروعاً جديداً للنقل الحضري", item.title)
    assertEquals("وكالة الأنباء العراقية", item.source)
    assertEquals(SourceTrustLevel.OFFICIAL, item.trustLevel)
    assertEquals("ina.iq", item.sourceDomain)
    assertTrue(item.summary.contains("إطلاق خطة لتحديث خطوط النقل العام"))
  }

  @Test
  fun `weatherCodeToArabic maps clear sky correctly`() {
    assertEquals("سماء صافية", WeatherClient.weatherCodeToArabic(0))
  }

  @Test
  fun `NewsTranslationFilter detects Arabic vs Sorani Kurdish accurately`() {
    assertEquals(
      AppLanguage.ARABIC,
      com.example.data.remote.NewsTranslationFilter.detectLanguage(
        "الأمانة العامة لمجلس الوزراء تعلن تعطيل الدوام الرسمي في بغداد"
      )
    )
    assertEquals(
      AppLanguage.KURDISH,
      com.example.data.remote.NewsTranslationFilter.detectLanguage(
        "ئەنجومەنی وەزیران پشووی فەرمی لە هەولێر و سلێمانی ڕاگەیاند"
      )
    )
  }

  @Test
  fun `NewsTranslationFilter translates official terms consistently in both directions`() = kotlinx.coroutines.runBlocking {
    val filter = com.example.data.remote.NewsTranslationFilter(enableNetworkTranslation = false)

    val arabicArticle = com.example.model.NewsArticle(
      id = "ar1",
      categoryId = NewsCategory.HOLIDAYS.id,
      isBreaking = false,
      source = "الأمانة العامة لمجلس الوزراء",
      sourceDomain = "cabinet.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "الأمانة العامة لمجلس الوزراء تعلن تعطيل الدوام الرسمي في بغداد",
      summary = "وزارة التربية تؤكد أن القرار يشمل عطلة رسمية في عموم المحافظات.",
      link = "https://cabinet.iq/news/100",
      languageCode = AppLanguage.ARABIC.code
    )

    val toKurdish = filter.translateArticle(arabicArticle, AppLanguage.KURDISH)
    assertEquals(AppLanguage.KURDISH.code, toKurdish.languageCode)
    assertTrue(toKurdish.title.contains("ئەمیندارێتی گشتی ئەنجومەنی وەزیران"))
    assertTrue(toKurdish.title.contains("ڕاگرتنی دەوامی فەرمی"))
    assertTrue(toKurdish.title.contains("بەغدا"))
    assertTrue(toKurdish.summary.contains("وەزارەتی پەروەردە"))
    assertTrue(toKurdish.summary.contains("پشووی فەرمی"))
    assertEquals(arabicArticle.title, toKurdish.originalTitle)
    assertEquals(AppLanguage.ARABIC.code, toKurdish.originalLanguageCode)

    // Re-translating back to Arabic must preserve the clean original Arabic content
    val backToArabic = filter.translateArticle(toKurdish, AppLanguage.ARABIC)
    assertEquals(AppLanguage.ARABIC.code, backToArabic.languageCode)
    assertEquals(arabicArticle.title, backToArabic.title)

    val kurdishArticle = com.example.model.NewsArticle(
      id = "ckb1",
      categoryId = NewsCategory.DECISIONS_PROD.id,
      isBreaking = false,
      source = "فەرمانگەی میدیا و زانیاری (KRG)",
      sourceDomain = "gov.krd",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "فەرمانگەی میدیا و زانیاری و حکومەتی هەرێمی کوردستان لە هەولێر ڕایگەیاند",
      summary = "وەزارەتی پەروەردە دەربارەی پشووی فەرمی و ڕاگرتنی دەوامی فەرمی بڕیاری دا.",
      link = "https://gov.krd/ckb/news/200",
      languageCode = AppLanguage.KURDISH.code
    )

    val toArabic = filter.translateArticle(kurdishArticle, AppLanguage.ARABIC)
    assertEquals(AppLanguage.ARABIC.code, toArabic.languageCode)
    assertTrue(toArabic.title.contains("دائرة الإعلام والمعلومات"))
    assertTrue(toArabic.title.contains("حكومة إقليم كردستان"))
    assertTrue(toArabic.title.contains("أربيل"))
    assertTrue(toArabic.summary.contains("وزارة التربية"))
    assertTrue(toArabic.summary.contains("عطلة رسمية"))
    assertTrue(toArabic.summary.contains("تعطيل الدوام الرسمي"))
  }

  @Test
  fun `NewsTranslationFilter enforces official terminology and parses Google Translate JSON`() {
    val filter = com.example.data.remote.NewsTranslationFilter(enableNetworkTranslation = false)
    val enforcedCkb = filter.enforceOfficialTerms(
      translatedText = "سکرتاریەتی گشتی ئەنجومەنی وەزیران پشووێکی فەرمی لە هه‌ولێر راگەیاند",
      originalText = "الأمانة العامة لمجلس الوزراء تعلن عطلة رسمية في أربيل",
      targetLanguage = AppLanguage.KURDISH
    )
    assertTrue(enforcedCkb.contains("ئەمیندارێتی گشتی ئەنجومەنی وەزیران"))
    assertTrue(enforcedCkb.contains("پشووی فەرمی"))
    assertTrue(enforcedCkb.contains("هەولێر"))

    val sampleJson = """[[["ئەمیندارێتی گشتی ئەنجومەنی وەزیران ","الأمانة العامة لمجلس الوزراء",null,null,1],["پشووی فەرمی ڕادەگەیەنێت","تعلن عطلة رسمية",null,null,1]],null,"ar"]"""
    val parsed = filter.parseGoogleTranslateJson(sampleJson)
    assertEquals("ئەمیندارێتی گشتی ئەنجومەنی وەزیران پشووی فەرمی ڕادەگەیەنێت", parsed)
  }

  @Test
  fun `OfficialFeeds unifiedFeedsFor merges Arabic and Kurdish official sources`() {
    val unifiedBreaking = OfficialFeeds.unifiedFeedsFor(NewsCategory.BREAKING)
    assertTrue(unifiedBreaking.any { it.url.contains("ina.iq") })
    assertTrue(unifiedBreaking.any { it.url.contains("rudaw.net/rss") })
    assertTrue(unifiedBreaking.any { it.url.contains("kurdistan24.net/ckb/sitemap.xml") })
    assertTrue(unifiedBreaking.any { it.url.contains("gov.krd/ckb/rss") })

    val unifiedHolidays = OfficialFeeds.unifiedFeedsFor(NewsCategory.HOLIDAYS)
    assertTrue(unifiedHolidays.any { it.url.contains("pmo.iq") })
    assertTrue(unifiedHolidays.any { it.url.contains("epedu.gov.iq") })
    assertTrue(unifiedHolidays.any { it.url.contains("gov.krd/ckb/rss") })
  }

  @Test
  fun `parseRssXml extracts official images from media content, enclosure, thumbnail, and HTML img tags`() {
    val rssWithImages = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
        <channel>
          <item>
            <title>مجلس الوزراء يقر مشروعاً وطنياً في بغداد</title>
            <link>https://www.ina.iq/news/1</link>
            <media:content url="https://www.ina.iq/uploads/project.jpg?w=800&amp;q=80" medium="image" type="image/jpeg" />
            <description>تفاصيل المشروع الخدمي الجديد في بغداد.</description>
          </item>
          <item>
            <title>وزارة التربية تعلن جدول الامتحانات في البصرة</title>
            <link>https://epedu.gov.iq/news/2</link>
            <enclosure url="https://epedu.gov.iq/media/exams.png" type="image/png" />
            <description>توجيهات رسمية للطلبة في عموم المحافظات.</description>
          </item>
          <item>
            <title>حكومة إقليم كردستان تفتتح طريقاً في أربيل</title>
            <link>https://gov.krd/news/3</link>
            <media:thumbnail url="/images/erbil_road.webp" />
            <description>مشروع خدمي متكامل في محافظة أربيل.</description>
          </item>
          <item>
            <title>بيان رسمي من وزارة الكهرباء حول الإنتاج في ذي قار</title>
            <link>https://moelc.gov.iq/news/4</link>
            <description>&lt;img src="https://moelc.gov.iq/1x1.gif" /&gt;&lt;img src="https://moelc.gov.iq/assets/station.jpg" /&gt;&lt;p&gt;زيادة ساعات التجهيز في ذي قار.&lt;/p&gt;</description>
          </item>
          <item>
            <title>إعلان عطلة رسمية ليوم الخميس في العراق</title>
            <link>https://cabinet.iq/news/5</link>
            <description>الأمانة العامة لمجلس الوزراء تعلن تعطيل الدوام الرسمي.</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    val items = RssNewsService().parseRssXml(rssWithImages, NewsCategory.DECISIONS_PROD)
    assertEquals(5, items.size)
    assertEquals("https://www.ina.iq/uploads/project.jpg?w=800&q=80", items[0].imageUrl)
    assertEquals("https://epedu.gov.iq/media/exams.png", items[1].imageUrl)
    assertEquals("https://gov.krd/images/erbil_road.webp", items[2].imageUrl)
    assertEquals("https://moelc.gov.iq/assets/station.jpg", items[3].imageUrl)
    assertNull(items[4].imageUrl)
  }

  @Test
  fun `FeaturedHeroCard and NewsArticleCard render images conditionally when imageUrl is present`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)

    val withImage = NewsArticle(
      id = "with_img",
      categoryId = NewsCategory.DECISIONS_PROD.id,
      isBreaking = false,
      source = "وكالة الأنباء العراقية",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "بغداد تطلق المرحلة الجديدة من طريق التنمية",
      summary = "تفاصيل المشروع الوطني الاستراتيجي في العراق.",
      link = "https://www.ina.iq/1",
      imageUrl = "android.resource://${context.packageName}/${R.drawable.img_iraq_editorial_banner}"
    )
    val withoutImage = NewsArticle(
      id = "no_img",
      categoryId = NewsCategory.HOLIDAYS.id,
      isBreaking = false,
      source = "الأمانة العامة لمجلس الوزراء",
      sourceDomain = "cabinet.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "تعطيل الدوام الرسمي يوم غد في عموم المحافظات",
      summary = "أعلنت الأمانة العامة لمجلس الوزراء أن يوم غد عطلة رسمية.",
      link = "https://cabinet.iq/2",
      imageUrl = null
    )

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          androidx.compose.foundation.layout.Column {
            com.example.ui.components.FeaturedHeroCard(
              article = withImage,
              onArticleClick = {},
              onToggleSave = {}
            )
            NewsArticleCard(
              article = withImage,
              onArticleClick = {},
              onToggleSave = {}
            )
            NewsArticleCard(
              article = withoutImage,
              onArticleClick = {},
              onToggleSave = {}
            )
          }
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("featured_article_card_with_img").assertIsDisplayed()
    composeTestRule.onNodeWithTag("featured_hero_image", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("article_card_with_img").assertIsDisplayed()
    composeTestRule.onNodeWithTag("article_image_with_img", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("article_card_no_img").assertIsDisplayed()
    composeTestRule.onNodeWithTag("article_image_no_img", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun `IraqiProvinces validates Iraq bounds and resolves nearest governorate from user coordinates`() {
    assertTrue(IraqiProvinces.isWithinIraqBounds(33.31, 44.36)) // Baghdad
    assertTrue(IraqiProvinces.isWithinIraqBounds(36.19, 44.01)) // Erbil
    assertTrue(IraqiProvinces.isWithinIraqBounds(30.51, 47.78)) // Basra
    assertFalse(IraqiProvinces.isWithinIraqBounds(37.42, -122.08)) // Mountain View
    assertFalse(IraqiProvinces.isWithinIraqBounds(51.50, -0.12)) // London

    assertEquals("بغداد", IraqiProvinces.nearestProvince(33.32, 44.37).nameAr)
    assertEquals("أربيل", IraqiProvinces.nearestProvince(36.20, 44.02).nameAr)
    assertEquals("البصرة", IraqiProvinces.nearestProvince(30.52, 47.77).nameAr)
  }

  @Test
  fun `WeatherWidget displays GPS-detected Iraq location weather and controls cleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    val sampleWeather = ProvinceWeather(
      provinceName = "بغداد",
      temperatureCelsius = 27,
      conditionAr = "سماء صافية",
      weatherCode = 0,
      apparentTempCelsius = 26,
      humidityPercent = 32,
      windSpeedKmh = 14,
      isDay = true,
      isFromGpsLocation = true
    )

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          WeatherWidget(
            weather = sampleWeather,
            selectedProvince = "بغداد",
            isWeatherLoading = false,
            isDetectingLocation = false,
            onLocateGranted = {},
            onLocationPermissionDenied = {},
            onRefreshWeather = {},
            onProvinceClick = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("weather_widget").assertIsDisplayed()
    composeTestRule.onNodeWithTag("weather_iraq_flag", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("weather_widget_temp", useUnmergedTree = true).assertTextContains("27°C")
    composeTestRule.onNodeWithTag("weather_widget_condition", useUnmergedTree = true).assertTextContains("سماء صافية")
    composeTestRule.onNodeWithTag("weather_widget_location", useUnmergedTree = true).assertTextContains("موقعك الحالي • بغداد")
    composeTestRule.onNodeWithTag("weather_widget_locate_button", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("weather_widget_refresh_button", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun `BayanTopHeader displays official Iraq flag emblem beside app brand`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val ckbRes = context.resourcesForLanguage(AppLanguage.KURDISH)
    assertEquals("ئاڵای کۆماری عێراق", ckbRes.getString(R.string.cd_iraq_flag))
    assertEquals("علم جمهورية العراق", context.getString(R.string.cd_iraq_flag))

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides context.resourcesForLanguage(AppLanguage.ARABIC)
      ) {
        BayanTheme {
          com.example.ui.components.BayanTopHeader(
            selectedProvince = "بغداد",
            weather = null,
            isDarkTheme = true,
            isLoading = false,
            isSearchVisible = false,
            searchQuery = "",
            showCategories = true,
            selectedCategory = NewsCategory.ALL,
            onBrandClick = {},
            onProvinceClick = {},
            onRefreshClick = {},
            onSearchToggleClick = {},
            onThemeToggleClick = {},
            onSearchQueryChange = {},
            onClearSearch = {},
            onCategorySelected = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("brand_logo").assertIsDisplayed()
    composeTestRule.onNodeWithTag("header_iraq_flag", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun `parseRssXml extracts full multi-paragraph content encoded over short description and avoids placeholder`() {
    val rss = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
        <channel>
          <item>
            <title>الأمانة العامة لمجلس الوزراء تعلن خطة المشاريع الوطنية في بغداد</title>
            <link>https://www.ina.iq/news/777</link>
            <description>مقتطف قصير حول خطة المشاريع في بغداد.</description>
            <content:encoded><![CDATA[
              <p>أعلنت الأمانة العامة لمجلس الوزراء اليوم إطلاق حزمة جديدة من المشاريع الخدمية والتنموية في محافظة بغداد وعدد من المحافظات.</p>
              <p>وأكد المتحدث الرسمي أن الخطة تشمل تأهيل شبكات الكهرباء والطرق الرئيسية وبناء مدارس جديدة بالتنسيق مع وزارة التربية العراقية.</p>
              <p>وأشار البيان إلى أن العمل سيبدأ مطلع الأسبوع المقبل وفق جدول زمني محدد لضمان جودة التنفيذ.</p>
            ]]></content:encoded>
          </item>
          <item>
            <title>خبر عاجل من العراق بدون وصف مرفق - وكالة الأنباء العراقية</title>
            <link>https://news.google.com/rss/articles/CBMiLmh0dHBzOi8vd3d3LmluYS5pcS9uZXdzLzU1NS5odG1s0gEA</link>
            <source url="https://www.ina.iq">وكالة الأنباء العراقية</source>
            <description>&lt;a href="https://news.google.com"&gt;خبر عاجل من العراق بدون وصف مرفق&lt;/a&gt;</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    val items = RssNewsService().parseRssXml(rss, NewsCategory.DECISIONS_PROD)
    assertEquals(2, items.size)

    val richItem = items[0]
    assertEquals("مقتطف قصير حول خطة المشاريع في بغداد.", richItem.summary)
    assertTrue(!richItem.fullContent.isNullOrBlank())
    assertTrue(richItem.fullContent!!.contains("\n\n"))
    assertTrue(richItem.fullContent!!.contains("الأمانة العامة لمجلس الوزراء"))
    assertTrue(richItem.fullContent!!.contains("تأهيل شبكات الكهرباء"))
    assertTrue(richItem.fullContent!!.contains("مطلع الأسبوع المقبل"))

    val shortItem = items[1]
    assertFalse(shortItem.summary.contains("تفاصيل الخبر كاملة متوفرة عبر المصدر الرسمي"))
    assertNull(shortItem.fullContent)
  }

  @Test
  fun `ArticleContentFetcher extracts JSON-LD, semantic article paragraphs, og image, and decodes Google News URLs`() {
    val fetcher = com.example.data.remote.ArticleContentFetcher()

    // Legacy CBMi base64 Google News URL pointing to https://www.ina.iq/news/555.html
    val decoded = fetcher.decodeGoogleNewsUrl("https://news.google.com/rss/articles/CBMiLmh0dHBzOi8vd3d3LmluYS5pcS9uZXdzLzU1NS5odG1s0gEA?oc=5")
    assertEquals("https://www.ina.iq/news/555.html", decoded)

    val jsonLdHtml = """
      <html>
        <head>
          <meta property="og:image" content="/uploads/main_news.jpg" />
          <script type="application/ld+json">
            {
              "@context": "https://schema.org",
              "@type": "NewsArticle",
              "headline": "افتتاح مشروع طريق التنمية في البصرة",
              "articleBody": "أعلنت الحكومة العراقية اليوم المباشرة بأعمال المرحلة الجديدة من طريق التنمية وميناء الفاو الكبير في البصرة.\n\nوأكدت وزارة النقل أن المشروع سيوفر آلاف فرص العمل ويعزز الربط التجاري الإقليمي."
            }
          </script>
        </head>
        <body><p>إعلان</p></body>
      </html>
    """.trimIndent()

    val extractedJsonLd = fetcher.extractFromHtml(
      html = jsonLdHtml,
      baseUrl = "https://www.ina.iq/news/10",
      titleHint = "افتتاح مشروع طريق التنمية في البصرة"
    )
    assertTrue(extractedJsonLd != null)
    assertEquals("https://www.ina.iq/uploads/main_news.jpg", extractedJsonLd?.imageUrl)
    assertTrue(extractedJsonLd!!.fullText.contains("ميناء الفاو الكبير"))
    assertTrue(extractedJsonLd.fullText.contains("\n\n"))
    assertTrue(extractedJsonLd.fullText.contains("وزارة النقل"))

    val articleHtml = """
      <html>
        <head><meta property="og:image" content="https://gov.krd/media/road.webp" /></head>
        <body>
          <nav><p>الرئيسية | سياسة | اقتصاد | رياضة</p></nav>
          <article class="article-body">
            <h1>بيان حكومة إقليم كردستان في أربيل</h1>
            <p>بيان حكومة إقليم كردستان في أربيل</p>
            <p>أصدرت دائرة الإعلام والمعلومات في حكومة إقليم كردستان بياناً حول جدول العطل الرسمية ومشاريع الخدمات في أربيل والسليمانية.</p>
            <p>وأوضح البيان أن المشاريع الجديدة تشمل تطوير شبكات المياه والكهرباء وتحسين الطرق الرابطة بين المحافظات.</p>
            <p>جميع الحقوق محفوظة © 2026</p>
          </article>
          <footer><p>سياسة الخصوصية</p></footer>
        </body>
      </html>
    """.trimIndent()

    val extractedArticle = fetcher.extractFromHtml(
      html = articleHtml,
      baseUrl = "https://gov.krd/news/99",
      titleHint = "بيان حكومة إقليم كردستان في أربيل"
    )
    assertTrue(extractedArticle != null)
    assertEquals("https://gov.krd/media/road.webp", extractedArticle?.imageUrl)
    assertTrue(extractedArticle!!.fullText.contains("دائرة الإعلام والمعلومات"))
    assertTrue(extractedArticle.fullText.contains("تطوير شبكات المياه والكهرباء"))
    assertFalse(extractedArticle.fullText.contains("جميع الحقوق محفوظة"))
    assertFalse(extractedArticle.fullText.contains("الرئيسية | سياسة"))
  }

  @Test
  fun `NewsTranslationFilter translates multi-paragraph fullContent preserving paragraph breaks and official terms`() = kotlinx.coroutines.runBlocking {
    val filter = com.example.data.remote.NewsTranslationFilter(enableNetworkTranslation = false)
    val article = NewsArticle(
      id = "full_tr_1",
      categoryId = NewsCategory.HOLIDAYS.id,
      isBreaking = false,
      source = "الأمانة العامة لمجلس الوزراء",
      sourceDomain = "cabinet.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "الأمانة العامة لمجلس الوزراء تعلن عطلة رسمية",
      summary = "قرار تعطيل الدوام الرسمي في بغداد.",
      fullContent = "الأمانة العامة لمجلس الوزراء تعلن تعطيل الدوام الرسمي في بغداد.\n\nوزارة التربية تؤكد أن القرار يشمل عطلة رسمية في جميع المحافظات.",
      link = "https://cabinet.iq/news/88",
      languageCode = AppLanguage.ARABIC.code
    )

    val translated = filter.translateArticle(article, AppLanguage.KURDISH)
    assertEquals(AppLanguage.KURDISH.code, translated.languageCode)
    assertTrue(!translated.fullContent.isNullOrBlank())
    assertTrue(translated.fullContent!!.contains("\n\n"))
    assertTrue(translated.fullContent!!.contains("ئەمیندارێتی گشتی ئەنجومەنی وەزیران"))
    assertTrue(translated.fullContent!!.contains("وەزارەتی پەروەردە"))
    assertTrue(translated.fullContent!!.contains("پشووی فەرمی"))
  }

  @Test
  fun `Kurdish translation fixes handle borrowed chars, word boundaries, orthography, source localization, and weather`() = kotlinx.coroutines.runBlocking {
    val filter = com.example.data.remote.NewsTranslationFilter(enableNetworkTranslation = false)

    // 1. Arabic sentence containing borrowed letter 'ڤ' must still detect as ARABIC, not KURDISH
    val arabicWithBorrowed = "وزارة النقل تنشر ڤيديو عن مشروع توفير الكهرباء في بغداد"
    assertEquals(AppLanguage.ARABIC, com.example.data.remote.NewsTranslationFilter.detectLanguage(arabicWithBorrowed))

    // 2. Word-boundary replacement must NOT corrupt 'توفير' or 'أعلى' or 'أعلن' when replacing 'في' / 'على' / 'عن'
    val safeGlossary = filter.translateWithGlossary(
      text = "رئيس مجلس الوزراء أعلن توفير الخدمات في بغداد",
      sourceLang = AppLanguage.ARABIC,
      targetLang = AppLanguage.KURDISH
    )
    assertTrue(safeGlossary.contains("سەرۆکی ئەنجومەنی وەزیران"))
    assertTrue(safeGlossary.contains("دابینکردنی"))
    assertTrue(safeGlossary.contains("خزمەتگوزارییەکان"))
    assertTrue(safeGlossary.contains("لە بەغدا"))
    assertFalse(safeGlossary.contains("تولەر"))

    // 3. Sorani orthography normalization converts Arabic yeh/kaf/ZWNJ-heh cleanly
    val normalizedSorani = com.example.data.remote.NewsTranslationFilter.normalizeKurdishOrthography(
      "حكومه‌تی هه‌رێمی كوردستان له‌ هه‌ولێر يان سلێمانى"
    )
    assertEquals("حکومەتی هەرێمی کوردستان لە هەولێر یان سلێمانی", normalizedSorani)

    // 4. Article source name is localized cleanly into Sorani Kurdish and back to Arabic
    val inaArticle = NewsArticle(
      id = "ina_src_test",
      categoryId = NewsCategory.DECISIONS_PROD.id,
      isBreaking = false,
      source = "وكالة الأنباء العراقية (واع)",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "رئيس مجلس الوزراء يفتتح مشروع الطاقة الكهربائية في البصرة",
      summary = "توفير الخدمات والموازنة في عموم المحافظات.",
      link = "https://www.ina.iq/news/888",
      languageCode = AppLanguage.ARABIC.code
    )
    val inKurdish = filter.translateArticle(inaArticle, AppLanguage.KURDISH)
    assertEquals("ئاژانسی هەواڵی عێراقی (واع)", inKurdish.source)
    assertTrue(inKurdish.title.contains("سەرۆکی ئەنجومەنی وەزیران"))
    assertTrue(inKurdish.title.contains("بەسرە"))

    val backToArabic = filter.translateArticle(inKurdish, AppLanguage.ARABIC)
    assertEquals("وكالة الأنباء العراقية (واع)", backToArabic.source)

    // 5. Kurdish weather descriptions include snow and refined conditions
    assertEquals("بەفر", WeatherClient.weatherCodeToLocalized(71, AppLanguage.KURDISH))
    assertEquals("نیمچە هەور", WeatherClient.weatherCodeToLocalized(1, AppLanguage.KURDISH))
    assertEquals("تەمومژ", WeatherClient.weatherCodeToLocalized(45, AppLanguage.KURDISH))
  }

  @Test
  fun `AVA Media verified source and Google News RSS feed are integrated across Kurdish and Arabic feeds`() {
    val ava = TrustedSources.all.find { it.id == "ava_media" }
    assertTrue(ava != null)
    assertEquals(SourceTrustLevel.VERIFIED, ava!!.trustLevel)
    assertEquals("ava.news", ava.domain)
    assertEquals("https://news.google.com/rss/search?q=site:ava.news&hl=ckb&gl=IQ&ceid=IQ:ckb", ava.directRssUrl)
    assertEquals("آڤا ميديا (AVA Media)", ava.displayName(AppLanguage.ARABIC))
    assertEquals("ئاڤا میدیا (AVA Media)", ava.displayName(AppLanguage.KURDISH))

    val (trust, domain) = TrustedSources.classify("ئاڤا میدیا", "https://ava.news", "https://www.ava.news/ku/story/900")
    assertEquals(SourceTrustLevel.VERIFIED, trust)
    assertEquals("ava.news", domain)

    val kurdishBreaking = OfficialFeeds.feedsFor(NewsCategory.BREAKING, AppLanguage.KURDISH)
    assertTrue(kurdishBreaking.any { it.url == OfficialFeeds.AVA_MEDIA_GOOGLE_NEWS_RSS && it.forcedSource?.id == "ava_media" })

    val arabicBreaking = OfficialFeeds.feedsFor(NewsCategory.BREAKING, AppLanguage.ARABIC)
    assertTrue(arabicBreaking.any { it.url == OfficialFeeds.AVA_MEDIA_GOOGLE_NEWS_RSS && it.forcedSource?.id == "ava_media" })

    val displayedCkb = TrustedSources.displayedForLanguage(AppLanguage.KURDISH)
    assertTrue(displayedCkb.any { it.id == "ava_media" })

    val sampleAvaRss = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0">
        <channel>
          <item>
            <title>ئەنجومەنی وەزیرانی هەرێمی کوردستان لە هەولێر کۆدەبێتەوە - AVA Media</title>
            <link>https://news.google.com/rss/articles/CBMiLmh0dHBzOi8vd3d3LmF2YS5uZXdzL2t1L3Bvc3QvMTIzNDU00gEA</link>
            <source url="https://www.ava.news">AVA Media</source>
            <description>&lt;a href="https://news.google.com"&gt;ئەنجومەنی وەزیرانی هەرێمی کوردستان لە هەولێر کۆدەبێتەوە&lt;/a&gt; عرض التغطية الكاملة</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    val parsed = RssNewsService().parseRssXml(
      xml = sampleAvaRss,
      category = NewsCategory.DECISIONS_PROD,
      forcedSource = ava,
      language = AppLanguage.KURDISH
    )
    assertEquals(1, parsed.size)
    assertEquals("ئاڤا میدیا (AVA Media)", parsed.first().source)
    assertEquals(SourceTrustLevel.VERIFIED, parsed.first().trustLevel)
    assertEquals("ava.news", parsed.first().sourceDomain)
    assertFalse(parsed.first().summary.contains("عرض التغطية الكاملة"))
  }

  @Test
  fun `ArticleContentFetcher extracts NextData SSR content, inline images, JSON-LD arrays, and data-n-au redirects`() {
    val fetcher = com.example.data.remote.ArticleContentFetcher()

    val wrapperHtml = """
      <html><body><c-wiz data-n-au="https://www.ava.news/news/4042"></c-wiz></body></html>
    """.trimIndent()
    assertEquals(
      "https://www.ava.news/news/4042",
      fetcher.extractRedirectTarget(wrapperHtml, "https://news.google.com/rss/articles/test")
    )

    val nextDataHtml = """
      <html>
        <head></head>
        <body>
          <div id="__next"><p>Redirecting...</p></div>
          <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "post": {
                    "title": "پڕۆژەی نوێ لە هەولێر",
                    "coverImage": "/uploads/erbil_bridge.jpg",
                    "content": "<p>ئەنجومەنی وەزیرانی هەرێمی کوردستان ئەمڕۆ لە هەولێر پڕۆژەیەکی ستراتیژی ڕێگاوبانی پەسەند کرد بۆ خزمەتگوزاری هاووڵاتیان.</p><p>وەزارەتی ئاوەدانکردنەوە و نیشتەجێکردن ڕایگەیاند کارەکانی قۆناغی یەکەم لە هەفتەی داهاتوودا دەست پێ دەکات لە سەرتاسەری پارێزگاکە.</p>"
                  }
                }
              }
            }
          </script>
        </body>
      </html>
    """.trimIndent()

    val extractedNext = fetcher.extractFromHtml(
      html = nextDataHtml,
      baseUrl = "https://www.ava.news/ku/post/55",
      titleHint = "پڕۆژەی نوێ لە هەولێر"
    )
    assertTrue(extractedNext != null)
    assertEquals("https://www.ava.news/uploads/erbil_bridge.jpg", extractedNext?.imageUrl)
    assertTrue(extractedNext!!.fullText.contains("ئەنجومەنی وەزیرانی هەرێمی کوردستان"))
    assertTrue(extractedNext.fullText.contains("\n\n"))
    assertFalse(extractedNext.fullText.contains("Redirecting"))

    val inlineImgJsonArrayHtml = """
      <html>
        <head>
          <script type="application/ld+json">
            {
              "@type": "NewsArticle",
              "image": [{"url": "https://www.ava.news/media/hero_photo.webp"}],
              "articleBody": "أعلنت حكومة إقليم كردستان في أربيل خطة تطوير شبكات الكهرباء والمياه في عموم المحافظات العراقية.\n\nوأكدت الجهات الرسمية استمرار المشاريع الخدمية بوتيرة متصاعدة خلال المرحلة المقبلة."
            }
          </script>
        </head>
        <body></body>
      </html>
    """.trimIndent()

    val extractedLd = fetcher.extractFromHtml(
      html = inlineImgJsonArrayHtml,
      baseUrl = "https://www.ava.news/ar/post/77"
    )
    assertEquals("https://www.ava.news/media/hero_photo.webp", extractedLd?.imageUrl)
    assertTrue(extractedLd!!.fullText.contains("خطة تطوير شبكات الكهرباء"))
  }

  @Test
  fun `no image is extracted or displayed when published news lacks an actual article photo`() {
    val fetcher = com.example.data.remote.ArticleContentFetcher()

    // HTML containing only branding og:image, JSON-LD publisher/author images, decorative img outside <article>, and avatar inside <article>
    val noPhotoArticleHtml = """
      <html>
        <head>
          <meta property="og:image" content="https://example.iq/assets/site-logo.png" />
          <meta name="twitter:image" content="https://example.iq/images/og-default.jpg" />
          <script type="application/ld+json">
            {
              "@type": "NewsArticle",
              "author": {"@type": "Person", "image": "https://example.iq/reporter/photo.jpg"},
              "publisher": {"@type": "Organization", "image": "https://example.iq/brand/masthead.png"}
            }
          </script>
        </head>
        <body>
          <div class="top-banner"><img src="https://example.iq/ads/banner.jpg" /></div>
          <article>
            <img class="author-avatar" src="https://example.iq/users/writer.jpg" width="40" height="40" />
            <p>أعلنت وزارة التربية العراقية اليوم عن جدول الامتحانات التمهيدية في بغداد والبصرة وجميع المحافظات.</p>
            <p>وأكدت الوزارة أن المديريات العامة استكملت جميع الاستعدادات التنظيمية للعام الدراسي الحالي.</p>
          </article>
        </body>
      </html>
    """.trimIndent()

    val extracted = fetcher.extractFromHtml(
      html = noPhotoArticleHtml,
      baseUrl = "https://example.iq/news/44"
    )
    assertTrue(extracted != null)
    assertTrue(extracted!!.fullText.contains("وزارة التربية العراقية"))
    assertNull(extracted.imageUrl)

    // RSS item whose description only contains a Google News icon or placeholder image -> null
    val rssNoRealPhoto = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
        <channel>
          <item>
            <title>الأمانة العامة لمجلس الوزراء تعلن تعطيل الدوام في بغداد</title>
            <link>https://cabinet.iq/news/901</link>
            <media:content url="https://cabinet.iq/images/placeholder-news.jpg" medium="image" />
            <description>&lt;img src="https://lh3.googleusercontent.com/logo.png" /&gt;&lt;p&gt;بيان رسمي حول الدوام الرسمي في بغداد.&lt;/p&gt;</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()
    val parsed = RssNewsService().parseRssXml(rssNoRealPhoto, NewsCategory.HOLIDAYS)
    assertEquals(1, parsed.size)
    assertNull(parsed.first().imageUrl)

    // UI Cards must NOT render any image or placeholder frame when imageUrl is null or a generic placeholder
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    val fakePlaceholderArticle = NewsArticle(
      id = "fake_logo_art",
      categoryId = NewsCategory.HOLIDAYS.id,
      isBreaking = false,
      source = "الأمانة العامة لمجلس الوزراء",
      sourceDomain = "cabinet.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_700_000_000_000L,
      title = "خبر رسمي بدون صورة مرفقة",
      summary = "لا يحتوي هذا الخبر على صورة منشورة في المصدر.",
      link = "https://cabinet.iq/news/901",
      imageUrl = "https://cabinet.iq/images/site-logo.png"
    )

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          androidx.compose.foundation.layout.Column {
            com.example.ui.components.FeaturedHeroCard(
              article = fakePlaceholderArticle,
              onArticleClick = {},
              onToggleSave = {}
            )
            NewsArticleCard(
              article = fakePlaceholderArticle,
              onArticleClick = {},
              onToggleSave = {}
            )
          }
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("featured_article_card_fake_logo_art").assertIsDisplayed()
    composeTestRule.onNodeWithTag("featured_hero_image", useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithTag("article_card_fake_logo_art").assertIsDisplayed()
    composeTestRule.onNodeWithTag("article_image_fake_logo_art", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun `IraqSportsService parses schedule in Baghdad time, official and expected lineups, and final results without video links`() {
    val service = com.example.data.remote.IraqSportsService()
    val nowMs = com.example.model.IraqSportsLocalizer.parseIsoToEpochMs("2026-11-15T12:00:00Z")

    val tsdbEventsJson = """
      {
        "events": [
          {
            "idEvent": "9901",
            "idLeague": "4893",
            "strLeague": "Iraq Stars League",
            "strHomeTeam": "Al-Shorta",
            "strAwayTeam": "Al-Zawraa",
            "idHomeTeam": "101",
            "idAwayTeam": "102",
            "intHomeScore": "",
            "intAwayScore": "",
            "strTimestamp": "2026-11-16T17:30:00+00:00",
            "strStatus": "Not Started",
            "strVenue": "Al-Shaab International Stadium",
            "intRound": "8",
            "strVideo": "https://example.com/blocked-stream"
          },
          {
            "idEvent": "9902",
            "idLeague": "4893",
            "strLeague": "Iraq Stars League",
            "strHomeTeam": "Al-Quwa Al-Jawiya",
            "strAwayTeam": "Erbil",
            "idHomeTeam": "103",
            "idAwayTeam": "104",
            "intHomeScore": "2",
            "intAwayScore": "1",
            "strTimestamp": "2026-11-14T16:00:00+00:00",
            "strStatus": "Match Finished",
            "strVenue": "Al-Madina Stadium",
            "intRound": "7"
          }
        ]
      }
    """.trimIndent()

    val parsed = service.parseTheSportsDbEventsJson(tsdbEventsJson, nowMs)
    assertEquals(2, parsed.size)

    val upcoming = parsed[0]
    assertEquals(com.example.model.MatchStatus.SCHEDULED, upcoming.status)
    assertEquals("الشرطة", upcoming.localizedHomeTeam(AppLanguage.ARABIC))
    assertEquals("الزوراء", upcoming.localizedAwayTeam(AppLanguage.ARABIC))
    assertEquals("شورتە", upcoming.localizedHomeTeam(AppLanguage.KURDISH))
    // 17:30 UTC == 20:30 Baghdad (08:30 مساءً)
    val baghdadTime = com.example.model.IraqSportsLocalizer.formatBaghdadTimeOnly(upcoming.kickoffEpochMs, AppLanguage.ARABIC)
    assertEquals("08:30 مساءً", baghdadTime)

    val finished = parsed[1]
    assertEquals(com.example.model.MatchStatus.FINISHED, finished.status)
    assertEquals(2, finished.homeScore)
    assertEquals(1, finished.awayScore)

    val officialLineupJson = """
      {
        "lineup": [
          {"strPlayer": "Jalal Hassan", "strPosition": "Goalkeeper", "intSquadNumber": "12", "strSubstitute": "No", "strHome": "Yes", "strFormation": "4-2-3-1"},
          {"strPlayer": "Aymen Hussein", "strPosition": "Forward", "intSquadNumber": "18", "strSubstitute": "No", "strHome": "Yes"},
          {"strPlayer": "Ali Jasim", "strPosition": "Midfielder", "intSquadNumber": "7", "strSubstitute": "Yes", "strHome": "Yes"}
        ]
      }
    """.trimIndent()
    val (homeOfficial, _) = service.parseTheSportsDbLineupJson(officialLineupJson, "Al-Shorta", "Al-Zawraa")
    assertTrue(homeOfficial != null)
    assertEquals(com.example.model.LineupSourceType.OFFICIAL, homeOfficial!!.sourceType)
    assertEquals("4-2-3-1", homeOfficial.formation)
    assertEquals(2, homeOfficial.starters.size)
    assertEquals(1, homeOfficial.substitutes.size)

    val rosterJson = """
      {
        "player": [
          {"strPlayer": "Player GK", "strPosition": "Goalkeeper", "strNumber": "1", "strStatus": "Active"},
          {"strPlayer": "Player DF", "strPosition": "Defender", "strNumber": "4", "strStatus": "Active"},
          {"strPlayer": "Player FW", "strPosition": "Forward", "strNumber": "9", "strStatus": "Active"}
        ]
      }
    """.trimIndent()
    val expected = service.parseExpectedLineupFromRosterJson(rosterJson, "Al-Zawraa")
    assertTrue(expected != null)
    assertEquals(com.example.model.LineupSourceType.EXPECTED, expected!!.sourceType)
    assertEquals(3, expected.starters.size)
  }

  @Test
  fun `IraqSportsScreen and MatchDetailSheet render schedule, lineups, and final results cleanly without video links`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    val kickoffFuture = com.example.model.IraqSportsLocalizer.parseIsoToEpochMs("2026-11-18T17:00:00Z")
    val kickoffPast = com.example.model.IraqSportsLocalizer.parseIsoToEpochMs("2026-11-14T15:00:00Z")

    val upcomingMatch = com.example.model.SportsMatch(
      id = "m_upcoming",
      provider = "espn",
      competitionRaw = "World Cup Qualifiers - AFC",
      homeTeamRaw = "Iraq",
      awayTeamRaw = "Jordan",
      kickoffEpochMs = kickoffFuture,
      status = com.example.model.MatchStatus.SCHEDULED,
      venue = "Basra International Stadium",
      homeLineup = com.example.model.TeamLineup(
        teamNameRaw = "Iraq",
        formation = "4-2-3-1",
        sourceType = com.example.model.LineupSourceType.EXPECTED,
        starters = listOf(
          com.example.model.LineupPlayer("جلال حسن", "12", "GK", com.example.model.PlayerRole.GOALKEEPER, true),
          com.example.model.LineupPlayer("أيمن حسين", "18", "FW", com.example.model.PlayerRole.FORWARD, true)
        )
      ),
      isNationalTeamMatch = true
    )

    val finishedMatch = com.example.model.SportsMatch(
      id = "m_finished",
      provider = "thesportsdb",
      competitionRaw = "Iraq Stars League",
      homeTeamRaw = "Al-Shorta",
      awayTeamRaw = "Al-Zawraa",
      homeScore = 3,
      awayScore = 1,
      kickoffEpochMs = kickoffPast,
      status = com.example.model.MatchStatus.FINISHED,
      venue = "Al-Shaab Stadium",
      stats = listOf(
        com.example.model.MatchStatRow("possession", "الاستحواذ", "کۆنترۆڵی تۆپ", "58%", "42%")
      )
    )

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.screens.IraqSportsScreen(
            matches = listOf(upcomingMatch, finishedMatch),
            sportsNews = emptyList(),
            selectedFilter = com.example.model.SportsFilter.ALL,
            isSportsLoading = false,
            hasSportsError = false,
            onSelectFilter = {},
            onRefreshSports = {},
            onMatchClick = {},
            onArticleClick = {},
            onToggleSaveArticle = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("iraq_sports_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sports_filter_schedule").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sports_filter_results").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sports_match_card_m_upcoming").assertIsDisplayed()
    composeTestRule.onNodeWithTag("iraq_sports_list").performScrollToNode(hasTestTag("sports_match_card_m_finished"))
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("sports_match_card_m_finished").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sports_match_score_m_finished", useUnmergedTree = true).assertTextContains("3 - 1")
  }

  @Test
  fun `FloatingNavBar restores original 4 tabs without bottom Sports tab`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.components.FloatingNavBar(
            activeTab = com.example.model.BayanTab.HOME,
            savedCount = 2,
            onTabSelected = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_tab_home").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_breaking").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_saved").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_settings").assertIsDisplayed()
    composeTestRule.onNodeWithTag("nav_tab_sports").assertDoesNotExist()
  }

  @Test
  fun `RssNewsService strips BOM preamble, parses rss2json, and falls back to CORS relay on HTTP 403`() {
    val sampleXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0">
        <channel>
          <item>
            <title>مجلس الوزراء العراقي يقر حزمة مشاريع جديدة في بغداد</title>
            <link>https://www.ina.iq/news/901</link>
            <pubDate>Fri, 13 Nov 2026 12:00:00 GMT</pubDate>
            <description>أكد المتحدث الرسمي في بغداد أن الخطة تشمل مشاريع الكهرباء والخدمات.</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    // 1. BOM + whitespace preamble stripping
    val service = RssNewsService()
    val sanitized = service.sanitizeXmlPayload("\uFEFF  \n  <!-- comment -->\n$sampleXml")
    assertTrue(sanitized.startsWith("<?xml"))
    assertEquals(1, service.parseRssXml(sanitized, NewsCategory.DECISIONS_PROD).size)

    // 2. HTML Cloudflare challenge rejected cleanly
    assertEquals("", service.sanitizeXmlPayload("<!DOCTYPE html><html><title>Just a moment...</title></html>"))

    // 3. Direct 403 triggers automatic fallback to api.rss2json.com relay
    val rss2JsonPayload = """
      {
        "status": "ok",
        "feed": {
          "title": "وكالة الأنباء العراقية",
          "link": "https://www.ina.iq"
        },
        "items": [
          {
            "title": "البصرة تفتتح رصيفاً تجارياً جديداً في ميناء الفاو",
            "link": "https://www.ina.iq/news/902",
            "pubDate": "2026-11-13 14:30:00",
            "description": "مشروع وطني يعزز التجارة العراقية في البصرة وبغداد.",
            "content": "<p>افتتحت وزارة النقل في البصرة المرحلة الجديدة من ميناء الفاو الكبير بحضور رسمي.</p>",
            "thumbnail": "https://www.ina.iq/media/faw.jpg"
          }
        ]
      }
    """.trimIndent()

    val mockClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val reqUrl = chain.request().url.toString()
        when {
          reqUrl.startsWith("https://www.ina.iq/rss") -> {
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(403)
              .message("Forbidden")
              .body(okhttp3.ResponseBody.Companion.run { "Blocked".toResponseBody(null) })
              .build()
          }
          reqUrl.contains("api.allorigins.win") -> {
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(502)
              .message("Bad Gateway")
              .body(okhttp3.ResponseBody.Companion.run { "".toResponseBody(null) })
              .build()
          }
          reqUrl.contains("api.rss2json.com") -> {
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(200)
              .message("OK")
              .body(okhttp3.ResponseBody.Companion.run { rss2JsonPayload.toResponseBody(null) })
              .build()
          }
          else -> {
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(404)
              .message("Not Found")
              .body(okhttp3.ResponseBody.Companion.run { "".toResponseBody(null) })
              .build()
          }
        }
      }
      .build()

    val fallbackService = RssNewsService(client = mockClient)
    val inaSource = TrustedSources.all.first { it.id == "ina" }
    val results = fallbackService.fetchAndParseEndpoint(
      endpoint = com.example.model.FeedEndpoint(
        url = "https://www.ina.iq/rss",
        forcedSource = inaSource
      ),
      category = NewsCategory.ECONOMY,
      language = AppLanguage.ARABIC
    )
    assertEquals(1, results.size)
    assertEquals("البصرة تفتتح رصيفاً تجارياً جديداً في ميناء الفاو", results.first().title)
    assertEquals("https://www.ina.iq/media/faw.jpg", results.first().imageUrl)
    assertEquals(SourceTrustLevel.OFFICIAL, results.first().trustLevel)
  }

  @Test
  fun `LocalNewsBackupStore saves and restores offline articles and NewsFeedScreen renders offline backup immediately`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    val prefs = context.getSharedPreferences("test_local_backup_${System.nanoTime()}", Context.MODE_PRIVATE)
    val backupStore = com.example.data.local.LocalNewsBackupStore(prefs)

    val cachedArticle = NewsArticle(
      id = "cached_1",
      categoryId = NewsCategory.GOVERNORATES.id,
      isBreaking = false,
      source = "وكالة الأنباء العراقية (واع)",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_763_000_000_000L,
      title = "أخبار العراق المخزنة محلياً للعمل دون اتصال",
      summary = "تظهر الأخبار فوراً من النسخة الاحتياطية المحلية عند انقطاع الإنترنت.",
      fullContent = "فقرة كاملة محفوظة في التخزين المحلي.\n\nفقرة ثانية توضح استمرار القراءة دون شبكة.",
      link = "https://www.ina.iq/news/1001",
      isSaved = true,
      languageCode = AppLanguage.ARABIC.code
    )
    val syncTimeMs = 1_763_005_000_000L
    val restored = kotlinx.coroutines.runBlocking {
      backupStore.saveSnapshot(listOf(cachedArticle), syncedAtMs = syncTimeMs)
      backupStore.loadSnapshot()
    }
    assertEquals(syncTimeMs, restored.lastSyncEpochMs)
    assertEquals(1, restored.articles.size)
    assertEquals(cachedArticle.id, restored.articles.first().id)
    assertEquals(cachedArticle.fullContent, restored.articles.first().fullContent)
    assertTrue(restored.articles.first().isSaved)

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.screens.NewsFeedScreen(
            activeTab = com.example.model.BayanTab.HOME,
            articles = restored.articles,
            isLoading = false,
            hasLoadError = false,
            isOfflineBackupActive = true,
            lastCacheUpdatedEpochMs = restored.lastSyncEpochMs,
            searchQuery = "",
            onRefresh = {},
            onArticleClick = {},
            onToggleSave = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("offline_backup_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("offline_retry_button", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("featured_article_card_cached_1").assertIsDisplayed()
  }

  @Test
  fun `NewsNotificationHelper filters Breaking vs Selected Governorate articles accurately and avoids duplicates`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val helper = com.example.data.notifications.NewsNotificationHelper(context)

    val breakingArticle = NewsArticle(
      id = "brk_1",
      categoryId = NewsCategory.BREAKING.id,
      isBreaking = true,
      source = "وكالة الأنباء العراقية",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_763_000_000_000L,
      title = "خبر عاجل من بغداد حول الطاقة",
      summary = "تفاصيل التطور العاجل في العاصمة بغداد.",
      link = "https://ina.iq/brk1"
    )
    val erbilArticle = NewsArticle(
      id = "gov_erbil",
      categoryId = NewsCategory.GOVERNORATES.id,
      isBreaking = false,
      source = "ئاڤا میدیا",
      sourceDomain = "ava.news",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_763_000_100_000L,
      title = "پڕۆژەی نوێی خزمەتگوزاری لە هەولێر دەستی پێکرد",
      summary = "ڕاگەیەندراوی پارێزگای هەولێر.",
      link = "https://ava.news/erbil"
    )
    val ninawaArticle = NewsArticle(
      id = "gov_ninawa",
      categoryId = NewsCategory.GOVERNORATES.id,
      isBreaking = false,
      source = "الصباح",
      sourceDomain = "alsabaah.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_763_000_200_000L,
      title = "إنجاز جسر جديد في محافظة نينوى",
      summary = "مشاريع الإعمار تتواصل في نينوى.",
      link = "https://alsabaah.iq/ninawa"
    )

    val pool = listOf(breakingArticle, erbilArticle, ninawaArticle)

    val breakingMatches = helper.filterEligibleArticles(
      articles = pool,
      scope = com.example.model.NotificationScope.BREAKING_ONLY,
      selectedProvinceName = "أربيل",
      alreadyNotifiedIds = emptySet()
    )
    assertEquals(listOf("brk_1"), breakingMatches.map { it.id })

    val erbilMatches = helper.filterEligibleArticles(
      articles = pool,
      scope = com.example.model.NotificationScope.SELECTED_PROVINCE,
      selectedProvinceName = "أربيل",
      alreadyNotifiedIds = emptySet()
    )
    assertEquals(listOf("gov_erbil"), erbilMatches.map { it.id })

    val ninawaMatches = helper.filterEligibleArticles(
      articles = pool,
      scope = com.example.model.NotificationScope.SELECTED_PROVINCE,
      selectedProvinceName = "الموصل (نينوى)",
      alreadyNotifiedIds = emptySet()
    )
    assertEquals(listOf("gov_ninawa"), ninawaMatches.map { it.id })

    val dedupedMatches = helper.filterEligibleArticles(
      articles = pool,
      scope = com.example.model.NotificationScope.BREAKING_ONLY,
      selectedProvinceName = "بغداد",
      alreadyNotifiedIds = setOf("brk_1")
    )
    assertTrue(dedupedMatches.isEmpty())
  }

  @Test
  fun `SettingsScreen renders notification toggle and Breaking vs Province scope controls`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    var selectedScope = com.example.model.NotificationScope.BREAKING_ONLY

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.screens.SettingsScreen(
            selectedProvince = "أربيل",
            selectedLanguage = AppLanguage.ARABIC,
            weather = null,
            fontSize = com.example.model.ReadingFontSize.MEDIUM,
            isDarkTheme = true,
            verifiedSourcesOnly = true,
            autoRefreshEnabled = true,
            notificationsEnabled = true,
            notificationScope = selectedScope,
            onProvinceSelected = {},
            onLanguageSelected = {},
            onFontSizeSelected = {},
            onThemeSelected = {},
            onVerifiedSourcesToggle = {},
            onAutoRefreshToggle = {},
            onNotificationsToggle = {},
            onNotificationScopeSelected = { selectedScope = it }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("notifications_settings_card"))
    composeTestRule.onNodeWithTag("notifications_settings_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("switch_notifications_enabled", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("notification_scope_province"))
    composeTestRule.onNodeWithTag("notification_scope_breaking").assertIsDisplayed()
    composeTestRule.onNodeWithTag("notification_scope_province").assertIsDisplayed()
    composeTestRule.onNodeWithTag("notification_scope_province").assertTextContains("أربيل", substring = true)
    composeTestRule.onNodeWithTag("notification_scope_province").performClick()
    assertEquals(com.example.model.NotificationScope.SELECTED_PROVINCE, selectedScope)
  }

  @Test
  fun `ArticleDetailSheet renders valid image without audio controls and hides frame when imageUrl missing`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)

    val articleWithImage = NewsArticle(
      id = "detail_img_1",
      categoryId = NewsCategory.GOVERNORATES.id,
      isBreaking = false,
      source = "وكالة الأنباء العراقية",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = System.currentTimeMillis(),
      title = "انطلاق أعمال تأهيل مطار البصرة الدولي",
      summary = "تتضمن المرحلة الأولى تطوير صالات المسافرين والمدارج.",
      fullContent = "تفاصيل الخبر الكاملة هنا.",
      link = "https://ina.iq/basra",
      imageUrl = "android.resource://${context.packageName}/${R.drawable.img_iraq_editorial_banner}"
    )

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.components.ArticleDetailSheet(
            article = articleWithImage,
            fontSize = com.example.model.ReadingFontSize.MEDIUM,
            onDismiss = {},
            onToggleSave = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("sheet_audio_controls_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("sheet_listen_play_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("sheet_article_image", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun `RssNewsService and ArticleContentFetcher extract direct image tags, extensionless CDN media, spaces, og_image_url, and news-details imgs`() {
    val rss = """
      <?xml version="1.0" encoding="UTF-8"?>
      <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
        <channel>
          <item>
            <title>افتتاح جسر جديد في بغداد</title>
            <link>https://www.ina.iq/news/77</link>
            <image>https://www.ina.iq/uploads/baghdad bridge.jpg</image>
            <description>خبر عراقي رسمي في بغداد.</description>
          </item>
          <item>
            <title>وزارة التربية تحدد موعد النتائج في العراق</title>
            <link>https://epedu.gov.iq/news/88</link>
            <media:content url="https://cdn.epedu.gov.iq/media/get?id=5512" />
            <description>بيان رسمي من وزارة التربية في العراق.</description>
          </item>
          <item>
            <title>مشروع طاقة متجددة في أربيل</title>
            <link>https://www.kurdistan24.net/ar/story/12</link>
            <description>&lt;picture&gt;&lt;source srcset="https://www.kurdistan24.net/uploads/11x14/silicon-plant.webp 800w" /&gt;&lt;/picture&gt;&lt;p&gt;تفاصيل المشروع في إقليم كردستان العراق.&lt;/p&gt;</description>
          </item>
        </channel>
      </rss>
    """.trimIndent()

    val parsed = RssNewsService().parseRssXml(rss, NewsCategory.DECISIONS_PROD)
    assertEquals(3, parsed.size)
    assertEquals("https://www.ina.iq/uploads/baghdad%20bridge.jpg", parsed[0].imageUrl)
    assertEquals("https://cdn.epedu.gov.iq/media/get?id=5512", parsed[1].imageUrl)
    assertEquals("https://www.kurdistan24.net/uploads/11x14/silicon-plant.webp", parsed[2].imageUrl)

    val fetcher = com.example.data.remote.ArticleContentFetcher()
    val htmlOgUrl = """
      <html>
        <head><meta property="og:image:url" content="https://www.ina.iq/uploads/photo 2026.jpg" /></head>
        <body><article><p>أعلنت الحكومة العراقية اليوم حزمة مشاريع جديدة في المحافظات.</p></article></body>
      </html>
    """.trimIndent()
    val extOgUrl = fetcher.extractFromHtml(htmlOgUrl, baseUrl = "https://www.ina.iq/news/1")
    assertEquals("https://www.ina.iq/uploads/photo%202026.jpg", extOgUrl?.imageUrl)

    val htmlNewsDetails = """
      <html>
        <body>
          <div class="news-details">
            <img data-src="/uploads/11x14/silicon-chip-photo.jpg" />
            <p>تفاصيل الخبر الكاملة حول تطوير البنية التحتية في البصرة وبغداد.</p>
          </div>
        </body>
      </html>
    """.trimIndent()
    val extDetails = fetcher.extractFromHtml(htmlNewsDetails, baseUrl = "https://alsumaria.tv/news/55")
    assertEquals("https://alsumaria.tv/uploads/11x14/silicon-chip-photo.jpg", extDetails?.imageUrl)
  }

  @Test
  fun `fetchCategoriesProgressively upgrades article with image when later source delivers image for same news`() {
    val mockClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val url = chain.request().url.toString()
        val body = when {
          url.contains("ina.iq/rss.xml") -> """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><item>
              <title>مجلس النواب العراقي يصوت على قانون الخدمات</title>
              <link>https://www.ina.iq/news/900</link>
              <description>تصويت في البرلمان العراقي في بغداد.</description>
            </item></channel></rss>
          """.trimIndent()
          url.contains("alsabaah.iq/rss.xml") -> {
            Thread.sleep(100L)
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><item>
              <title>مجلس النواب العراقي يصوت على قانون الخدمات</title>
              <link>https://alsabaah.iq/news/900</link>
              <media:content url="https://alsabaah.iq/uploads/parliament.jpg" medium="image" />
              <description>تصويت في البرلمان العراقي في بغداد.</description>
            </item></channel></rss>
            """.trimIndent()
          }
          else -> "<rss version=\"2.0\"><channel></channel></rss>"
        }
        okhttp3.Response.Builder()
          .request(chain.request())
          .protocol(okhttp3.Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(okhttp3.ResponseBody.Companion.run { body.toResponseBody(null) })
          .build()
      }
      .build()

    val service = RssNewsService(client = mockClient)
    val collected = mutableListOf<NewsArticle>()
    kotlinx.coroutines.runBlocking {
      service.fetchCategoriesProgressively(
        categories = listOf(NewsCategory.BREAKING),
        verifiedSourcesOnly = true,
        language = AppLanguage.ARABIC,
        sourceTimeoutMs = 1500L,
        fastSourcesThreshold = 2
      ).collect { batch ->
        collected.addAll(batch.articles)
      }
    }

    val deduped = RssNewsService.deduplicateArticles(collected)
    assertTrue(deduped.any { it.title == "مجلس النواب العراقي يصوت على قانون الخدمات" && it.imageUrl == "https://alsabaah.iq/uploads/parliament.jpg" })
  }

  @Test
  fun `deduplicateArticles removes duplicate titles and canonical URLs while retaining richer entries`() {
    val basic = NewsArticle(
      id = "dup_1",
      categoryId = NewsCategory.BREAKING.id,
      isBreaking = true,
      source = "شفق نيوز",
      sourceDomain = "shafaq.com",
      trustLevel = SourceTrustLevel.VERIFIED,
      publishedEpochMs = 1_763_000_000_000L,
      title = "بغداد تطلق خطة تطوير الكهرباء الوطنية!",
      summary = "تفاصيل الخطة في بغداد.",
      link = "https://www.shafaq.com/ar/news/100/",
      imageUrl = null
    )
    val richer = NewsArticle(
      id = "dup_2",
      categoryId = NewsCategory.BREAKING.id,
      isBreaking = true,
      source = "وكالة الأنباء العراقية (واع)",
      sourceDomain = "ina.iq",
      trustLevel = SourceTrustLevel.OFFICIAL,
      publishedEpochMs = 1_763_000_100_000L,
      title = "بغداد تطلق خطة تطوير الكهرباء الوطنية",
      summary = "أطلقت الجهات الرسمية خطة شاملة لتطوير الشبكة الوطنية.",
      fullContent = "نص الخبر الكامل مع تفاصيل المشاريع الجديدة في بغداد والمحافظات.",
      link = "https://ina.iq/news/100",
      imageUrl = "https://ina.iq/media/power.jpg"
    )
    val sameUrl = basic.copy(
      id = "dup_3",
      title = "عنوان مختلف لنفس الرابط",
      link = "http://shafaq.com/ar/news/100#top"
    )

    val deduped = RssNewsService.deduplicateArticles(listOf(basic, richer, sameUrl))
    assertEquals(1, deduped.size)
    assertEquals("dup_2", deduped.first().id)
    assertEquals("https://ina.iq/media/power.jpg", deduped.first().imageUrl)
  }

  @Test
  fun `RssNewsService enforces 4s timeout, respects disabled sources, and emits fast 3 sources before trailing sources`() {
    assertEquals(4000L, RssNewsService.SOURCE_TIMEOUT_MS)
    assertEquals(3, RssNewsService.FAST_SOURCES_THRESHOLD)

    val filteredFeeds = OfficialFeeds.unifiedFeedsFor(
      NewsCategory.BREAKING,
      disabledSourceIds = setOf("ava_media", "skynews")
    )
    assertTrue(filteredFeeds.none { it.forcedSource?.id == "ava_media" || it.forcedSource?.id == "skynews" })
    assertTrue(filteredFeeds.any { it.forcedSource?.id == "ina" })

    val mockClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val url = chain.request().url.toString()
        val xmlFor = { title: String, link: String ->
          """
          <?xml version="1.0" encoding="UTF-8"?>
          <rss version="2.0"><channel><item>
            <title>$title</title>
            <link>$link</link>
            <description>تفاصيل رسمية من العراق وبغداد.</description>
          </item></channel></rss>
          """.trimIndent()
        }
        when {
          url.contains("ina.iq/rss.xml") -> okhttp3.Response.Builder()
            .request(chain.request())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(okhttp3.ResponseBody.Companion.run {
              xmlFor("خبر سريع من واع بغداد", "https://www.ina.iq/1").toResponseBody(null)
            })
            .build()
          url.contains("alsabaah.iq/rss.xml") -> okhttp3.Response.Builder()
            .request(chain.request())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(okhttp3.ResponseBody.Companion.run {
              xmlFor("خبر سريع من الصباح بغداد", "https://alsabaah.iq/2").toResponseBody(null)
            })
            .build()
          url.contains("rudawarabia.net/rss") -> okhttp3.Response.Builder()
            .request(chain.request())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(okhttp3.ResponseBody.Companion.run {
              xmlFor("خبر سريع من رووداو أربيل", "https://rudawarabia.net/3").toResponseBody(null)
            })
            .build()
          url.contains("kurdistan24.net/ar/sitemap.xml") -> {
            Thread.sleep(180L)
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(200)
              .message("OK")
              .body(okhttp3.ResponseBody.Companion.run {
                xmlFor("خبر متدرج من كوردستان 24 العراق", "https://kurdistan24.net/4").toResponseBody(null)
              })
              .build()
          }
          else -> {
            Thread.sleep(500L)
            okhttp3.Response.Builder()
              .request(chain.request())
              .protocol(okhttp3.Protocol.HTTP_1_1)
              .code(504)
              .message("Gateway Timeout")
              .body(okhttp3.ResponseBody.Companion.run { "".toResponseBody(null) })
              .build()
          }
        }
      }
      .build()

    val service = RssNewsService(client = mockClient)
    val emittedBatches = mutableListOf<com.example.data.remote.ProgressiveFeedBatch>()
    kotlinx.coroutines.runBlocking {
      service.fetchCategoriesProgressively(
        categories = listOf(NewsCategory.BREAKING),
        verifiedSourcesOnly = true,
        language = AppLanguage.ARABIC,
        sourceTimeoutMs = 350L,
        fastSourcesThreshold = 3
      ).collect { batch ->
        emittedBatches.add(batch)
      }
    }

    assertTrue(emittedBatches.any { it.fastBatchCompleted })
    val allTitles = emittedBatches.flatMap { it.articles }.map { it.title }
    assertTrue(allTitles.contains("خبر سريع من واع بغداد"))
    assertTrue(allTitles.contains("خبر سريع من الصباح بغداد"))
    assertTrue(allTitles.contains("خبر سريع من رووداو أربيل"))
    assertTrue(allTitles.contains("خبر متدرج من كوردستان 24 العراق"))
  }

  @Test
  fun `SettingsScreen renders per-source toggles, updates enabled counter, and calls enableAllSources`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val res = context.resourcesForLanguage(AppLanguage.ARABIC)
    var toggledSource: Pair<String, Boolean>? = null
    var enabledAllClicked = false

    composeTestRule.setContent {
      CompositionLocalProvider(
        LocalAppLanguage provides AppLanguage.ARABIC,
        LocalLocalizedResources provides res
      ) {
        BayanTheme {
          com.example.ui.screens.SettingsScreen(
            selectedProvince = "بغداد",
            selectedLanguage = AppLanguage.ARABIC,
            weather = null,
            fontSize = com.example.model.ReadingFontSize.MEDIUM,
            isDarkTheme = true,
            verifiedSourcesOnly = true,
            autoRefreshEnabled = true,
            disabledSourceIds = setOf("bbc"),
            onSourceToggle = { id, enabled -> toggledSource = id to enabled },
            onEnableAllSources = { enabledAllClicked = true },
            onProvinceSelected = {},
            onLanguageSelected = {},
            onFontSizeSelected = {},
            onThemeSelected = {},
            onVerifiedSourcesToggle = {},
            onAutoRefreshToggle = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("sources_enabled_count_badge"))
    composeTestRule.onNodeWithTag("sources_enabled_count_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("enable_all_sources_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("enable_all_sources_button").performClick()
    assertTrue(enabledAllClicked)

    composeTestRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("source_card_ina"))
    composeTestRule.onNodeWithTag("switch_source_ina", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("source_card_ina").performClick()
    assertEquals("ina" to false, toggledSource)
  }

  @Test
  fun `RssNewsService parses Google News XML sitemap with dates and images cleanly`() {
    val sitemapXml = """
      <?xml version="1.0" encoding="UTF-8"?>
      <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
              xmlns:news="http://www.google.com/schemas/sitemap-news/0.9"
              xmlns:image="http://www.google.com/schemas/sitemap-image/1.1">
        <url>
          <loc>https://www.kurdistan24.net/ar/story/98765</loc>
          <news:news>
            <news:publication>
              <news:name>كوردستان 24</news:name>
              <news:language>ar</news:language>
            </news:publication>
            <news:publication_date>2026-12-03T06:15:00+03:00</news:publication_date>
            <news:title>افتتاح طريق استراتيجي جديد في أربيل والعراق</news:title>
          </news:news>
          <image:image>
            <image:loc>https://d2wqffb2bc8st5.cloudfront.net/images/erbil_highway.jpg</image:loc>
          </image:image>
        </url>
      </urlset>
    """.trimIndent()

    val service = RssNewsService()
    val sanitized = service.sanitizeXmlPayload(sitemapXml)
    assertTrue(sanitized.contains("<urlset"))

    val parsed = service.parseRssXml(
      xml = sanitized,
      category = NewsCategory.BREAKING,
      forcedSource = TrustedSources.all.first { it.id == "kurdistan24" },
      language = AppLanguage.ARABIC
    )
    assertEquals(1, parsed.size)
    assertEquals("افتتاح طريق استراتيجي جديد في أربيل والعراق", parsed.first().title)
    assertEquals("https://www.kurdistan24.net/ar/story/98765", parsed.first().link)
    assertEquals("https://d2wqffb2bc8st5.cloudfront.net/images/erbil_highway.jpg", parsed.first().imageUrl)
  }

  @Test
  fun `ArticleContentFetcher unwraps over-1MB Google News HTML via batchexecute and rejects default brand images`() {
    assertNull(com.example.data.remote.ArticleContentFetcher.sanitizeArticleImageUrl("https://www.alsumaria.tv/assets/fb-default.jpg"))
    assertNull(com.example.data.remote.ArticleContentFetcher.sanitizeArticleImageUrl("https://www.kurdistan24.net/k24_logo_default.jpg"))
    assertEquals(
      "https://ina.iq/uploads/posts/baghdad_live.jpg",
      com.example.data.remote.ArticleContentFetcher.sanitizeArticleImageUrl("https://ina.iq/uploads/posts/baghdad_live.jpg")
    )

    val largePadding = "<!-- " + "x".repeat(950_000) + " -->"
    val mockClient = okhttp3.OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val url = req.url.toString()
        val bodyStr = when {
          url.startsWith("https://news.google.com/articles/") -> {
            assertTrue(req.header("Cookie").orEmpty().contains("SOCS="))
            "<html><head></head><body>$largePadding<c-wiz data-n-a-sg=\"SIG_TEST_99\" data-n-a-ts=\"1796280000\"></c-wiz></body></html>"
          }
          url.contains("news.google.com/_/DotsSplashUi/data/batchexecute") -> {
            """[["wrb.fr","Fbv4je","[\"garturlres\",\"https://ina.iq/ar/local/281429-.html\",1]"]]"""
          }
          url == "https://ina.iq/ar/local/281429-.html" -> {
            """
            <html>
              <head>
                <meta property="og:image" content="https://ina.iq/uploads/posts/281429_real.jpg" />
              </head>
              <body>
                <article><p>أعلنت وكالة الأنباء العراقية اليوم إطلاق مشروع خدمي واسع في العاصمة بغداد والمحافظات.</p></article>
              </body>
            </html>
            """.trimIndent()
          }
          else -> ""
        }
        val contentType = if (url.contains("batchexecute")) "application/json" else "text/html"
        okhttp3.Response.Builder()
          .request(req)
          .protocol(okhttp3.Protocol.HTTP_1_1)
          .code(if (bodyStr.isBlank()) 404 else 200)
          .message(if (bodyStr.isBlank()) "Not Found" else "OK")
          .header("Content-Type", contentType)
          .body(okhttp3.ResponseBody.Companion.run { bodyStr.toResponseBody(null) })
          .build()
      }
      .build()

    val fetcher = com.example.data.remote.ArticleContentFetcher(client = mockClient)
    val extracted = kotlinx.coroutines.runBlocking {
      fetcher.fetchFullArticle(
        articleUrl = "https://news.google.com/rss/articles/AU_yqLT0KEN_999?oc=5",
        titleHint = "مشروع خدمي في بغداد"
      )
    }

    assertTrue(extracted != null)
    assertEquals("https://ina.iq/uploads/posts/281429_real.jpg", extracted!!.imageUrl)
    assertTrue(extracted.fullText.contains("مشروع خدمي واسع"))
  }

  @Test
  fun `ArticleDao updateArticleImageIfMissing updates null image without overwriting existing image`() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.BayanDatabase::class.java
    ).allowMainThreadQueries().build()

    try {
      val dao = db.articleDao()
      val withoutImg = com.example.data.local.ArticleEntity.fromDomain(
        NewsArticle(
          id = "img_upd_1",
          categoryId = NewsCategory.BREAKING.id,
          isBreaking = true,
          source = "واع",
          publishedEpochMs = 1_796_280_000_000L,
          title = "خبر عاجل في بغداد",
          summary = "تفاصيل الخبر.",
          link = "https://ina.iq/1",
          imageUrl = null
        )
      )
      val withImg = com.example.data.local.ArticleEntity.fromDomain(
        NewsArticle(
          id = "img_upd_2",
          categoryId = NewsCategory.BREAKING.id,
          isBreaking = true,
          source = "واع",
          publishedEpochMs = 1_796_280_000_000L,
          title = "خبر ثانٍ في البصرة",
          summary = "تفاصيل ثانية.",
          link = "https://ina.iq/2",
          imageUrl = "https://ina.iq/existing.jpg"
        )
      )
      dao.upsertArticles(listOf(withoutImg, withImg))
      dao.updateArticleImageIfMissing("img_upd_1", "https://ina.iq/resolved.jpg")
      dao.updateArticleImageIfMissing("img_upd_2", "https://ina.iq/should_not_overwrite.jpg")

      val stored = dao.getArticlesByIds(listOf("img_upd_1", "img_upd_2")).associateBy { it.id }
      assertEquals("https://ina.iq/resolved.jpg", stored["img_upd_1"]?.imageUrl)
      assertEquals("https://ina.iq/existing.jpg", stored["img_upd_2"]?.imageUrl)
    } finally {
      db.close()
    }
  }
}
