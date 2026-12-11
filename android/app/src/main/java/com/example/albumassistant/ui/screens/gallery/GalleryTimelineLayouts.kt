package com.example.albumassistant.ui.screens.gallery

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items as lazyColumnItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.albumassistant.data.service.AlistService
import com.example.albumassistant.data.service.MediaDimensionProber
import com.example.albumassistant.domain.model.FolderNode
import com.example.albumassistant.domain.model.ImageAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 时间轴月份分组结果（纯 Kotlin，便于 JVM 单元测试验证）。
 */
data class TimelineMonthSection(
    val monthKey: String,
    val displayTitle: String,
    val year: Int,
    val month: Int,
    val images: List<ImageAsset>
)

sealed class TimelineGridEntry {
    abstract val stableKey: String
    abstract val sectionTitle: String

    data class MonthHeader(
        val monthKey: String,
        val displayTitle: String,
        val itemCount: Int,
        val isCollapsed: Boolean = false,
        val previewImages: List<ImageAsset> = emptyList()
    ) : TimelineGridEntry() {
        override val stableKey: String = "tl_hdr_$monthKey"
        override val sectionTitle: String = displayTitle
    }

    data class PhotoTile(
        val image: ImageAsset,
        val spanCols: Int,
        val isHero: Boolean,
        val monthKey: String,
        override val sectionTitle: String
    ) : TimelineGridEntry() {
        override val stableKey: String = "tl_img_${image.id}"
    }
}

/**
 * 纯函数解析 `ImageAsset.modified` 为毫秒时间戳（支持 epoch ms / sec / 常见日期时间字符串）。
 */
fun parseTimelineEpochMs(modified: String): Long =
    com.example.albumassistant.domain.model.parseTimelineEpochMs(modified)

/**
 * 按「年/月」将媒体列表分组并按时间倒序排列（最新月份在前）。
 */
fun groupImagesByTimelineMonth(
    images: List<ImageAsset>,
    isEnglish: Boolean = false
): List<TimelineMonthSection> {
    if (images.isEmpty()) return emptyList()
    val cal = Calendar.getInstance()
    val keyed = images.map { img ->
        val epoch = parseTimelineEpochMs(img.modified)
        if (epoch > 0L) {
            cal.timeInMillis = epoch
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            Triple(y * 100 + m, epoch, img)
        } else {
            Triple(0, 0L, img)
        }
    }

    return keyed
        .groupBy { it.first }
        .entries
        .sortedByDescending { it.key }
        .map { (ym, group) ->
            val sortedImgs = group.sortedByDescending { it.second }.map { it.third }
            if (ym <= 0) {
                TimelineMonthSection(
                    monthKey = "0000-00",
                    displayTitle = if (isEnglish) "Earlier" else "更早 / 未知时间",
                    year = 0,
                    month = 0,
                    images = sortedImgs
                )
            } else {
                val y = ym / 100
                val m = ym % 100
                val key = String.format(Locale.US, "%04d-%02d", y, m)
                val title = if (isEnglish) {
                    String.format(Locale.US, "%04d-%02d", y, m)
                } else {
                    "${y}年${m}月"
                }
                TimelineMonthSection(
                    monthKey = key,
                    displayTitle = title,
                    year = y,
                    month = m,
                    images = sortedImgs
                )
            }
        }
}

/**
 * 按「年」将媒体列表分组并按时间倒序排列（供 12 列年度时间流视图使用）。
 */
fun groupImagesByTimelineYear(
    images: List<ImageAsset>,
    isEnglish: Boolean = false
): List<TimelineMonthSection> {
    if (images.isEmpty()) return emptyList()
    val cal = Calendar.getInstance()
    val keyed = images.map { img ->
        val epoch = parseTimelineEpochMs(img.modified)
        if (epoch > 0L) {
            cal.timeInMillis = epoch
            Triple(cal.get(Calendar.YEAR), epoch, img)
        } else {
            Triple(0, 0L, img)
        }
    }
    return keyed
        .groupBy { it.first }
        .entries
        .sortedByDescending { it.key }
        .map { (y, group) ->
            val sortedImgs = group.sortedByDescending { it.second }.map { it.third }
            if (y <= 0) {
                TimelineMonthSection(
                    monthKey = "0000",
                    displayTitle = if (isEnglish) "Earlier" else "更早 / 未知时间",
                    year = 0,
                    month = 0,
                    images = sortedImgs
                )
            } else {
                TimelineMonthSection(
                    monthKey = String.format(Locale.US, "%04d", y),
                    displayTitle = if (isEnglish) "$y" else "${y}年",
                    year = y,
                    month = 0,
                    images = sortedImgs
                )
            }
        }
}

/**
 * 时间轴多级捏合缩放档位（对标 vivo 相册体验）：
 * 2列 ↔ 3列 ↔ 4列 ↔ 5列 ↔ 8列（月度密集概览）↔ 16列（超密年度时间流概览）
 */
val TIMELINE_ZOOM_LADDER: List<Int> = listOf(2, 3, 4, 5, 8, 16)

/**
 * 时间轴双指捏合多级步进（纯函数，便于单测）：
 * - 张开（zoom >= 1.22）：放大切更少列数 16 → 8 → 5 → 4 → 3 → 2
 * - 捏紧（zoom <= 0.82）：缩小米粒更多列数 2 → 3 → 4 → 5 → 8 → 16
 */
fun stepTimelineZoomColumns(currentColumns: Int, cumulativeZoom: Float): Int {
    val curIdx = TIMELINE_ZOOM_LADDER.indices.minByOrNull {
        kotlin.math.abs(TIMELINE_ZOOM_LADDER[it] - currentColumns)
    } ?: 2
    return when {
        cumulativeZoom >= 1.22f -> TIMELINE_ZOOM_LADDER[(curIdx - 1).coerceAtLeast(0)]
        cumulativeZoom <= 0.82f -> TIMELINE_ZOOM_LADDER[(curIdx + 1).coerceAtMost(TIMELINE_ZOOM_LADDER.lastIndex)]
        else -> TIMELINE_ZOOM_LADDER[curIdx]
    }
}

/**
 * 高密度概览态单击逐级放大（对标 vivo 相册：16列年度概览单击 → 8列，8列单击 → 4列；<=5列返回 null 表示正常打开看图器）。
 */
fun tapZoomInFromOverview(currentColumns: Int): Int? = when {
    currentColumns >= 12 -> 8
    currentColumns in 6..11 -> 4
    else -> null
}

/**
 * 构建智能 Hero Mosaic 时间轴网格项：
 * - 常规密度（3~5 列）且某月份含 >= 3 张媒体时，自动将本月精选图提权为 `2 列宽` Hero Tile；
 * - 高密度概览（8 列 / 12 列年度视图）取消 Hero 提权，保持极速统一微缩方块阵。
 */
fun buildTimelineMosaicEntries(
    sections: List<TimelineMonthSection>,
    favoritePaths: Set<String>,
    columns: Int,
    collapsedMonths: Set<String> = emptySet()
): List<TimelineGridEntry> {
    val safeCols = columns.coerceIn(2, 16)
    val allowHero = safeCols in 3..5
    val out = ArrayList<TimelineGridEntry>(sections.sumOf { it.images.size + 1 })
    for (sec in sections) {
        val collapsed = sec.monthKey in collapsedMonths
        out.add(
            TimelineGridEntry.MonthHeader(
                monthKey = sec.monthKey,
                displayTitle = sec.displayTitle,
                itemCount = sec.images.size,
                isCollapsed = collapsed,
                previewImages = sec.images.take(3)
            )
        )
        if (collapsed) continue
        val heroIdx = if (allowHero && sec.images.size >= 3) {
            sec.images.indexOfFirst { it.path in favoritePaths }
                .takeIf { it >= 0 }
                ?: sec.images.indexOfFirst { it.isVideo }.takeIf { it >= 0 }
                ?: 0
        } else -1

        val ordered = if (heroIdx > 0) {
            buildList(sec.images.size) {
                add(sec.images[heroIdx])
                sec.images.forEachIndexed { idx, asset -> if (idx != heroIdx) add(asset) }
            }
        } else {
            sec.images
        }

        ordered.forEachIndexed { idx, asset ->
            val promoteHero = heroIdx >= 0 && idx == 0
            out.add(
                TimelineGridEntry.PhotoTile(
                    image = asset,
                    spanCols = if (promoteHero) 2.coerceAtMost(safeCols) else 1,
                    isHero = promoteHero,
                    monthKey = sec.monthKey,
                    sectionTitle = sec.displayTitle
                )
            )
        }
    }
    return out
}

/**
 * 根据双指捏合手势动态调整列数步进（纯函数，便于单测）：
 * - 手指张开（zoom > 1.24）：列数减少（单图变大）5 -> 4 -> 3 -> 2；
 * - 手指捏紧（zoom < 0.80）：列数增多（全局紧凑）2 -> 3 -> 4 -> 5。
 */
fun stepPinchGridColumns(currentColumns: Int, cumulativeZoom: Float): Int {
    val cur = currentColumns.coerceIn(2, 5)
    return when {
        cumulativeZoom >= 1.24f -> (cur - 1).coerceAtLeast(2)
        cumulativeZoom <= 0.80f -> (cur + 1).coerceAtMost(5)
        else -> cur
    }
}

/**
 * 零冲突双指捏合列数缩放修饰符（v3.0.8 升级）：
 * - 仅在双指同时按下时介入，单指滑动/点击完全无拦截透传给底层 LazyGrid / StaggeredGrid；
 * - 不将 [currentColumns] 放入 pointerInput key，支持一次连续双指手势无中断跨越 2↔3↔4↔5↔8↔16 多档；
 * - 捏合过程中实时回传跟手缩放比例与中心点（[onLivePinchTransform]），由调用方在 GPU graphicsLayer 零重组渲染。
 */
@Composable
fun Modifier.pinchGridColumnResizer(
    currentColumns: Int,
    minColumns: Int = 2,
    maxColumns: Int = 5,
    columnSteps: List<Int>? = null,
    onLivePinchTransform: ((scale: Float, pivotX: Float, pivotY: Float) -> Unit)? = null,
    onLivePinchEnd: (() -> Unit)? = null,
    onColumnsChange: (Int) -> Unit
): Modifier {
    val latestColumns by rememberUpdatedState(currentColumns)
    val latestOnColumnsChange by rememberUpdatedState(onColumnsChange)
    val latestOnLivePinch by rememberUpdatedState(onLivePinchTransform)
    val latestOnLivePinchEnd by rememberUpdatedState(onLivePinchEnd)
    return this.pointerInput(minColumns, maxColumns, columnSteps) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var cumulativeZoom = 1f
            var colsNow = if (columnSteps != null) {
                columnSteps.minByOrNull { kotlin.math.abs(it - latestColumns) } ?: latestColumns
            } else {
                latestColumns.coerceIn(minColumns, maxColumns)
            }
            val minBound = columnSteps?.firstOrNull() ?: minColumns
            val maxBound = columnSteps?.lastOrNull() ?: maxColumns
            var didPinch = false
            var lastStepUptimeMs = 0L
            try {
                do {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount >= 2) {
                        val z = event.calculateZoom()
                        if (z != 1f && z.isFinite()) {
                            didPinch = true
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val pivotX = if (size.width > 0) (centroid.x / size.width.toFloat()).coerceIn(0.15f, 0.85f) else 0.5f
                            val pivotY = if (size.height > 0) (centroid.y / size.height.toFloat()).coerceIn(0.15f, 0.85f) else 0.5f
                            cumulativeZoom = (cumulativeZoom * z).coerceIn(0.72f, 1.40f)
                            val nowMs = android.os.SystemClock.uptimeMillis()
                            val stepped = if (nowMs - lastStepUptimeMs >= 260L) {
                                if (columnSteps != null) {
                                    stepTimelineZoomColumns(colsNow, cumulativeZoom)
                                } else {
                                    stepPinchGridColumns(colsNow, cumulativeZoom).coerceIn(minColumns, maxColumns)
                                }
                            } else {
                                colsNow
                            }
                            if (stepped != colsNow) {
                                colsNow = stepped
                                lastStepUptimeMs = nowMs
                                cumulativeZoom = 1f
                                latestOnLivePinch?.invoke(1f, pivotX, pivotY)
                                latestOnColumnsChange(stepped)
                            } else {
                                val atMinEdge = colsNow <= minBound && cumulativeZoom > 1f
                                val atMaxEdge = colsNow >= maxBound && cumulativeZoom < 1f
                                val visualScale = when {
                                    atMinEdge -> 1f + ((cumulativeZoom - 1f) * 0.22f).coerceIn(0f, 0.06f)
                                    atMaxEdge -> 1f - ((1f - cumulativeZoom) * 0.22f).coerceIn(0f, 0.06f)
                                    else -> cumulativeZoom.coerceIn(0.88f, 1.14f)
                                }
                                latestOnLivePinch?.invoke(visualScale, pivotX, pivotY)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                } while (event.changes.any { it.pressed })
            } finally {
                if (didPinch) {
                    latestOnLivePinchEnd?.invoke()
                }
            }
        }
    }
}

private data class TimelineRenderSnapshot(
    val cols: Int,
    val isDenseOverview: Boolean,
    val isYearOverview: Boolean,
    val sections: List<TimelineMonthSection>,
    val entries: List<TimelineGridEntry>,
    val denseRows: List<DenseTimelineRowEntry>
)

/**
 * 全相册时间轴视图（PLAN.md 专项四）：
 * - 顶层悬浮当前「年/月」吸顶胶囊 + 智能 Hero Mosaic 排版（`GridItemSpan` 2 列精选卡）
 * - 右缘高速时间拖拽滑块（Fast Scroller），按住滑动即刻跨越数千张照片并弹出大号月份胶囊
 * - 支持双指捏合无缝切换 2 ↔ 3 ↔ 4 ↔ 5 列
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryTimelineView(
    @Suppress("UNUSED_PARAMETER") folders: List<FolderNode>,
    images: List<ImageAsset>,
    columns: Int,
    selectedIds: Set<String>,
    @Suppress("UNUSED_PARAMETER") selectedFolderPaths: Set<String>,
    @Suppress("UNUSED_PARAMETER") favoriteFolders: Set<String>,
    favoriteImages: Set<String>,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    showAnalysis: Boolean,
    viewerBackground: String,
    alistUrl: String,
    alistToken: String,
    isLoadingMore: Boolean,
    gridState: LazyGridState,
    @Suppress("UNUSED_PARAMETER") onFolderClick: (FolderNode) -> Unit,
    @Suppress("UNUSED_PARAMETER") onFolderSelect: (FolderNode) -> Unit,
    onImageClick: (ImageAsset) -> Unit,
    onImageSelect: (ImageAsset) -> Unit,
    onColumnsChange: (Int) -> Unit,
    collapsedMonths: Set<String> = emptySet(),
    onToggleMonthCollapse: ((String) -> Unit)? = null,
    onToggleCollapseAll: ((List<String>) -> Unit)? = null,
    topContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
    showStickyControls: Boolean = true,
    itemOverlayBadge: ((ImageAsset) -> String?)? = null,
    timelineMonthIndex: List<com.example.albumassistant.domain.model.TimelineMonthIndexItem> = emptyList(),
    onEnsureTimelineMonthLoaded: (suspend (String) -> Boolean)? = null,
    onLoadMore: () -> Unit = {},
    syncBadgeResolver: ((ImageAsset) -> com.example.albumassistant.data.service.CloudSyncBadgeState)? = null,
    showFormatBadges: Boolean = true
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val context = LocalContext.current
    val isDarkCanvas = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val safeCols = TIMELINE_ZOOM_LADDER.minByOrNull { kotlin.math.abs(it - columns) } ?: columns.coerceIn(2, 16)
    val isYearOverview = safeCols >= 12
    val isDenseOverview = safeCols >= 6

    // 为每一列数档位维护独立的滚动状态，确保 AnimatedContent 280ms 缩放交叉融合期间新旧两层互不抢占/跳动
    val gridStatesByCols = remember(gridState) {
        mutableMapOf<Int, LazyGridState>().apply { put(safeCols, gridState) }
    }
    val denseStatesByCols = remember { mutableMapOf<Int, LazyListState>() }
    fun gridStateFor(cols: Int): LazyGridState = gridStatesByCols.getOrPut(cols) { LazyGridState() }
    fun denseStateFor(cols: Int): LazyListState = denseStatesByCols.getOrPut(cols) { LazyListState() }

    // 原子化构建时间轴渲染快照：新列数的分组与条目未 100% 就绪前保持上一帧快照，彻底消除 >300 张切列时的空屏闪白！
    val renderedSnapshot by produceState(
        initialValue = run {
            if (images.size <= 300) {
                val initSections = if (isYearOverview) groupImagesByTimelineYear(images, isEn)
                else groupImagesByTimelineMonth(images, isEn)
                TimelineRenderSnapshot(
                    cols = safeCols,
                    isDenseOverview = isDenseOverview,
                    isYearOverview = isYearOverview,
                    sections = initSections,
                    entries = if (isDenseOverview) emptyList() else buildTimelineMosaicEntries(initSections, favoriteImages, safeCols, collapsedMonths),
                    denseRows = if (isDenseOverview) buildDenseTimelineRows(initSections, safeCols, collapsedMonths) else emptyList()
                )
            } else {
                TimelineRenderSnapshot(
                    cols = safeCols,
                    isDenseOverview = isDenseOverview,
                    isYearOverview = isYearOverview,
                    sections = emptyList(),
                    entries = emptyList(),
                    denseRows = emptyList()
                )
            }
        },
        images, safeCols, isYearOverview, isDenseOverview, favoriteImages, collapsedMonths, isEn
    ) {
        value = if (images.size <= 300) {
            val builtSections = if (isYearOverview) groupImagesByTimelineYear(images, isEn)
            else groupImagesByTimelineMonth(images, isEn)
            TimelineRenderSnapshot(
                cols = safeCols,
                isDenseOverview = isDenseOverview,
                isYearOverview = isYearOverview,
                sections = builtSections,
                entries = if (isDenseOverview) emptyList() else buildTimelineMosaicEntries(builtSections, favoriteImages, safeCols, collapsedMonths),
                denseRows = if (isDenseOverview) buildDenseTimelineRows(builtSections, safeCols, collapsedMonths) else emptyList()
            )
        } else {
            withContext(Dispatchers.Default) {
                val builtSections = if (isYearOverview) groupImagesByTimelineYear(images, isEn)
                else groupImagesByTimelineMonth(images, isEn)
                TimelineRenderSnapshot(
                    cols = safeCols,
                    isDenseOverview = isDenseOverview,
                    isYearOverview = isYearOverview,
                    sections = builtSections,
                    entries = if (isDenseOverview) emptyList() else buildTimelineMosaicEntries(builtSections, favoriteImages, safeCols, collapsedMonths),
                    denseRows = if (isDenseOverview) buildDenseTimelineRows(builtSections, safeCols, collapsedMonths) else emptyList()
                )
            }
        }
    }

    val activeCols = renderedSnapshot.cols
    val activeDenseOverview = renderedSnapshot.isDenseOverview
    val activeYearOverview = renderedSnapshot.isYearOverview
    val sections = renderedSnapshot.sections
    val entries = renderedSnapshot.entries
    val denseRows = renderedSnapshot.denseRows
    val activeGridState = gridStateFor(activeCols)
    val activeDenseState = denseStateFor(activeCols)

    val allSectionKeys = remember(sections) { sections.map { it.monthKey } }

    // 统一监听当前活跃档位（8/16 列微缩或 2~5 列网格）的触底预加载，切换任意列数都不断档
    LaunchedEffect(activeDenseState, activeGridState, activeDenseOverview, isLoadingMore) {
        if (activeDenseOverview) {
            snapshotFlow {
                val info = activeDenseState.layoutInfo
                val total = info.totalItemsCount
                val lastIdx = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 0 && lastIdx >= (total - 8)
            }.collect { shouldLoad ->
                if (shouldLoad && !isLoadingMore) {
                    onLoadMore()
                }
            }
        } else {
            snapshotFlow {
                val info = activeGridState.layoutInfo
                val total = info.totalItemsCount
                val lastIdx = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 0 && lastIdx >= (total - 12)
            }.collect { shouldLoad ->
                if (shouldLoad && !isLoadingMore) {
                    onLoadMore()
                }
            }
        }
    }

    // 单击概览图放大（16列→8列→4列）或捏合后精准锚定到目标图片所在位置
    var pendingAnchorImageId by remember { mutableStateOf<String?>(null) }
    var pendingJumpSectionKey by remember { mutableStateOf<String?>(null) }
    var showJumpPickerSheet by remember { mutableStateOf(false) }
    var zoomHudText by remember { mutableStateOf<String?>(null) }
    var zoomHudTick by remember { mutableIntStateOf(0) }

    val jumpMonthItems = remember(showJumpPickerSheet, timelineMonthIndex, sections, activeYearOverview, isEn) {
        if (!showJumpPickerSheet) {
            emptyList()
        } else if (timelineMonthIndex.isNotEmpty()) {
            timelineMonthIndex
        } else {
            val monthSecs = if (activeYearOverview) groupImagesByTimelineMonth(images, isEn) else sections
            monthSecs.map {
                com.example.albumassistant.domain.model.TimelineMonthIndexItem(
                    key = it.monthKey,
                    title = it.displayTitle,
                    year = it.year,
                    month = it.month,
                    count = it.images.size
                )
            }
        }
    }

    LaunchedEffect(renderedSnapshot, pendingAnchorImageId) {
        val anchorId = pendingAnchorImageId ?: return@LaunchedEffect
        if (renderedSnapshot.cols != safeCols) return@LaunchedEffect
        val stripOffset = if (folders.isNotEmpty()) 1 else 0
        if (renderedSnapshot.isDenseOverview) {
            val targetRowIdx = renderedSnapshot.denseRows.indexOfFirst { row ->
                row is DenseTimelineRowEntry.PhotoStripRow && row.images.any { it.id == anchorId }
            }
            if (targetRowIdx >= 0) {
                denseStateFor(renderedSnapshot.cols).scrollToItem((targetRowIdx + stripOffset - 2).coerceAtLeast(0))
                pendingAnchorImageId = null
            }
        } else {
            val targetIdx = renderedSnapshot.entries.indexOfFirst { it is TimelineGridEntry.PhotoTile && it.image.id == anchorId }
            if (targetIdx >= 0) {
                gridStateFor(renderedSnapshot.cols).scrollToItem((targetIdx + stripOffset - renderedSnapshot.cols).coerceAtLeast(0))
                pendingAnchorImageId = null
            }
        }
    }

    LaunchedEffect(renderedSnapshot, pendingJumpSectionKey) {
        val secKey = pendingJumpSectionKey ?: return@LaunchedEffect
        val stripOffset = if (folders.isNotEmpty()) 1 else 0
        if (renderedSnapshot.isDenseOverview) {
            val targetIdx = renderedSnapshot.denseRows.indexOfFirst {
                it is DenseTimelineRowEntry.SectionHeader &&
                    (it.sectionKey == secKey || it.sectionKey.startsWith(secKey) || secKey.startsWith(it.sectionKey))
            }
            if (targetIdx >= 0) {
                denseStateFor(renderedSnapshot.cols).scrollToItem((targetIdx + stripOffset).coerceAtLeast(0))
                pendingJumpSectionKey = null
            }
        } else {
            val targetIdx = renderedSnapshot.entries.indexOfFirst {
                it is TimelineGridEntry.MonthHeader && (it.monthKey == secKey || it.monthKey.startsWith(secKey))
            }
            if (targetIdx >= 0) {
                gridStateFor(renderedSnapshot.cols).scrollToItem((targetIdx + stripOffset).coerceAtLeast(0))
                pendingJumpSectionKey = null
            }
        }
    }

    LaunchedEffect(zoomHudTick) {
        if (zoomHudTick > 0 && zoomHudText != null) {
            kotlinx.coroutines.delay(1350L)
            zoomHudText = null
        }
    }

    fun triggerZoomColumns(nextCols: Int, anchorImageId: String? = null) {
        val clamped = TIMELINE_ZOOM_LADDER.minByOrNull { kotlin.math.abs(it - nextCols) } ?: 4
        if (clamped == safeCols) return
        if (anchorImageId != null) {
            pendingAnchorImageId = anchorImageId
        } else if (activeDenseOverview) {
            val firstRow = denseRows.drop(activeDenseState.firstVisibleItemIndex.coerceAtLeast(0))
                .firstOrNull { it is DenseTimelineRowEntry.PhotoStripRow } as? DenseTimelineRowEntry.PhotoStripRow
            firstRow?.images?.firstOrNull()?.let { pendingAnchorImageId = it.id }
        } else {
            val firstPhoto = entries.drop(activeGridState.firstVisibleItemIndex.coerceAtLeast(0))
                .firstOrNull { it is TimelineGridEntry.PhotoTile } as? TimelineGridEntry.PhotoTile
            if (firstPhoto != null) pendingAnchorImageId = firstPhoto.image.id
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        zoomHudText = when {
            clamped >= 10 -> if (isEn) "Year View · ${clamped} cols · Tap to zoom" else "年度时间流 · ${clamped}列 · 单击放大"
            clamped >= 6 -> if (isEn) "Overview · ${clamped} cols · Tap to zoom" else "密集概览 · ${clamped}列 · 单击放大"
            else -> if (isEn) "$clamped cols" else "${clamped}列"
        }
        zoomHudTick++
        onColumnsChange(clamped)
    }

    val hasFolderStrip = folders.isNotEmpty()
    val currentStickyInfo by remember(renderedSnapshot, hasFolderStrip, activeDenseState, activeGridState) {
        derivedStateOf {
            val stripOffset = if (hasFolderStrip) 1 else 0
            if (renderedSnapshot.isDenseOverview) {
                val firstIdx = (activeDenseState.firstVisibleItemIndex - stripOffset)
                    .coerceIn(0, (renderedSnapshot.denseRows.size - 1).coerceAtLeast(0))
                when (val r = renderedSnapshot.denseRows.getOrNull(firstIdx)) {
                    is DenseTimelineRowEntry.SectionHeader -> r.sectionKey to r.displayTitle
                    is DenseTimelineRowEntry.PhotoStripRow -> r.sectionKey to r.sectionTitle
                    null -> renderedSnapshot.sections.firstOrNull()?.let { it.monthKey to it.displayTitle } ?: ("" to "")
                }
            } else {
                val firstIdx = (activeGridState.firstVisibleItemIndex - stripOffset)
                    .coerceIn(0, (renderedSnapshot.entries.size - 1).coerceAtLeast(0))
                when (val e = renderedSnapshot.entries.getOrNull(firstIdx)) {
                    is TimelineGridEntry.MonthHeader -> e.monthKey to e.displayTitle
                    is TimelineGridEntry.PhotoTile -> e.monthKey to e.sectionTitle
                    null -> renderedSnapshot.sections.firstOrNull()?.let { it.monthKey to it.displayTitle } ?: ("" to "")
                }
            }
        }
    }
    val currentStickyMonthKey = currentStickyInfo.first
    val currentStickyTitle = currentStickyInfo.second
    val allCollapsed = allSectionKeys.isNotEmpty() && allSectionKeys.all { it in collapsedMonths }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var scrubLabel by remember { mutableStateOf("") }

    val activeItemCount = if (activeDenseOverview) denseRows.size else entries.size
    val scrollProgress by remember(activeItemCount, activeDenseOverview, activeDenseState, activeGridState) {
        derivedStateOf {
            val total = activeItemCount.coerceAtLeast(1)
            val firstIdx = if (activeDenseOverview) activeDenseState.firstVisibleItemIndex else activeGridState.firstVisibleItemIndex
            (firstIdx.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
    }

    // 静态保留顶部停靠栏高度（50dp 完整覆盖胶囊行+分隔线，绝不裁切首行年份标题，且绝不在滑动期间做动画触发重测）
    val stickyReserveDp = if (images.isNotEmpty() && (onToggleMonthCollapse != null || sections.isNotEmpty())) 50.dp else 4.dp

    // 120Hz 双指捏合实时视觉缩放状态（仅在 graphicsLayer 抽读，零重组）
    var isLivePinching by remember { mutableStateOf(false) }
    var livePinchScale by remember { mutableFloatStateOf(1f) }
    var livePinchPivot by remember { mutableStateOf(TransformOrigin.Center) }
    val livePinchReboundAnim = remember { Animatable(1f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pinchGridColumnResizer(
                currentColumns = safeCols,
                minColumns = 2,
                maxColumns = 16,
                columnSteps = TIMELINE_ZOOM_LADDER,
                onLivePinchTransform = { scale, px, py ->
                    isLivePinching = true
                    livePinchScale = scale
                    livePinchPivot = TransformOrigin(px, py)
                },
                onLivePinchEnd = {
                    val snapScale = livePinchScale
                    isLivePinching = false
                    livePinchScale = 1f
                    scope.launch {
                        livePinchReboundAnim.snapTo(snapScale)
                        livePinchReboundAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.84f, stiffness = 460f)
                        )
                    }
                },
                onColumnsChange = { next ->
                    triggerZoomColumns(next)
                }
            )
    ) {
        // 不闪烁实底覆层溶解过渡：旧层在下保持实底不提前变透，新层带纯色画布底在顶层轻幅缩放淡入，
        // 即使从 3 列直接大跨度跳到 8/16 列也零频闪、零透底闪白！
        AnimatedContent(
            targetState = renderedSnapshot,
            contentKey = { it.cols },
            transitionSpec = {
                val zoomingOut = targetState.cols > initialState.cols
                val isBigJump = kotlin.math.abs(targetState.cols - initialState.cols) >= 3 ||
                    targetState.isDenseOverview != initialState.isDenseOverview
                val pivot = if (isBigJump) TransformOrigin.Center else livePinchPivot
                val enter = fadeIn(
                    animationSpec = tween(
                        durationMillis = if (isBigJump) 150 else 175,
                        easing = FastOutSlowInEasing
                    )
                ) + scaleIn(
                    initialScale = if (isBigJump) {
                        if (zoomingOut) 1.045f else 0.955f
                    } else {
                        if (zoomingOut) 1.07f else 0.93f
                    },
                    transformOrigin = pivot,
                    animationSpec = tween(
                        durationMillis = if (isBigJump) 170 else 200,
                        easing = FastOutSlowInEasing
                    )
                )
                // 旧层保持 100% 不透明撑底直至新层覆盖完成后才淡出，数学上彻底杜绝过渡半透明闪烁
                val exit = fadeOut(
                    animationSpec = tween(
                        durationMillis = 80,
                        delayMillis = if (isBigJump) 130 else 150,
                        easing = FastOutSlowInEasing
                    )
                )
                androidx.compose.animation.ContentTransform(
                    targetContentEnter = enter,
                    initialContentExit = exit,
                    targetContentZIndex = 1f,
                    sizeTransform = SizeTransform(clip = false)
                )
            },
            label = "timeline_column_zoom_morph",
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = if (isLivePinching) livePinchScale else livePinchReboundAnim.value
                    scaleX = s
                    scaleY = s
                    transformOrigin = livePinchPivot
                }
        ) { snap ->
            val snapGapDp = when {
                snap.isYearOverview -> 1.dp
                snap.isDenseOverview -> 1.5.dp
                else -> 2.dp
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
            if (snap.isDenseOverview) {
                val snapDenseState = denseStateFor(snap.cols)
                val microTargetPx = if (snap.isYearOverview) 64 else 128
                val tapZoomTarget = tapZoomInFromOverview(snap.cols)
                LazyColumn(
                    state = snapDenseState,
                    contentPadding = PaddingValues(
                        start = snapGapDp,
                        end = snapGapDp,
                        top = topContentPadding + stickyReserveDp,
                        bottom = 148.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(snapGapDp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (folders.isNotEmpty()) {
                        item(key = "dense_subfolder_strip", contentType = "dense_subfolders") {
                            CompactSubfolderStrip(
                                folders = folders,
                                selectedFolderPaths = selectedFolderPaths,
                                favoriteFolders = favoriteFolders,
                                onFolderClick = onFolderClick,
                                onFolderSelect = onFolderSelect
                            )
                        }
                    }
                    lazyColumnItems(
                        items = snap.denseRows,
                        key = { it.stableKey },
                        contentType = { row ->
                            when (row) {
                                is DenseTimelineRowEntry.SectionHeader -> "dense_hdr"
                                is DenseTimelineRowEntry.PhotoStripRow -> "dense_strip_${row.columns}"
                            }
                        }
                    ) { row ->
                        when (row) {
                            is DenseTimelineRowEntry.SectionHeader -> {
                                val canToggle = onToggleMonthCollapse != null
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (canToggle) Modifier.clickable { onToggleMonthCollapse?.invoke(row.sectionKey) }
                                            else Modifier
                                        )
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (canToggle) {
                                            Icon(
                                                imageVector = if (row.isCollapsed) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text(
                                            text = row.displayTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (isEn) "${row.itemCount}" else "${row.itemCount} 张",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            is DenseTimelineRowEntry.PhotoStripRow -> {
                                DenseMicroStripRow(
                                    row = row,
                                    gapDp = snapGapDp,
                                    targetPx = microTargetPx,
                                    selectedIds = selectedIds,
                                    blurNsfw = blurNsfw,
                                    nsfwThreshold = nsfwThreshold,
                                    isDarkCanvas = isDarkCanvas,
                                    alistUrl = alistUrl,
                                    alistToken = alistToken,
                                    context = context,
                                    isScrollingProvider = { snapDenseState.isScrollInProgress },
                                    onImageClick = { clicked ->
                                        if (selectedIds.isEmpty() && tapZoomTarget != null) {
                                            livePinchPivot = TransformOrigin.Center
                                            triggerZoomColumns(tapZoomTarget, anchorImageId = clicked.id)
                                        } else {
                                            onImageClick(clicked)
                                        }
                                    },
                                    onImageSelect = onImageSelect
                                )
                            }
                        }
                    }
                    if (isLoadingMore) {
                        item(key = "dense_loading_more", contentType = "dense_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            } else {
                val snapGridState = gridStateFor(snap.cols)
                LazyVerticalGrid(
                    state = snapGridState,
                    columns = GridCells.Fixed(snap.cols),
                    contentPadding = PaddingValues(
                        start = snapGapDp,
                        end = snapGapDp,
                        top = topContentPadding + stickyReserveDp,
                        bottom = 148.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(snapGapDp),
                    verticalArrangement = Arrangement.spacedBy(snapGapDp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (folders.isNotEmpty()) {
                        item(key = "tl_subfolder_strip", span = { GridItemSpan(maxLineSpan) }, contentType = "tl_subfolders") {
                            CompactSubfolderStrip(
                                folders = folders,
                                selectedFolderPaths = selectedFolderPaths,
                                favoriteFolders = favoriteFolders,
                                onFolderClick = onFolderClick,
                                onFolderSelect = onFolderSelect
                            )
                        }
                    }
                    items(
                        items = snap.entries,
                        key = { it.stableKey },
                        span = { entry ->
                            when (entry) {
                                is TimelineGridEntry.MonthHeader -> GridItemSpan(maxLineSpan)
                                is TimelineGridEntry.PhotoTile -> GridItemSpan(entry.spanCols.coerceAtMost(maxLineSpan))
                            }
                        },
                        contentType = { entry ->
                            when (entry) {
                                is TimelineGridEntry.MonthHeader -> "tl_header"
                                is TimelineGridEntry.PhotoTile -> if (entry.isHero) "tl_hero" else "tl_tile"
                            }
                        }
                    ) { entry ->
                        val placementModifier = Modifier
                        when (entry) {
                            is TimelineGridEntry.MonthHeader -> {
                        val canToggle = onToggleMonthCollapse != null
                        val chevronRotation by animateFloatAsState(
                            targetValue = if (entry.isCollapsed) -90f else 0f,
                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                            label = "month_chevron_rot"
                        )
                        val containerBg = if (entry.isCollapsed) {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.background
                        }
                        Surface(
                            modifier = placementModifier
                                .fillMaxWidth()
                                .padding(
                                    start = if (entry.isCollapsed) 6.dp else 0.dp,
                                    end = if (entry.isCollapsed) 6.dp else 0.dp,
                                    top = if (entry.isCollapsed) 5.dp else 10.dp,
                                    bottom = if (entry.isCollapsed) 2.dp else 4.dp
                                ),
                            shape = RoundedCornerShape(if (entry.isCollapsed) 12.dp else 0.dp),
                            color = containerBg,
                            border = if (entry.isCollapsed) {
                                BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            } else null
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (canToggle) Modifier.clickable { onToggleMonthCollapse?.invoke(entry.monthKey) }
                                        else Modifier
                                    )
                                    .padding(
                                        horizontal = if (entry.isCollapsed) 12.dp else 10.dp,
                                        vertical = if (entry.isCollapsed) 10.dp else 6.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (canToggle) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .graphicsLayer { rotationZ = chevronRotation }
                                        )
                                    }
                                    Text(
                                        text = entry.displayTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (entry.isCollapsed && entry.previewImages.isNotEmpty() && !blurNsfw) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            entry.previewImages.take(3).forEach { preview ->
                                                val pUrl = remember(preview.path, preview.thumbUrl, alistUrl) {
                                                    if (preview.path.startsWith("alist://")) {
                                                        com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(preview.path)
                                                            ?: preview.thumbUrl?.takeIf { it.isNotBlank() }
                                                            ?: preview.rawUrl?.takeIf { it.isNotBlank() }
                                                            ?: AlistService.buildDownloadUrl(alistUrl, preview.path, preview.alistSign)
                                                    } else preview.path
                                                }
                                                AsyncImage(
                                                    model = remember(pUrl, alistToken) {
                                                        coil.request.ImageRequest.Builder(context)
                                                            .data(pUrl)
                                                            .size(120)
                                                            .memoryCacheKey("tl_mini:$pUrl")
                                                            .apply {
                                                                if (alistToken.isNotEmpty() && pUrl.startsWith("http") && AlistService.isSameHost(alistUrl, pUrl)) {
                                                                    addHeader("Authorization", alistToken)
                                                                }
                                                            }
                                                            .crossfade(false)
                                                            .build()
                                                    },
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (entry.isCollapsed) {
                                            if (isEn) "${entry.itemCount} items" else "${entry.itemCount} 张"
                                        } else {
                                            "${entry.itemCount}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    is TimelineGridEntry.PhotoTile -> {
                        val tapZoomTarget = tapZoomInFromOverview(snap.cols)
                        TimelinePhotoTileCard(
                            image = entry.image,
                            isHero = entry.isHero,
                            columns = snap.cols,
                            aspectRatio = if (entry.isHero) 2.02f else 1f,
                            isSelected = entry.image.id in selectedIds,
                            isFavorite = entry.image.path in favoriteImages,
                            blurNsfw = blurNsfw,
                            nsfwThreshold = nsfwThreshold,
                            showAnalysis = showAnalysis && !snap.isDenseOverview,
                            viewerBackground = viewerBackground,
                            alistUrl = alistUrl,
                            alistToken = alistToken,
                            context = context,
                            isDarkCanvas = isDarkCanvas,
                            cornerRadiusDp = 3,
                            overlayBadgeText = itemOverlayBadge?.invoke(entry.image),
                            syncBadge = syncBadgeResolver?.invoke(entry.image)
                                ?: com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
                            showFormatBadges = showFormatBadges,
                            modifier = placementModifier,
                            onClick = {
                                if (selectedIds.isEmpty() && tapZoomTarget != null) {
                                    livePinchPivot = TransformOrigin.Center
                                    triggerZoomColumns(tapZoomTarget, anchorImageId = entry.image.id)
                                } else {
                                    onImageClick(entry.image)
                                }
                            },
                            onLongClick = { onImageSelect(entry.image) }
                        )
                    }
                }
            }

            if (isLoadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                }
            }
        }
            }
            }
        }

        // 顶部停靠年/月快速跳转栏 + 一键折叠 + 年度缩放快捷切换（自带不透明底栏，彻底杜绝滚屏时照片透出或被胶囊遮挡）
        AnimatedVisibility(
            visible = showStickyControls && currentStickyTitle.isNotEmpty() && images.isNotEmpty(),
            enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(190, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = topContentPadding)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 点击顶部年/月胶囊 → 打开「年月快速跳转面板」，不再与下方月份折叠重复
                        Surface(
                            onClick = { showJumpPickerSheet = true },
                            enabled = images.isNotEmpty(),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = currentStickyTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (isEn) "Jump to month" else "跳转年月",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }

                        if (onToggleCollapseAll != null && sections.size >= 2) {
                            Surface(
                                onClick = { onToggleCollapseAll.invoke(allSectionKeys) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = if (allCollapsed) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (allCollapsed) {
                                            if (isEn) "Expand" else "展开"
                                        } else {
                                            if (isEn) "Fold" else "折叠"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        // 单手快捷缩放档位切换胶囊（常规 ↔ 8列 ↔ 16列年视图）
                        Surface(
                            onClick = {
                                livePinchPivot = TransformOrigin.Center
                                val nextQuickCols = when {
                                    safeCols >= 12 -> 8
                                    safeCols >= 6 -> 4
                                    else -> 16
                                }
                                triggerZoomColumns(nextQuickCols)
                            },
                            shape = CircleShape,
                            color = if (isDenseOverview) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                0.6.dp,
                                if (isDenseOverview) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)
                            )
                        ) {
                            Text(
                                text = when {
                                    isYearOverview -> if (isEn) "Year · 16" else "年 · 16列"
                                    isDenseOverview -> if (isEn) "8 cols" else "8列"
                                    else -> if (isEn) "Year" else "年视图"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isDenseOverview) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isDenseOverview) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                }
            }
        }

        // 双指缩放 / 单击放大时的瞬时缩放提示胶囊
        AnimatedVisibility(
            visible = zoomHudText != null,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 112.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = zoomHudText.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        if (showJumpPickerSheet && jumpMonthItems.isNotEmpty()) {
            TimelineJumpPickerSheet(
                monthItems = jumpMonthItems,
                currentKey = currentStickyMonthKey,
                isYearOverview = isYearOverview,
                isEn = isEn,
                onDismiss = { showJumpPickerSheet = false },
                onJumpToKey = { targetKey, switchToMonthlyIfYear ->
                    showJumpPickerSheet = false
                    if (switchToMonthlyIfYear && isYearOverview) {
                        onColumnsChange(4)
                    }
                    if (targetKey in collapsedMonths) {
                        onToggleMonthCollapse?.invoke(targetKey)
                    }
                    val yearKey = targetKey.take(4)
                    if (yearKey in collapsedMonths && isYearOverview) {
                        onToggleMonthCollapse?.invoke(yearKey)
                    }
                    pendingJumpSectionKey = targetKey
                    val alreadyLoaded = sections.any { it.monthKey == targetKey || it.monthKey.startsWith(targetKey) }
                    if (!alreadyLoaded && onEnsureTimelineMonthLoaded != null) {
                        scope.launch {
                            onEnsureTimelineMonthLoaded.invoke(targetKey)
                        }
                    }
                }
            )
        }

        // 右缘高速时间轴滑块（Fast Scroller + 悬浮年份月份大胶囊，同时支持常规网格与 8/16 列微缩画布行引擎）
        if (activeItemCount >= 10) {
            BoxWithConstraints(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(28.dp)
                    .padding(top = 44.dp, bottom = 120.dp)
                    .pointerInput(activeItemCount, activeDenseOverview, activeCols) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                isScrubbing = true
                                val frac = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                scrubFraction = frac
                                if (activeDenseOverview && denseRows.isNotEmpty()) {
                                    val idx = (frac * (denseRows.size - 1)).roundToInt().coerceIn(0, denseRows.lastIndex)
                                    scrubLabel = denseRows[idx].sectionTitle
                                    scope.launch { activeDenseState.scrollToItem(idx.coerceAtLeast(0)) }
                                } else if (entries.isNotEmpty()) {
                                    val idx = (frac * (entries.size - 1)).roundToInt().coerceAtLeast(0).coerceAtMost(entries.lastIndex)
                                    scrubLabel = entries[idx].sectionTitle
                                    scope.launch { activeGridState.scrollToItem(idx.coerceAtLeast(0)) }
                                }
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val frac = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                scrubFraction = frac
                                if (activeDenseOverview && denseRows.isNotEmpty()) {
                                    val idx = (frac * (denseRows.size - 1)).roundToInt().coerceIn(0, denseRows.lastIndex)
                                    scrubLabel = denseRows[idx].sectionTitle
                                    scope.launch { activeDenseState.scrollToItem(idx.coerceAtLeast(0)) }
                                } else if (entries.isNotEmpty()) {
                                    val idx = (frac * (entries.size - 1)).roundToInt().coerceIn(0, entries.lastIndex)
                                    scrubLabel = entries[idx].sectionTitle
                                    scope.launch { activeGridState.scrollToItem(idx.coerceAtLeast(0)) }
                                }
                            },
                            onDragEnd = { isScrubbing = false },
                            onDragCancel = { isScrubbing = false }
                        )
                    }
            ) {
                val trackHeightPx = with(LocalDensity.current) { maxHeight.toPx() }
                val thumbH = with(LocalDensity.current) { 42.dp.toPx() }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset {
                            val effectiveFrac = if (isScrubbing) scrubFraction else scrollProgress
                            val y = ((trackHeightPx - thumbH).coerceAtLeast(0f) * effectiveFrac).roundToInt()
                            IntOffset(x = 0, y = y)
                        }
                        .padding(end = 3.dp)
                        .width(if (isScrubbing) 8.dp else 5.dp)
                        .height(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (isScrubbing) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                        )
                )
            }

            AnimatedVisibility(
                visible = isScrubbing && scrubLabel.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 36.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = scrubLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * 原生纵横比瀑布流视图（PLAN.md 专项四 `LazyVerticalStaggeredGrid`）：
 * - 零强制正方形裁切，实时探测原图纵横比呈现竖图/横图/长图自然构图；
 * - 支持双指捏合动态切换 2 ↔ 3 ↔ 4 列并触发底部无限加载。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryWaterfallView(
    @Suppress("UNUSED_PARAMETER") folders: List<FolderNode>,
    images: List<ImageAsset>,
    columns: Int,
    selectedIds: Set<String>,
    @Suppress("UNUSED_PARAMETER") selectedFolderPaths: Set<String>,
    @Suppress("UNUSED_PARAMETER") favoriteFolders: Set<String>,
    favoriteImages: Set<String>,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    showAnalysis: Boolean,
    viewerBackground: String,
    alistUrl: String,
    alistToken: String,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    staggeredState: LazyStaggeredGridState,
    onLoadMore: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onFolderClick: (FolderNode) -> Unit,
    @Suppress("UNUSED_PARAMETER") onFolderSelect: (FolderNode) -> Unit,
    onImageClick: (ImageAsset) -> Unit,
    onImageSelect: (ImageAsset) -> Unit,
    onColumnsChange: (Int) -> Unit,
    topContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
    itemOverlayBadge: ((ImageAsset) -> String?)? = null,
    syncBadgeResolver: ((ImageAsset) -> com.example.albumassistant.data.service.CloudSyncBadgeState)? = null,
    showFormatBadges: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val isDarkCanvas = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
    val safeCols = columns.coerceIn(2, 4)

    LaunchedEffect(staggeredState, hasMore, isLoadingMore) {
        snapshotFlow {
            val layoutInfo = staggeredState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastIdx = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastIdx >= (total - 10)
        }.collect { shouldLoad ->
            if (shouldLoad && hasMore && !isLoadingMore) {
                onLoadMore()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pinchGridColumnResizer(
                currentColumns = safeCols,
                minColumns = 2,
                maxColumns = 4,
                onColumnsChange = { next ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onColumnsChange(next)
                }
            )
    ) {
        LazyVerticalStaggeredGrid(
            state = staggeredState,
            columns = StaggeredGridCells.Fixed(safeCols),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = topContentPadding + 4.dp, bottom = 148.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalItemSpacing = 4.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            if (folders.isNotEmpty()) {
                item(key = "wf_subfolder_strip", span = StaggeredGridItemSpan.FullLine, contentType = "wf_subfolders") {
                    CompactSubfolderStrip(
                        folders = folders,
                        selectedFolderPaths = selectedFolderPaths,
                        favoriteFolders = favoriteFolders,
                        onFolderClick = onFolderClick,
                        onFolderSelect = onFolderSelect
                    )
                }
            }
            staggeredItems(
                items = images,
                key = { "wf_img_${it.id}" },
                contentType = { "wf_photo" }
            ) { image ->
                val probePath = remember(image.path) {
                    if (image.path.startsWith("alist://")) {
                        com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path) ?: image.path
                    } else image.path
                }
                val seededRatio = remember(probePath) {
                    MediaDimensionProber.peekAspectRatio(probePath)?.coerceIn(0.56f, 1.85f) ?: 1f
                }
                var ratio by remember(probePath) { mutableFloatStateOf(seededRatio) }
                LaunchedEffect(probePath, image.isVideo) {
                    if (MediaDimensionProber.peekAspectRatio(probePath) == null && !probePath.startsWith("alist://")) {
                        val probed = withContext(Dispatchers.IO) {
                            MediaDimensionProber.probe(probePath, isVideo = image.isVideo)
                        }
                        if (probed != null && probed.width > 0 && probed.height > 0) {
                            ratio = (probed.width.toFloat() / probed.height.toFloat()).coerceIn(0.56f, 1.85f)
                        }
                    }
                }
                TimelinePhotoTileCard(
                    image = image,
                    isHero = false,
                    columns = safeCols,
                    aspectRatio = ratio,
                    isSelected = image.id in selectedIds,
                    isFavorite = image.path in favoriteImages,
                    blurNsfw = blurNsfw,
                    nsfwThreshold = nsfwThreshold,
                    showAnalysis = showAnalysis,
                    viewerBackground = viewerBackground,
                    alistUrl = alistUrl,
                    alistToken = alistToken,
                    context = context,
                    isDarkCanvas = isDarkCanvas,
                    cornerRadiusDp = 6,
                    overlayBadgeText = itemOverlayBadge?.invoke(image),
                    syncBadge = syncBadgeResolver?.invoke(image)
                        ?: com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
                    showFormatBadges = showFormatBadges,
                    onClick = { onImageClick(image) },
                    onLongClick = { onImageSelect(image) }
                )
            }

            if (isLoadingMore) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineCompactFolderTile(
    folder: FolderNode,
    isSelected: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.15f)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isFavorite) {
                Icon(
                    Icons.Default.Star,
                    contentDescription = null,
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.align(Alignment.TopStart).size(14.dp)
                )
            }
            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactSubfolderStrip(
    folders: List<FolderNode>,
    selectedFolderPaths: Set<String>,
    favoriteFolders: Set<String>,
    onFolderClick: (FolderNode) -> Unit,
    onFolderSelect: (FolderNode) -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.lazy.LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(folders.size, key = { folders[it].path }) { idx ->
            val folder = folders[idx]
            val selected = folder.path in selectedFolderPaths
            val fav = folder.path in favoriteFolders
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { onFolderClick(folder) },
                        onLongClick = { onFolderSelect(folder) }
                    ),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (selected) 1.4.dp else 0.8.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false
                    )
                    if (fav) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    folder.imageCount?.let { count ->
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelinePhotoTileCard(
    image: ImageAsset,
    isHero: Boolean,
    columns: Int = 3,
    aspectRatio: Float,
    isSelected: Boolean,
    isFavorite: Boolean,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    showAnalysis: Boolean,
    viewerBackground: String,
    alistUrl: String,
    alistToken: String,
    context: android.content.Context = LocalContext.current,
    isDarkCanvas: Boolean = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current,
    cornerRadiusDp: Int = 8,
    overlayBadgeText: String? = null,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    showFormatBadges: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val syncedLocalPath = remember(image.path) {
        if (image.path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path)
        } else null
    }
    val effectivePath = syncedLocalPath ?: image.path
    val isAlist = effectivePath.startsWith("alist://")
    val isDenseTile = columns >= 6
    val nsfwScore = remember(image.label, isDarkCanvas, blurNsfw, isDenseTile) {
        if (!blurNsfw) 0f
        else com.example.albumassistant.domain.model.effectiveNsfwScore(
            image.label?.safeTags.orEmpty(),
            image.label?.nsfw,
            if (isDarkCanvas) "black" else "white"
        ) ?: 0f
    }
    val shouldBlur = blurNsfw && nsfwScore >= nsfwThreshold

    val candidateUrls = remember(effectivePath, isAlist, image.path, image.thumbUrl, image.rawUrl, image.alistSign, alistUrl) {
        if (isAlist) {
            listOfNotNull(
                image.thumbUrl?.takeIf { it.isNotBlank() },
                image.rawUrl?.takeIf { it.isNotBlank() },
                if (alistUrl.isNotEmpty()) {
                    AlistService.buildDownloadUrl(alistUrl, image.path, image.alistSign).takeIf { it.isNotBlank() }
                } else null
            ).distinct().ifEmpty { listOf(image.path) }
        } else {
            listOf(effectivePath)
        }
    }
    var candidateIndex by remember(image.path, candidateUrls) { mutableIntStateOf(0) }
    val imageUrl = candidateUrls.getOrElse(candidateIndex) { candidateUrls.last() }
    val mediaKind = if (isDenseTile) {
        com.example.albumassistant.data.service.MediaKindBadge.STATIC
    } else {
        com.example.albumassistant.ui.components.rememberMediaKindBadge(
            path = effectivePath,
            name = image.name,
            isVideo = image.isVideo,
            size = image.size,
            modified = image.modified
        )
    }

    val targetSizePx = remember(isHero, columns) {
        when {
            isHero -> 960
            columns <= 2 -> 720
            columns == 3 -> 560
            columns == 4 -> 440
            columns == 5 -> 360
            columns <= 9 -> 144
            else -> 64
        }
    }

    val shape = remember(cornerRadiusDp) {
        if (cornerRadiusDp > 0) RoundedCornerShape(cornerRadiusDp.dp) else androidx.compose.ui.graphics.RectangleShape
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.52f, 2.05f))
            .then(if (cornerRadiusDp > 0) Modifier.clip(shape) else Modifier)
            .background(if (isDarkCanvas) Color.Black else Color.White)
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        var tileLoaded by remember(imageUrl) { mutableStateOf(false) }
        if (!tileLoaded && !isDenseTile) {
            com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop()
        }
        AsyncImage(
            model = remember(imageUrl, alistUrl, alistToken, isAlist, targetSizePx, isDenseTile) {
                coil.request.ImageRequest.Builder(context)
                    .data(imageUrl)
                    .memoryCacheKey("tl_${targetSizePx}:$imageUrl")
                    .size(targetSizePx)
                    .allowRgb565(isDenseTile)
                    .apply {
                        if (alistToken.isNotEmpty() && isAlist && AlistService.isSameHost(alistUrl, imageUrl)) {
                            addHeader("Authorization", alistToken)
                        }
                        if (AlistService.isBaiduHost(imageUrl)) {
                            addHeader("User-Agent", "pan.baidu.com")
                        }
                    }
                    .crossfade(false)
                    .build()
            },
            contentDescription = image.name,
            contentScale = ContentScale.Crop,
            onSuccess = {
                if (!isDenseTile && !tileLoaded) {
                    tileLoaded = true
                }
            },
            onError = {
                if (candidateIndex + 1 < candidateUrls.size) {
                    candidateIndex += 1
                } else if (!isDenseTile && !tileLoaded) {
                    tileLoaded = true
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .then(if (shouldBlur) Modifier.blur(20.dp) else Modifier)
        )

        if (isHero && showAnalysis) {
            val catLabel = image.label?.category?.takeIf { it.isNotBlank() } ?: image.name.substringBeforeLast('.')
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = catLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else if (showAnalysis && !image.label?.category.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.56f)
            ) {
                Text(
                    text = image.label?.category.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        if (showFormatBadges && !isDenseTile && !isSelected) {
            val formatLabel = com.example.albumassistant.ui.components.resolveCompactFormatLabel(
                name = image.name,
                path = image.path,
                formatHint = image.format
            )
            com.example.albumassistant.ui.components.MediaFormatBadgePill(
                formatLabel = formatLabel,
                kind = mediaKind,
                compact = !isHero,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
            )
        }
        if (!isDenseTile && syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
            com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                state = syncBadge,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
            )
        }

        if (!overlayBadgeText.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
            ) {
                Text(
                    text = overlayBadgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        } else if (isFavorite && !isDenseTile) {
            Icon(
                Icons.Default.Star,
                contentDescription = null,
                tint = Color(0xFFFFB300),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .size(16.dp)
            )
        }

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            )
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (isDenseTile) 2.dp else 6.dp)
                    .size(if (isDenseTile) 14.dp else 20.dp)
            )
        }
    }
}

/**
 * 时间轴「年 / 月」快速定位跳转底部面板：
 * - 点击顶部吸顶胶囊「2026年11月 v」弹出，按年份分组展示全部月份及照片数；
 * - 点击任意月份自动展开（若曾折叠）并瞬间精准滚动至该月首行；点击年份标题可在年度视图中定位或直达该年首月。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimelineJumpPickerSheet(
    monthItems: List<com.example.albumassistant.domain.model.TimelineMonthIndexItem>,
    currentKey: String,
    isYearOverview: Boolean,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onJumpToKey: (targetKey: String, switchToMonthlyIfYear: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val groupedByYear = remember(monthItems) {
        monthItems.groupBy { it.year }.entries.sortedByDescending { it.key }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Jump to Date" else "快速跳转时间",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isEn) "${monthItems.sumOf { it.count }} items" else "共 ${monthItems.sumOf { it.count }} 项",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            groupedByYear.forEach { (year, months) ->
                val yearTotal = months.sumOf { it.count }
                val yearKey = if (year > 0) String.format(Locale.US, "%04d", year) else "0000"
                val yearTitle = when {
                    year <= 0 -> if (isEn) "Earlier" else "更早 / 未知时间"
                    isEn -> "$year"
                    else -> "${year}年"
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                if (isYearOverview) {
                                    onJumpToKey(yearKey, false)
                                } else {
                                    months.firstOrNull()?.let { onJumpToKey(it.key, false) }
                                }
                            }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = yearTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (currentKey.startsWith(yearKey)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isEn) "$yearTotal items" else "$yearTotal 张",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        months.forEach { sec ->
                            val isCurrent = currentKey == sec.key
                            val shortMonth = when {
                                sec.month <= 0 -> if (isEn) "Other" else "其他"
                                isEn -> String.format(Locale.US, "%02d", sec.month)
                                else -> "${sec.month}月"
                            }
                            Surface(
                                onClick = { onJumpToKey(sec.key, true) },
                                shape = CircleShape,
                                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = shortMonth,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${sec.count}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
