package com.example.albumassistant.ui.screens.gallery

import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.parseTimelineEpochMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class YearOverviewMicroStripTest {

    private fun fakeImage(id: Int, modified: String): ImageAsset = ImageAsset(
        id = "img_$id",
        name = "IMG_$id.jpg",
        path = "/storage/emulated/0/DCIM/IMG_$id.jpg",
        size = 1024L,
        modified = modified
    )

    @Test
    fun parseTimelineEpochMs_handlesAllCommonFormatsZeroAlloc() {
        val msEpoch = 1735689600000L
        assertEquals(msEpoch, parseTimelineEpochMs(msEpoch.toString()))
        assertEquals(msEpoch, parseTimelineEpochMs((msEpoch / 1000L).toString()))

        val parsedIso = parseTimelineEpochMs("2025-11-04 18:22:10")
        assertTrue(parsedIso > 0L)
        val cal = Calendar.getInstance().apply { timeInMillis = parsedIso }
        assertEquals(2025, cal.get(Calendar.YEAR))
        assertEquals(11, cal.get(Calendar.MONTH) + 1)
        assertEquals(4, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(18, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(22, cal.get(Calendar.MINUTE))
        assertEquals(10, cal.get(Calendar.SECOND))

        val parsedSlash = parseTimelineEpochMs("2024/03/19 09:05")
        cal.timeInMillis = parsedSlash
        assertEquals(2024, cal.get(Calendar.YEAR))
        assertEquals(3, cal.get(Calendar.MONTH) + 1)
        assertEquals(19, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(5, cal.get(Calendar.MINUTE))

        val parsedDateOnly = parseTimelineEpochMs("2023-07-01")
        cal.timeInMillis = parsedDateOnly
        assertEquals(2023, cal.get(Calendar.YEAR))
        assertEquals(7, cal.get(Calendar.MONTH) + 1)
        assertEquals(1, cal.get(Calendar.DAY_OF_MONTH))

        assertEquals(0L, parseTimelineEpochMs(""))
        assertEquals(0L, parseTimelineEpochMs("not-a-date"))
    }

    @Test
    fun buildDenseTimelineRows_batches16ColRowsCorrectly() {
        val images2026 = (1..35).map { fakeImage(it, "2026-05-10 12:00:${String.format("%02d", it % 60)}") }
        val images2025 = (101..116).map { fakeImage(it, "2025-08-20 08:00:00") }
        val sections = groupImagesByTimelineYear(images2026 + images2025, isEnglish = false)

        val rows = buildDenseTimelineRows(sections, columns = 16)
        // 2026: 1 header + ceil(35/16)=3 strip rows (16, 16, 3)
        // 2025: 1 header + ceil(16/16)=1 strip row (16)
        assertEquals(6, rows.size)

        val hdr2026 = rows[0] as DenseTimelineRowEntry.SectionHeader
        assertEquals("2026", hdr2026.sectionKey)
        assertEquals(35, hdr2026.itemCount)

        assertEquals(16, (rows[1] as DenseTimelineRowEntry.PhotoStripRow).images.size)
        assertEquals(16, (rows[2] as DenseTimelineRowEntry.PhotoStripRow).images.size)
        assertEquals(3, (rows[3] as DenseTimelineRowEntry.PhotoStripRow).images.size)

        val hdr2025 = rows[4] as DenseTimelineRowEntry.SectionHeader
        assertEquals("2025", hdr2025.sectionKey)
        assertEquals(16, (rows[5] as DenseTimelineRowEntry.PhotoStripRow).images.size)

        // Ensure all keys are strictly unique
        assertEquals(rows.size, rows.map { it.stableKey }.distinct().size)
    }

    @Test
    fun buildDenseTimelineRows_respectsCollapsedSections() {
        val images = (1..20).map { fakeImage(it, "2026-02-01 10:00:00") } +
            (21..30).map { fakeImage(it, "2025-02-01 10:00:00") }
        val sections = groupImagesByTimelineYear(images, isEnglish = true)
        val rows = buildDenseTimelineRows(sections, columns = 8, collapsedMonths = setOf("2026"))

        // 2026 collapsed -> 1 header only; 2025 -> 1 header + 2 rows (8 + 2)
        assertEquals(4, rows.size)
        assertTrue((rows[0] as DenseTimelineRowEntry.SectionHeader).isCollapsed)
        assertEquals("2025", (rows[1] as DenseTimelineRowEntry.SectionHeader).sectionKey)
        assertEquals(8, (rows[2] as DenseTimelineRowEntry.PhotoStripRow).images.size)
        assertEquals(2, (rows[3] as DenseTimelineRowEntry.PhotoStripRow).images.size)
    }
}
