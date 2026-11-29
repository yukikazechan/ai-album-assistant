package com.example.albumassistant.domain.model

import org.junit.Assert.*
import org.junit.Test

class SearchFiltersTest {
    @Test fun clickingTwoTagsKeepsBothAndKeyword() {
        val filters = SearchFilters("海边").toggle("人物").toggle("夜景")
        assertEquals("海边", filters.query)
        assertEquals(setOf("人物", "夜景"), filters.tags)
    }
    @Test fun clickingSelectedTagRemovesOnlyThatTag() {
        assertEquals(setOf("夜景"), SearchFilters(tags = setOf("人物", "夜景")).toggle("人物").tags)
    }
    @Test fun viewerLinkAddsWithoutReplacingExistingFilters() {
        val filters = SearchFilters("海边", setOf("人物")).openLink("tag:夜景")
        assertEquals("海边", filters.query)
        assertEquals(setOf("人物", "夜景"), filters.tags)
    }
    @Test fun repeatedLinkDoesNotDeselect() {
        val filters = SearchFilters().openLink("tag:人物").openLink("tag:人物")
        assertEquals(setOf("人物"), filters.tags)
        assertEquals("", filters.query)
    }
    @Test fun allSelectedTagsMustMatch() {
        assertTrue(matchesSelectedTags(listOf("人物", "夜景", "海边"), listOf("人物", "夜景")))
        assertFalse(matchesSelectedTags(listOf("人物"), listOf("人物", "夜景")))
    }
    @Test fun exactTagsNotSubstrings() {
        assertFalse(matchesSelectedTags(listOf("人物摄影"), listOf("人物")))
        assertTrue(matchesSelectedTags(listOf("GIF"), listOf("gif")))
    }
    @Test fun quickFilterModesMatchExpectedAssets() {
        val ptTags = listOf("PT模式:PNG", "动漫")
        assertTrue(matchesQuickFilter(SearchFilterMode.PHANTOM_TANK, "/a/b.png", ptTags, 0.1f, false))
        assertFalse(matchesQuickFilter(SearchFilterMode.PHANTOM_TANK, "/a/b.png", listOf("动漫"), 0.1f, false))
        assertTrue(matchesQuickFilter(SearchFilterMode.GIF_ONLY, "/a/anim.GIF", emptyList(), 0.1f, false))
        assertFalse(matchesQuickFilter(SearchFilterMode.GIF_ONLY, "/a/static.png", emptyList(), 0.1f, false))
        assertTrue(matchesQuickFilter(SearchFilterMode.NSFW_HIGH, "/a/b.png", listOf("PT黑底NSFW:0.85"), 0.1f, false, 0.7f, "black"))
        assertTrue(matchesQuickFilter(SearchFilterMode.NSFW_SAFE, "/a/b.png", listOf("PT黑底NSFW:0.85"), 0.1f, false, 0.7f, "white"))
        assertTrue(matchesQuickFilter(SearchFilterMode.UNORGANIZED, "/a/b.png", emptyList(), 0.1f, organized = false))
        assertFalse(matchesQuickFilter(SearchFilterMode.UNORGANIZED, "/a/b.png", emptyList(), 0.1f, organized = true))
    }
}
