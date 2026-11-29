package com.example.albumassistant.domain.model

import org.junit.Assert.*
import org.junit.Test

class AlbumPresentationTest {
    private val image = ImageAsset("a", "alist://盘/照片/a.jpg", "a.jpg")
    @Test fun unclassifiedHasNoScore() { assertNull(analysisNsfwText(image, "white")) }
    @Test fun missingScoreIsUnknown() { assertEquals("NSFW: 未评分", analysisNsfwText(image.copy(label = ImageLabel()), "white")) }
    @Test fun realZeroIsDisplayed() { assertEquals("NSFW: 0%", analysisNsfwText(image.copy(label = ImageLabel(nsfw = 0f)), "white")) }
    @Test fun themeScoreOverridesBase() {
        val tagged = image.copy(label = ImageLabel(nsfw = 0.2f, tags = listOf("PT黑底NSFW:0.9")))
        assertEquals("NSFW: 90%", analysisNsfwText(tagged, "black"))
        assertEquals("NSFW: 20%", analysisNsfwText(tagged, "white"))
    }
    @Test fun emptyDestinationUsesSourceDirectory() { assertEquals("/盘/照片", remoteAlbumRoot(image.path, "")) }
    @Test fun rootFileUsesRemoteRoot() { assertEquals("/", remoteAlbumRoot("alist://a.jpg", "")) }
    @Test fun logicalAndRawRootsAgree() {
        assertEquals("/盘/照片/相册", remoteAlbumRoot(image.path, "alist://相册/"))
        assertEquals("/盘/照片/相册", remoteAlbumRoot(image.path, "/相册/"))
    }
    @Test fun leadingSlashStaysUnderCurrentDirectory() {
        assertEquals("/盘/照片/分类测试", remoteAlbumRoot(image.path, "/分类测试", "alist://盘/照片"))
    }
    @Test fun recursiveFilesUseTheDirectoryWhereTaskStarted() {
        assertEquals("/盘/照片/分类测试", remoteAlbumRoot("alist://盘/照片/子目录/a.jpg", "/分类测试", "alist://盘/照片"))
        assertEquals("/盘/照片", remoteAlbumRoot("alist://盘/照片/子目录/a.jpg", "", "alist://盘/照片"))
    }
    @Test(expected = IllegalArgumentException::class) fun relativeDirectoryCannotEscapeCurrentDirectory() {
        remoteAlbumRoot(image.path, "../分类测试", "alist://盘/照片")
    }
    @Test fun userVisibleTagsStripsInternalPtMetadataAndExpandsDualLayerTags() {
        val rawTags = listOf(
            "动漫",
            "PT模式:PNG",
            "PT置信度:0.95",
            "PT白底标签:可爱, 白猫",
            "PT黑底标签:赛博、黑猫",
            "PT黑底NSFW:0.8",
            "PT白底描述:白底画面"
        )
        val visible = userVisibleTags(rawTags)
        assertEquals(listOf("动漫", "可爱", "白猫", "赛博", "黑猫", "幻影坦克"), visible)
        assertTrue(visible.none { it.startsWith("PT") })
    }
    @Test fun mergeEditedTagsPreservesPtInternalMetadata() {
        val existing = listOf("旧标签", "PT模式:GIF", "PT黑底NSFW:0.9", "PT白底标签:少女")
        val merged = mergeEditedTagsWithPtMetadata("新标签1, 新标签2，PT模式:FAKE", existing)
        assertEquals(listOf("新标签1", "新标签2", "PT模式:GIF", "PT黑底NSFW:0.9", "PT白底标签:少女"), merged)
    }
    @Test fun selectedClassificationPathsIncludesFoldersAndImages() {
        val paths = selectedClassificationPaths(
            selectedIds = setOf("/storage/emulated/0/DCIM/a.jpg"),
            selectedFolderPaths = setOf("/storage/emulated/0/Pictures")
        )
        assertEquals(listOf("/storage/emulated/0/Pictures", "/storage/emulated/0/DCIM/a.jpg"), paths)
    }
    @Test fun buildBreadcrumbsSupportsLocalAndAlistAndFavorites() {
        val localCrumbs = buildBreadcrumbs("/storage/emulated/0/DCIM/Camera")
        assertEquals(
            listOf(
                BreadcrumbSegment("根目录", ""),
                BreadcrumbSegment("内部存储", "/storage/emulated/0"),
                BreadcrumbSegment("DCIM", "/storage/emulated/0/DCIM"),
                BreadcrumbSegment("Camera", "/storage/emulated/0/DCIM/Camera")
            ),
            localCrumbs
        )
        val alistCrumbs = buildBreadcrumbs("alist://网盘/壁纸")
        assertEquals(
            listOf(
                BreadcrumbSegment("根目录", ""),
                BreadcrumbSegment("AList", "alist://"),
                BreadcrumbSegment("网盘", "alist://网盘"),
                BreadcrumbSegment("壁纸", "alist://网盘/壁纸")
            ),
            alistCrumbs
        )
    }

    @Test fun posterPresentationSwitchesPhantomTankMetadataByTheme() {
        val ptImage = image.copy(
            label = ImageLabel(
                category = "幻影坦克",
                subcategory = "默认子分类",
                tags = listOf(
                    "PT模式:PNG",
                    "PT白底分类:动漫",
                    "PT白底子分类:表层作品",
                    "PT白底标签:白猫, 微笑",
                    "PT白底描述:白底展示的表层画面",
                    "PT白底NSFW:0.1",
                    "PT黑底分类:插画",
                    "PT黑底子分类:里层作品",
                    "PT黑底标签:黑猫, 暗夜",
                    "PT黑底描述:黑底展示的里层画面",
                    "PT黑底NSFW:0.85"
                ),
                description = "通用描述",
                nsfw = 0.2f
            )
        )

        val whitePoster = resolvePosterPresentation(ptImage, "white")
        assertTrue(whitePoster.isPhantomTank)
        assertFalse(whitePoster.isDarkTheme)
        assertEquals("动漫 · 表层作品", whitePoster.categoryTitle)
        assertEquals("白底展示的表层画面", whitePoster.headlineText)
        assertEquals(listOf("白猫", "微笑", "幻影坦克"), whitePoster.visibleTags)
        assertEquals(0.1f, whitePoster.nsfwScore, 0.001f)

        val blackPoster = resolvePosterPresentation(ptImage, "black")
        assertTrue(blackPoster.isPhantomTank)
        assertTrue(blackPoster.isDarkTheme)
        assertEquals("插画 · 里层作品", blackPoster.categoryTitle)
        assertEquals("黑底展示的里层画面", blackPoster.headlineText)
        assertEquals(listOf("黑猫", "暗夜", "幻影坦克"), blackPoster.visibleTags)
        assertEquals(0.85f, blackPoster.nsfwScore, 0.001f)
    }

    @Test fun taskDurationAndSpeedFormatting() {
        assertEquals("<1秒", formatTaskDuration(0L))
        assertEquals("45秒", formatTaskDuration(45_000L))
        assertEquals("2分5秒", formatTaskDuration(125_000L))
        assertEquals("1时2分3秒", formatTaskDuration(3_723_000L))
        assertEquals("1.5秒/张", formatTaskSpeed(15_000L, 10))
        assertEquals("2.0张/秒", formatTaskSpeed(5_000L, 10))
        assertNull(formatTaskSpeed(10_000L, 0))
    }
}
