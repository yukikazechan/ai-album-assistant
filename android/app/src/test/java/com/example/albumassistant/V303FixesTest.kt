package com.example.albumassistant

import com.example.albumassistant.data.service.AlistAutoSyncService
import com.example.albumassistant.data.service.AlistCloudTagEntry
import com.example.albumassistant.data.service.AlistCloudTagManifest
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.ui.screens.gallery.TIMELINE_ZOOM_LADDER
import com.example.albumassistant.ui.screens.gallery.tapZoomInFromOverview
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class V303FixesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ==================== 1. Privacy Vault Auto-Screen Skip & Orphan Recovery ====================

    @Test
    fun shouldSkipAutoScreen_blocksRestoredExemptAndFingerprintsAndSelfMutation() {
        val samplePath = "/storage/emulated/0/Pictures/test_photo.jpg"
        val lowerPath = samplePath.lowercase()
        val fp = PrivacyVaultService.buildScreenFingerprint(samplePath, 123_456L, 1_795_000_000_000L)

        // Fresh photo not in any skip set -> should NOT skip
        assertFalse(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = samplePath,
                size = 123_456L,
                modifiedMs = 1_795_000_000_000L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = emptySet(),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = null,
                nowMs = 1_000L
            )
        )

        // Photo explicitly restored from Privacy Vault -> permanently exempt from auto-screen
        assertTrue(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = samplePath,
                size = 123_456L,
                modifiedMs = 1_795_000_000_000L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = setOf(lowerPath),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = null,
                nowMs = 1_000L
            )
        )

        // Already screened fingerprint across app restart -> skip duplicate screening
        assertTrue(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = samplePath,
                size = 123_456L,
                modifiedMs = 1_795_000_000_000L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = emptySet(),
                screenedFingerprints = setOf(fp),
                selfMutatingUntilMs = null,
                nowMs = 1_000L
            )
        )

        // Inside 8s self-mutation window -> skip; after window expires -> do not skip
        assertTrue(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = samplePath,
                size = 123_456L,
                modifiedMs = 1_795_000_000_000L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = emptySet(),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = 9_000L,
                nowMs = 5_000L
            )
        )
        assertFalse(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = samplePath,
                size = 123_456L,
                modifiedMs = 1_795_000_000_000L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = emptySet(),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = 9_000L,
                nowMs = 10_000L
            )
        )
    }

    @Test
    fun findOrphanVaultFiles_recoversUnindexedNonEmptyVaultItemsOnly() {
        val dir = tempFolder.newFolder("items")
        val indexed = File(dir, "id1.jpg.vault").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val orphan1 = File(dir, "id2.avif.vault").apply { writeBytes(byteArrayOf(4, 5, 6, 7)) }
        val emptyOrphan = File(dir, "id3.png.vault").apply { writeBytes(byteArrayOf()) }
        val unrelated = File(dir, ".nomedia").apply { writeBytes(byteArrayOf()) }

        val orphans = PrivacyVaultService.findOrphanVaultFiles(
            vaultDirFiles = listOf(indexed, orphan1, emptyOrphan, unrelated),
            indexedFileNames = setOf("id1.jpg.vault")
        )
        assertEquals(1, orphans.size)
        assertEquals("id2.avif.vault", orphans[0].name)
    }

    // ==================== 2. Timeline 16-Column Zoom Ladder ====================

    @Test
    fun timeline16Columns_ladderAndTapZoomAreConsistent() {
        assertEquals(listOf(2, 3, 4, 5, 8, 16), TIMELINE_ZOOM_LADDER)
        assertEquals(8, tapZoomInFromOverview(16))
        assertEquals(4, tapZoomInFromOverview(8))
    }

    // ==================== 3. AList Cloud Tag Manifest & Local Restore Path ====================

    @Test
    fun alistCloudTagManifest_gsonRoundTripAndLocalRestorePath() {
        val gson = Gson()
        val entry = AlistCloudTagEntry(
            relativePath = "DCIM/Camera/IMG_001.jpg",
            remotePath = "/OneDrive/相册备份/MyPhone/DCIM/Camera/IMG_001.jpg",
            fileName = "IMG_001.jpg",
            sizeBytes = 1_024_000L,
            modifiedMs = 1_795_000_000_000L,
            md5 = "abcdef123456",
            category = "风景",
            subcategory = "夜景",
            tags = listOf("城市", "灯光"),
            description = "夜间城市街道摄影",
            confidence = 0.94f,
            nsfw = 0.02f
        )
        val manifest = AlistCloudTagManifest(
            version = 1,
            deviceName = "MyPhone",
            updatedAtMs = 1_795_000_100_000L,
            entries = listOf(entry)
        )

        val decoded = gson.fromJson(gson.toJson(manifest), AlistCloudTagManifest::class.java).sanitized()
        assertEquals("MyPhone", decoded.deviceName)
        assertEquals(1, decoded.entries.size)
        assertEquals(listOf("城市", "灯光"), decoded.entries[0].safeTags)
        assertEquals("风景", decoded.entries[0].category)

        // Restore path preserves standard album hierarchy (DCIM/Pictures/Movies)
        assertEquals(
            "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
            AlistAutoSyncService.resolveLocalRestoreTarget(
                "/storage/emulated/0",
                "DCIM/Camera/IMG_001.jpg",
                "IMG_001.jpg"
            )
        )
        // Flattened yyyy-MM remote structure falls back neatly to Pictures/AListRestore
        assertEquals(
            "/storage/emulated/0/Pictures/AListRestore/2026-11/IMG_002.jpg",
            AlistAutoSyncService.resolveLocalRestoreTarget(
                "/storage/emulated/0",
                "2026-11/IMG_002.jpg",
                "IMG_002.jpg"
            )
        )
    }
}
