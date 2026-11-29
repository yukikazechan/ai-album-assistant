package com.example.albumassistant

import com.example.albumassistant.data.repository.parseTagsJsonFast
import com.example.albumassistant.data.repository.resolveLocalFileModifiedString
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.MnnVlmResponseParser
import com.example.albumassistant.data.service.OnnxTagRulesConfig
import com.example.albumassistant.data.service.SupportedImageFormats
import com.example.albumassistant.data.service.VideoMediaHelper
import com.example.albumassistant.domain.model.formatTaskDuration
import com.example.albumassistant.domain.model.formatTaskSpeed
import com.example.albumassistant.ui.i18n.AppLanguage
import com.example.albumassistant.ui.theme.ThemeModeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V202UpgradeTest {

    @Test
    fun fastVlmPromptAvoidsSlashListAndRejectsEchoedTemplate() {
        val (sys, user) = MnnVlmResponseParser.buildPrompts(
            existingCategories = listOf("动漫", "摄影", "游戏"),
            tagHints = listOf("少女", "夜景"),
            subcategoryDepth = 2,
            customPrompt = null,
            isGifStoryboard = false,
            modelNameOrId = "fastvlm-0.5b"
        )
        assertFalse(sys.contains("动漫/游戏/漫画/插画"))
        assertFalse(user.contains("1~3级细"))
        assertTrue(user.contains("Category:"))

        val echoed = """
            category : 动漫/游戏/漫画/插画/摄影/壁纸/梗图/截图/文档/美食/自然/人物，
            description : 动漫/游戏/漫画/插画/摄影/壁纸/梗图/截图/文档/美食/自然/人物，
            subcategory : 1~3级细
        """.trimIndent()
        val parsedEcho = MnnVlmResponseParser.parseClassificationResult("img1", echoed)
        assertNull("Prompt echo must not produce a polluted category", parsedEcho.category)
        assertNotNull("Prompt echo must return an error message", parsedEcho.error)

        val goodFastVlm = """
            Category: Anime
            Subject: Cute catgirl chibi
            Tags: catgirl, chibi, smiling
            Description: A cute anime catgirl illustration.
        """.trimIndent()
        val parsedGood = MnnVlmResponseParser.parseClassificationResult("img2", goodFastVlm, subcategoryDepth = 2)
        assertNull(parsedGood.error)
        assertEquals("动漫", parsedGood.category)
        assertTrue(parsedGood.tags.isNotEmpty())
        assertTrue(parsedGood.description?.contains("catgirl", ignoreCase = true) == true)
    }

    @Test
    fun decisionModelSupportsUpTo128CustomGroups() {
        assertEquals(128, DecisionModelCodec.MAX_DECISION_CUSTOM_TAGS)
        val manyTags = (1..96).map { "标签$it" }
        val rules = OnnxTagRulesConfig(
            decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_CUSTOM,
            sharedTagPool = manyTags
        )
        val effective = rules.effectiveDecisionTags()
        assertEquals(96, effective.size)
        // buildTagSpecs adds 1 internal tag_needs_detail predicate on top of up to 128 custom tags
        val specs = DecisionModelCodec.buildTagSpecs((1..150).map { "T$it" })
        assertEquals(129, specs.size)
    }

    @Test
    fun taskDurationAndSpeedAreAlwaysMutuallyConsistent() {
        assertEquals("0.6秒", formatTaskDuration(600L))
        assertEquals("1.8秒", formatTaskDuration(1800L))
        assertEquals("12秒", formatTaskDuration(12_000L))
        assertNull(formatTaskSpeed(processed = 1, elapsedMs = 600L))
        assertNull(formatTaskSpeed(processed = 3, elapsedMs = 150L))
        assertEquals("1.8秒/张", formatTaskSpeed(processed = 2, elapsedMs = 3600L))
    }

    @Test
    fun themeScheduleAndLanguageResolutionWorkDeterministically() {
        assertFalse(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_WHITE, isSystemDark = true, hourOfDay = 23))
        assertTrue(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_BLACK, isSystemDark = false, hourOfDay = 12))
        assertTrue(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_SYSTEM, isSystemDark = true, hourOfDay = 12))
        assertFalse(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_SYSTEM, isSystemDark = false, hourOfDay = 22))
        assertTrue(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_SCHEDULE, isSystemDark = false, hourOfDay = 20))
        assertTrue(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_SCHEDULE, isSystemDark = false, hourOfDay = 5))
        assertFalse(ThemeModeHelper.resolveIsDark(ThemeModeHelper.MODE_SCHEDULE, isSystemDark = true, hourOfDay = 14))

        assertFalse(AppLanguage.resolveUseEnglish(AppLanguage.ZH, systemLanguageTag = "en"))
        assertTrue(AppLanguage.resolveUseEnglish(AppLanguage.EN, systemLanguageTag = "zh"))
        assertFalse(AppLanguage.resolveUseEnglish(AppLanguage.SYSTEM, systemLanguageTag = "zh"))
        assertTrue(AppLanguage.resolveUseEnglish(AppLanguage.SYSTEM, systemLanguageTag = "en"))
    }

    @Test
    fun videoFormatsAndKeyframeTimestampsAndFastTagParserWork() {
        assertTrue(SupportedImageFormats.isVideoName("/sdcard/DCIM/clip.MP4"))
        assertTrue(SupportedImageFormats.isVideoName("movie.mkv"))
        assertFalse(SupportedImageFormats.isSupportedImageName("movie.mp4"))
        assertTrue(SupportedImageFormats.isSupportedMediaName("movie.mp4"))
        assertTrue(SupportedImageFormats.isSupportedMediaName("photo.jxl"))
        assertEquals("video/mp4", SupportedImageFormats.mimeTypeForPath("demo.mp4"))

        val ts4 = VideoMediaHelper.computeKeyframeTimestampsUs(durationMs = 20_000L, frameCount = 4)
        assertEquals(4, ts4.size)
        assertTrue(ts4[0] < ts4[1] && ts4[1] < ts4[2] && ts4[2] < ts4[3])
        assertEquals(listOf(200_000L), VideoMediaHelper.computeKeyframeTimestampsUs(durationMs = 1_000L, frameCount = 4))

        val parsed = parseTagsJsonFast("""["动漫","兽耳角色","Q版萌图"]""")
        assertEquals(listOf("动漫", "兽耳角色", "Q版萌图"), parsed)

        val temp = File.createTempFile("mtime_test_", ".jpg")
        try {
            temp.setLastModified(1_700_000_000_000L)
            val mod = resolveLocalFileModifiedString(temp.absolutePath)
            assertEquals(temp.lastModified().toString(), mod)
        } finally {
            temp.delete()
        }
    }
}
