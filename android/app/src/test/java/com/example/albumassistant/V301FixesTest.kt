package com.example.albumassistant

import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.NativeImageDecodeGuard
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.data.service.VaultIsolationMode
import com.example.albumassistant.ui.screens.gallery.GalleryViewModel
import com.example.albumassistant.ui.screens.gallery.ViewMode
import com.example.albumassistant.ui.screens.gallery.computeFolderTileMetrics
import com.example.albumassistant.ui.screens.vault.PrivacyVaultViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V301FixesTest {

    @Test
    fun shouldUseFlatLocalStreamMatchesRootAndSubfolderRules() {
        // 根目录：仅时间轴/瀑布流走扁平全机流
        assertTrue(GalleryViewModel.shouldUseFlatLocalStream("", ViewMode.TIMELINE, includeSubfolders = false))
        assertTrue(GalleryViewModel.shouldUseFlatLocalStream("", ViewMode.WATERFALL, includeSubfolders = false))
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("", ViewMode.GRID, includeSubfolders = false))
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("", ViewMode.GALLERY, includeSubfolders = false))
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("", ViewMode.LIST, includeSubfolders = false))

        // 本地目录：由 includeSubfolders 决定是否展平子目录，即使视图切到时间轴/瀑布流也不误跨目录
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("/storage/emulated/0/DCIM", ViewMode.TIMELINE, includeSubfolders = false))
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("/storage/emulated/0/DCIM", ViewMode.WATERFALL, includeSubfolders = false))
        assertTrue(GalleryViewModel.shouldUseFlatLocalStream("/storage/emulated/0/DCIM", ViewMode.TIMELINE, includeSubfolders = true))
        assertTrue(GalleryViewModel.shouldUseFlatLocalStream("/storage/emulated/0/DCIM", ViewMode.GRID, includeSubfolders = true))

        // AList 与收藏虚拟路径永不走本地扁平流
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream("alist://anime", ViewMode.TIMELINE, includeSubfolders = true))
        assertFalse(GalleryViewModel.shouldUseFlatLocalStream(GalleryViewModel.FAVORITE_IMAGES_PATH, ViewMode.TIMELINE, includeSubfolders = true))
    }

    @Test
    fun folderTileMetricsPreventClippingAtFourAndFiveColumns() {
        val fiveColWall = computeFolderTileMetrics(columns = 5, isCompactWall = true)
        assertTrue(fiveColWall.aspectRatio < 0.9f)
        assertTrue(fiveColWall.iconBoxDp <= 24)
        assertFalse(fiveColWall.showBottomCount)
        assertTrue(fiveColWall.showTopRightCountBadge)
        // 在 74dp 宽度下，卡片高度约 86dp；内容总高 = 2*pad + icon + spacer + 2*lineHeight 必须严格小于 70dp
        val estimatedFiveColContent = fiveColWall.verticalPadDp * 2 +
            fiveColWall.iconBoxDp +
            fiveColWall.spacerDp +
            (fiveColWall.titleLineHeightSp * fiveColWall.titleMaxLines)
        assertTrue("5-col content height $estimatedFiveColContent should fit comfortably", estimatedFiveColContent <= 64f)

        val fourColGrid = computeFolderTileMetrics(columns = 4, isCompactWall = false)
        assertTrue(fourColGrid.aspectRatio <= 1.0f)
        assertTrue(fourColGrid.compactFavIconOnly)
        assertFalse(fourColGrid.showBottomCount)
    }

    @Test
    fun effectiveMediaExtensionAndCoverSamplingKeepVaultAvifSharp() {
        assertEquals("avif", NativeImageDecodeGuard.effectiveMediaExtension("8f12c9.avif.vault"))
        assertEquals("jxl", NativeImageDecodeGuard.effectiveMediaExtension("/data/user/0/app/files/privacy_vault/items/abc.JXL.vault"))
        assertEquals("png", NativeImageDecodeGuard.effectiveMediaExtension("demo.png.vault"))
        assertEquals("heic", NativeImageDecodeGuard.effectiveMediaExtension("photo.heic"))

        // 竖长 AVIF (900x2400) 在 560x560 网格 Crop 模式下，短边不能被 FIT 压成 210px，而应保底覆盖 560px
        val (fitW, fitH) = NativeImageDecodeGuard.computeSampledBounds(
            srcWidth = 900,
            srcHeight = 2400,
            requestedWidthPx = 560,
            requestedHeightPx = 560,
            coverShortSide = false
        )
        assertEquals(210, fitW)
        assertEquals(560, fitH)

        val (coverW, coverH) = NativeImageDecodeGuard.computeSampledBounds(
            srcWidth = 900,
            srcHeight = 2400,
            requestedWidthPx = 560,
            requestedHeightPx = 560,
            coverShortSide = true
        )
        assertTrue("Expected sharp width >= 450, got $coverW", coverW >= 450)
        assertTrue("Expected height capped reasonably, got $coverH", coverH <= 1400)
    }

    @Test
    fun activeLockedPathsFilterOutCamouflageAndAllowTempRelease() {
        val now = 1_700_000_000_000L
        val lockedCamo = VaultEntry(
            id = "1",
            originalPath = "/storage/emulated/0/Pictures/Phantom.png",
            vaultFileName = "1.png.vault",
            displayName = "Phantom.png",
            nsfwScore = 0.92f,
            quarantinedAtMs = now - 5000L,
            isolationMode = VaultIsolationMode.DYNAMIC_CAMOUFLAGE.key,
            tempUnfrozenUntilMs = 0L,
            originalModifiedMs = 1_600_000_000_000L,
            originalDateTakenMs = 1_590_000_000_000L
        )
        val tempVisible = lockedCamo.copy(
            id = "2",
            originalPath = "/storage/emulated/0/Pictures/TempVisible.jpg",
            tempUnfrozenUntilMs = now + 45_000L
        )
        val expiredTemp = lockedCamo.copy(
            id = "3",
            originalPath = "/storage/emulated/0/Pictures/Expired.jpg",
            tempUnfrozenUntilMs = now - 1000L
        )

        val locked = PrivacyVaultService.computeActiveLockedPaths(listOf(lockedCamo, tempVisible, expiredTemp), now)
        assertTrue("/storage/emulated/0/pictures/phantom.png" in locked)
        assertFalse("/storage/emulated/0/pictures/tempvisible.jpg" in locked)
        assertTrue("/storage/emulated/0/pictures/expired.jpg" in locked)
        assertEquals(1_590_000_000_000L, lockedCamo.effectiveOriginalTimestampMs())
    }

    @Test
    fun vaultLegacyJsonAndMetadataFallbackResolveCleanly() {
        // 兼容 v3.0.0 旧版 vault_index.json（不含新字段）
        val legacyJson = """
            [{"id":"e1","originalPath":"/sdcard/a.jpg","vaultFileName":"e1.jpg.vault","displayName":"a.jpg","nsfwScore":0.88,"quarantinedAtMs":1000,"isolationMode":"isolate","tempUnfrozenUntilMs":0,"originalSize":1234,"originalModifiedMs":900}]
        """.trimIndent()
        val parsed = PrivacyVaultService.parseEntries(legacyJson)
        assertEquals(1, parsed.size)
        assertEquals(900L, parsed[0].effectiveOriginalTimestampMs())

        // Room 缺失时回退 VaultEntry 元数据快照
        val withSnapshot = parsed[0].copy(
            savedCategory = "二次元",
            savedSubcategory = "插画",
            savedTags = listOf("长发", "夜景"),
            savedDescription = "月夜下的角色插画"
        )
        val fromSnap = PrivacyVaultViewModel.resolveEntryLabel(withSnapshot, null)
        assertNotNull(fromSnap)
        assertEquals("二次元", fromSnap!!.category)
        assertEquals("月夜下的角色插画", fromSnap.description)
        assertEquals(listOf("长发", "夜景"), fromSnap.tags)

        // Room 存在时优先采用 Room 最新记录
        val roomRow = ImageResultEntity(
            id = "r1",
            taskId = null,
            imagePath = "/sdcard/a.jpg",
            status = "completed",
            processedAt = "2000",
            category = "人物",
            subcategory = "特写",
            tagsJson = """["特写","棚拍"]""",
            description = "更新后的描述",
            confidence = 0.95f,
            nsfw = 0.91f,
            size = 1234L,
            md5 = "abc",
            organized = false
        )
        val fromRoom = PrivacyVaultViewModel.resolveEntryLabel(withSnapshot, roomRow)
        assertEquals("人物", fromRoom!!.category)
        assertEquals("更新后的描述", fromRoom.description)
        assertEquals(listOf("特写", "棚拍"), fromRoom.tags)
    }

    @Test
    fun fastNsfwProbabilityAndScreenerSelectionPriorityWork() {
        val highNsfw = LocalOnnxClassifierService.computeBinaryNsfwProbability(floatArrayOf(-2.0f, 3.0f))
        val safe = LocalOnnxClassifierService.computeBinaryNsfwProbability(floatArrayOf(3.0f, -2.0f))
        assertTrue(highNsfw > 0.98f)
        assertTrue(safe < 0.02f)

        val wd14 = OnnxModelPackage(id = "wd14_1", name = "WD14", modelFileName = "m.onnx", modelKind = LocalOnnxClassifierService.KIND_TAGGER)
        val siglip = OnnxModelPackage(id = "s2_1", name = "SigLIP 2", modelFileName = "v.onnx", modelKind = LocalOnnxClassifierService.KIND_SIGLIP2)
        val fast = OnnxModelPackage(id = "nsfw_1", name = "Falconsai NSFW", modelFileName = "n.onnx", modelKind = LocalOnnxClassifierService.KIND_NSFW_FAST)

        // 1. 显式偏好优先
        assertEquals("wd14_1", LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(listOf(wd14, siglip, fast), preferredId = "wd14_1", activeAppOnnxId = "s2_1")?.id)
        // 2. 自动优选专职 NSFW 首筛模型
        assertEquals("nsfw_1", LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(listOf(wd14, siglip, fast), preferredId = null, activeAppOnnxId = "s2_1")?.id)
        // 3. 无专职模型时优先复用设置激活 ONNX
        assertEquals("s2_1", LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(listOf(wd14, siglip), preferredId = null, activeAppOnnxId = "s2_1")?.id)
        // 4. 空列表返回 null
        assertNull(LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(emptyList(), preferredId = null, activeAppOnnxId = null))
    }

    @Test
    fun legacyR8ObfuscatedVaultIndexWithoutSavedTagsParsesWithoutNpe() {
        // 模拟 v3.0.0 Release 版 R8 混淆后写入的 vault_index.json（键名 a..j，无 savedTags / n）
        val legacyJson = """
            [
              {
                "a": "entry-legacy-1",
                "b": "/storage/emulated/0/Download/s3.png",
                "c": "entry-legacy-1.png.vault",
                "d": "s3.png",
                "e": 0.96,
                "f": 1795900000000,
                "g": "isolate",
                "h": 0,
                "i": 204800,
                "j": 1795800000000
              },
              {
                "id": "entry-new-missing-tags",
                "originalPath": "/storage/emulated/0/DCIM/Camera/p.avif",
                "vaultFileName": "p.avif.vault",
                "displayName": "p.avif",
                "nsfwScore": 0.88,
                "quarantinedAtMs": 1795950000000
              }
            ]
        """.trimIndent()

        val parsed = PrivacyVaultService.parseEntries(legacyJson)
        assertEquals(2, parsed.size)

        val first = parsed[0]
        assertEquals("entry-legacy-1", first.id)
        assertEquals("/storage/emulated/0/Download/s3.png", first.originalPath)
        assertEquals("entry-legacy-1.png.vault", first.vaultFileName)
        assertEquals("s3.png", first.displayName)
        assertTrue(first.savedTags.isEmpty())
        assertTrue(first.safeSavedTags.isEmpty())
        assertNull(PrivacyVaultViewModel.resolveEntryLabel(first, null))

        val second = parsed[1]
        assertEquals("entry-new-missing-tags", second.id)
        assertEquals(VaultIsolationMode.SEAMLESS_ISOLATION.key, second.isolationMode)
        assertTrue(second.safeSavedTags.isEmpty())
        assertNull(PrivacyVaultViewModel.resolveEntryLabel(second, null))
    }
}
