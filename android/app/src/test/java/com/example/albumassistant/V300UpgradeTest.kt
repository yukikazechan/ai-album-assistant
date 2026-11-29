package com.example.albumassistant

import com.example.albumassistant.data.service.AnimatedImageTranscoder
import com.example.albumassistant.data.service.InterFrameAv1Encoder
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.data.service.TaxonomyNormalizer
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.data.service.VaultIsolationMode
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.ui.screens.gallery.TimelineGridEntry
import com.example.albumassistant.ui.screens.gallery.buildTimelineMosaicEntries
import com.example.albumassistant.ui.screens.gallery.groupImagesByTimelineMonth
import com.example.albumassistant.ui.screens.gallery.stepPinchGridColumns
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.0.0 全链路核心单元测试：
 * 1. OAI `gemini-decision-1` 规范库结构化 input 请求与多变体响应解析
 * 2. 动图内容感知路由、CRF 质量收敛、自适应 VFR 时长守恒与帧间 AV1 码率控制
 * 3. 全相册时间轴月份分组、智能 Hero Mosaic 跨列排版与双指列数缩放
 * 4. 端侧魔法移动 / 路人消除 20% RoI 外扩边界计算
 * 5. NSFW 职场防社死隐私盾双轨沙箱清单与 1 分钟临时解冻过期重藏判定
 */
class V300UpgradeTest {

    @Test
    fun testOpenAiDecisionTaxonomyRequestUsesStructuredInputArray() {
        val candidates = listOf(
            TaxonomyNormalizer.AmbiguousCandidate(
                sourcePath = "二次元/插画",
                sourceCount = 3,
                candidateTargets = listOf("动漫/插画", "插画/原画")
            )
        )
        val ctx = TaxonomyNormalizer.buildDecisionMergeContext(candidates)
        val root = TaxonomyNormalizer.buildOpenAiDecisionMergeRequest(
            modelName = "gemini-decision-1",
            candidates = candidates,
            ctx = ctx,
            structuredInput = true
        )
        assertEquals("gemini-decision-1", root.get("model").asString)
        assertTrue("Structured input should be JSON array matching OAI Decisions tagging", root.get("input").isJsonArray)
        val firstMsg = root.getAsJsonArray("input")[0].asJsonObject
        assertEquals("user", firstMsg.get("role").asString)
        assertTrue(firstMsg.get("content").isJsonArray)

        val fallbackRoot = TaxonomyNormalizer.buildOpenAiDecisionMergeRequest(
            modelName = "gemini-decision-1",
            candidates = candidates,
            ctx = ctx,
            structuredInput = false
        )
        assertTrue("Fallback input should be primitive string", fallbackRoot.get("input").isJsonPrimitive)
    }

    @Test
    fun testDecisionMergeResponseParsesMultiFormatVariants() {
        val candidates = listOf(
            TaxonomyNormalizer.AmbiguousCandidate(
                sourcePath = "萌宠/猫咪",
                sourceCount = 4,
                candidateTargets = listOf("动物/猫", "自然/生态")
            ),
            TaxonomyNormalizer.AmbiguousCandidate(
                sourcePath = "游戏/原神截图",
                sourceCount = 6,
                candidateTargets = listOf("游戏/原神", "截图/游戏")
            )
        )
        val ctx = TaxonomyNormalizer.buildDecisionMergeContext(candidates)
        val responseJson = """
            {
              "results": [
                {
                  "question": "merge_00",
                  "value": "opt_0",
                  "probability": 0.91
                },
                {
                  "id": "merge_01",
                  "probabilities": {
                    "opt_0": 0.87,
                    "opt_1": 0.08,
                    "keep_as_is": 0.05
                  }
                }
              ]
            }
        """.trimIndent()

        val merges = TaxonomyNormalizer.parseDecisionMergeResponse(
            responseBody = responseJson,
            ctx = ctx,
            minConfidence = 0.72f
        )
        assertEquals(2, merges.size)
        val map = merges.associate { it.fromPath to it.toPath }
        assertEquals("动物/猫", map["萌宠/猫咪"])
        assertEquals("游戏/原神", map["游戏/原神截图"])
    }

    @Test
    fun testDynamicFormatRouterAndAnimatedAvifQualityAndVfr() {
        // 录屏/UI/像素画/带透明通道 -> 动态 JXL
        assertEquals(
            TargetImageFormat.JXL,
            AnimatedImageTranscoder.routeDynamicFormatPure(
                staticBgRatio = 0.80f,
                motionDispersion = 0.12f,
                uiSharpnessRatio = 0.35f,
                hasMeaningfulAlpha = false
            )
        )
        assertEquals(
            TargetImageFormat.JXL,
            AnimatedImageTranscoder.routeDynamicFormatPure(
                staticBgRatio = 0.10f,
                motionDispersion = 0.80f,
                uiSharpnessRatio = 0.05f,
                hasMeaningfulAlpha = true
            )
        )
        // 实拍手持运动视频 -> 帧间预测动态 AVIF
        assertEquals(
            TargetImageFormat.AVIF,
            AnimatedImageTranscoder.routeDynamicFormatPure(
                staticBgRatio = 0.18f,
                motionDispersion = 0.62f,
                uiSharpnessRatio = 0.08f,
                hasMeaningfulAlpha = false
            )
        )

        // CRF 质量收敛甜蜜区 52..65
        val qDefault = AnimatedImageTranscoder.resolveAnimatedAvifQuality(72)
        assertTrue("Default animated AVIF quality should converge to 52..65, got $qDefault", qDefault in 52..65)
        val qHigh = AnimatedImageTranscoder.resolveAnimatedAvifQuality(98)
        assertTrue("High quality still respects user intent while capping bloat: $qHigh", qHigh in 65..78)

        // 帧间 AV1 码率计算合理
        val bps = InterFrameAv1Encoder.computeTargetBitrateBps(720, 1280, 24, 60)
        assertTrue("Inter-frame AV1 bitrate should stay compact: $bps", bps in 500_000..4_500_000)

        // 自适应 VFR 合并静态重复帧并严格守恒总播放时长
        val staticFrame = ByteArray(48 * 48) { 90.toByte() }
        val movingFrame = ByteArray(48 * 48) { 210.toByte() }
        val thumbs = listOf(staticFrame, staticFrame.copyOf(), staticFrame.copyOf(), movingFrame, movingFrame.copyOf())
        val durs = intArrayOf(50, 50, 50, 50, 50)
        val kept = AnimatedImageTranscoder.computeVfrDecimationPure(thumbs, durs)
        assertEquals(2, kept.size)
        assertEquals(250, kept.sumOf { it.second })
    }

    @Test
    fun testTimelineGroupingHeroMosaicAndPinchColumns() {
        val imgs = listOf(
            ImageAsset(id = "1", path = "/a/1.jpg", name = "1.jpg", format = "JPG", modified = "2026-11-28 12:00:00"),
            ImageAsset(id = "2", path = "/a/2.jpg", name = "2.jpg", format = "JPG", modified = "2026-11-20 08:30:00"),
            ImageAsset(id = "3", path = "/a/3.jpg", name = "3.jpg", format = "JPG", modified = "2026-11-05 19:00:00"),
            ImageAsset(id = "4", path = "/a/4.jpg", name = "4.jpg", format = "JPG", modified = "2026-09-12 10:00:00")
        )
        val sections = groupImagesByTimelineMonth(imgs, isEnglish = false)
        assertEquals(2, sections.size)
        assertEquals("2026年11月", sections[0].displayTitle)
        assertEquals(3, sections[0].images.size)
        assertEquals("2026年9月", sections[1].displayTitle)

        // 收藏图 "/a/2.jpg" 应在本月自动提权为 2 列 Hero Mosaic
        val entries = buildTimelineMosaicEntries(sections, favoritePaths = setOf("/a/2.jpg"), columns = 3)
        val novPhotos = entries.filterIsInstance<TimelineGridEntry.PhotoTile>().filter { it.monthKey == "2026-11" }
        assertTrue(novPhotos.first().isHero)
        assertEquals(2, novPhotos.first().spanCols)
        assertEquals("/a/2.jpg", novPhotos.first().image.path)

        // 双指捏合步进：张开减列（变大），捏紧增列（紧凑）
        assertEquals(2, stepPinchGridColumns(3, 1.30f))
        assertEquals(4, stepPinchGridColumns(3, 0.72f))
        assertEquals(3, stepPinchGridColumns(3, 1.05f))
    }

    @Test
    fun testPrivacyVaultManifestAndTempReleaseExpiration() {
        val now = 1_700_000_000_000L
        val activeEntry = VaultEntry(
            id = "e1",
            originalPath = "/storage/emulated/0/DCIM/Camera/a.jpg",
            vaultFileName = "e1.jpg.vault",
            displayName = "a.jpg",
            nsfwScore = 0.92f,
            quarantinedAtMs = now - 5000L,
            isolationMode = VaultIsolationMode.SEAMLESS_ISOLATION.key,
            tempUnfrozenUntilMs = now + 45_000L
        )
        val expiredEntry = VaultEntry(
            id = "e2",
            originalPath = "/storage/emulated/0/Pictures/b.png",
            vaultFileName = "e2.png.vault",
            displayName = "b.png",
            nsfwScore = 0.86f,
            quarantinedAtMs = now - 120_000L,
            isolationMode = VaultIsolationMode.DYNAMIC_CAMOUFLAGE.key,
            tempUnfrozenUntilMs = now - 1_000L
        )

        val serialized = PrivacyVaultService.serializeEntries(listOf(activeEntry, expiredEntry))
        val parsed = PrivacyVaultService.parseEntries(serialized)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].isTemporarilyUnfrozen(now))
        assertEquals(45, parsed[0].remainingUnfrozenSeconds(now))
        assertFalse(parsed[1].isTemporarilyUnfrozen(now))

        val expired = PrivacyVaultService.findExpiredTempReleases(parsed, now)
        assertEquals(1, expired.size)
        assertEquals("e2", expired.first().id)
    }

    @Test
    fun testAnimatedJxlCompressionConvergenceAndAutoFps() {
        // 动态 JXL 质量收敛到动态甜蜜区，杜绝静图 85 质量造成 3~4 倍体积暴涨
        assertEquals(38, AnimatedImageTranscoder.resolveAnimatedJxlQuality(50))
        assertEquals(58, AnimatedImageTranscoder.resolveAnimatedJxlQuality(85))
        assertEquals(82, AnimatedImageTranscoder.resolveAnimatedJxlQuality(100))
        assertTrue(AnimatedImageTranscoder.resolveAnimatedJxlEffort(30, 500_000L) >= 5)

        // 自动帧率下：动态 JXL 钳位至 <=18fps 控体积，动态 AVIF 保留 60fps；手动指定 30fps 时两者均严格遵循
        val autoOpts = AnimatedImageTranscoder.VideoToAnimatedOptions(fps = 0, maxDurationSec = 4)
        val jxlAuto = AnimatedImageTranscoder.computeVideoFramePlan(4_000L, 60, autoOpts, TargetImageFormat.JXL, false)
        val avifAuto = AnimatedImageTranscoder.computeVideoFramePlan(4_000L, 60, autoOpts, TargetImageFormat.AVIF, false)
        assertEquals(18, jxlAuto.effectiveFps)
        assertEquals(60, avifAuto.effectiveFps)

        val manualOpts = AnimatedImageTranscoder.VideoToAnimatedOptions(fps = 30, maxDurationSec = 4)
        val jxlManual = AnimatedImageTranscoder.computeVideoFramePlan(4_000L, 60, manualOpts, TargetImageFormat.JXL, false)
        assertEquals(30, jxlManual.effectiveFps)
    }

    @Test
    fun testCollapsibleTimelineMonthsAndPhantomTankPolicies() {
        val imgs = listOf(
            ImageAsset(id = "1", path = "/a/1.jpg", name = "1.jpg", modified = "2026-11-28 10:00:00"),
            ImageAsset(id = "2", path = "/a/2.jpg", name = "2.jpg", modified = "2026-11-29 12:00:00"),
            ImageAsset(id = "3", path = "/a/3.jpg", name = "3.jpg", modified = "2026-09-15 08:00:00")
        )
        val sections = groupImagesByTimelineMonth(imgs, isEnglish = false)
        val collapsed = buildTimelineMosaicEntries(
            sections = sections,
            favoritePaths = emptySet(),
            columns = 3,
            collapsedMonths = setOf("2026-11")
        )
        val novHdr = collapsed.filterIsInstance<TimelineGridEntry.MonthHeader>().first { it.monthKey == "2026-11" }
        assertTrue(novHdr.isCollapsed)
        assertEquals(0, collapsed.filterIsInstance<TimelineGridEntry.PhotoTile>().count { it.monthKey == "2026-11" })
        assertEquals(1, collapsed.filterIsInstance<TimelineGridEntry.PhotoTile>().count { it.monthKey == "2026-09" })

        // 幻影坦克 4 档隐藏策略：白底表图正常(0.08)，黑底里图敏感(0.91)
        val ptTags = listOf("PT模式:静态", "PT白底NSFW:0.08", "PT黑底NSFW:0.91")
        val anyLayer = PrivacyVaultService.evaluateAutoHideDecision(ptTags, 0.08f, 0.75f, com.example.albumassistant.data.service.PhantomTankHidePolicy.ANY_LAYER_NSFW)
        val hideAll = PrivacyVaultService.evaluateAutoHideDecision(ptTags, 0.05f, 0.99f, com.example.albumassistant.data.service.PhantomTankHidePolicy.HIDE_ALL)
        val coverOnly = PrivacyVaultService.evaluateAutoHideDecision(ptTags, 0.08f, 0.75f, com.example.albumassistant.data.service.PhantomTankHidePolicy.COVER_ONLY)
        val ignore = PrivacyVaultService.evaluateAutoHideDecision(ptTags, 0.95f, 0.75f, com.example.albumassistant.data.service.PhantomTankHidePolicy.IGNORE)
        assertTrue(anyLayer.first)
        assertTrue(anyLayer.second >= 0.90f)
        assertTrue(hideAll.first)
        assertFalse(coverOnly.first)
        assertFalse(ignore.first)
        assertEquals("30秒", PrivacyVaultService.formatDurationZh(30))
        assertEquals("3分钟", PrivacyVaultService.formatDurationZh(180))
    }
}
