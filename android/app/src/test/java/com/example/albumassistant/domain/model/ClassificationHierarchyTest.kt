package com.example.albumassistant.domain.model
import org.junit.Assert.*
import org.junit.Test
class ClassificationHierarchyTest {
    @Test fun oneMeansOneDirectoryBelowOutputRoot() { assertEquals("原神", classificationDirectory("原神", "胡桃", 1)) }
    @Test fun twoMeansTwoDirectories() { assertEquals("原神/胡桃", classificationDirectory("原神", "胡桃/同人", 2)) }
    @Test fun acceptsWindowsAndUnicodeSeparators() { assertEquals("游戏/原神", classificationDirectory("游戏", "原神\\胡桃／同人", 2)) }
    @Test fun removesRepeatedMainCategory() { assertEquals("游戏/原神", classificationDirectory("游戏", "游戏/原神/胡桃", 2)) }
    @Test fun categoryCannotInjectExtraLevels() { assertEquals("原神", classificationDirectory("原神/胡桃", null, 1)) }
    @Test fun safeArrowSplitting() { assertEquals("游戏/原神/胡桃", classificationDirectory("游戏", "原神->胡桃→同人", 3)) }
    @Test fun relativeRemoteRootStaysUnderSource() { assertEquals("/网盘/照片/整理", remoteAlbumRoot("alist://网盘/照片/a.jpg", "整理")) }
    @Test fun customRootDoesNotFallBackToAlbums() { assertEquals("/网盘/我的分类", remoteAlbumRoot("alist://网盘/a.jpg", "/我的分类")) }
}
