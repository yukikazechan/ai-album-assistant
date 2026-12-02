package com.example.albumassistant.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.albumassistant.data.service.ConversionSizeEstimate
import com.example.albumassistant.data.service.ImageMarkupOp
import com.example.albumassistant.data.service.ImageTransformService
import com.example.albumassistant.data.service.MarkupPoint
import com.example.albumassistant.data.service.MarkupTool
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

val MARKUP_COLOR_PALETTE: List<Int> = listOf(
    0xFFFF3B30.toInt(), // 红
    0xFFFF9500.toInt(), // 橙
    0xFFFFCC00.toInt(), // 黄
    0xFF34C759.toInt(), // 绿
    0xFF007AFF.toInt(), // 蓝
    0xFFAF52DE.toInt(), // 紫
    0xFFFFFFFF.toInt(), // 白
    0xFF111827.toInt()  // 黑
)

/**
 * 转换前实时预计体积卡片（单图与批量转换共用）。
 */
@Composable
fun ConversionSizeEstimateCard(
    estimate: ConversionSizeEstimate,
    isEn: Boolean,
    isBatch: Boolean = false,
    statusHint: String? = null,
    modifier: Modifier = Modifier
) {
    if (estimate.beforeBytes <= 0L || estimate.estimatedBytes <= 0L) return
    val isSmaller = estimate.savedBytes >= 0L
    val accent = if (isSmaller) Color(0xFF10B981) else Color(0xFFF59E0B)
    val absPct = kotlin.math.abs(estimate.savedPercent).roundToInt()
    val beforeStr = ImageTransformService.formatBytesShort(estimate.beforeBytes)
    val estStr = ImageTransformService.formatBytesShort(estimate.estimatedBytes)
    val deltaStr = if (isSmaller) {
        if (isEn) "Save ~${ImageTransformService.formatBytesShort(estimate.savedBytes)} ($absPct%)"
        else "预计省约 ${ImageTransformService.formatBytesShort(estimate.savedBytes)}（$absPct%）"
    } else {
        if (isEn) "+${ImageTransformService.formatBytesShort(-estimate.savedBytes)} (+$absPct%)"
        else "预计增大 ${ImageTransformService.formatBytesShort(-estimate.savedBytes)}（+$absPct%）"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val baseTitle = if (isBatch) {
                if (isEn) "Estimated Batch Output (${estimate.itemCount} items)"
                else "预计批量输出（${estimate.itemCount} 项）"
            } else {
                if (isEn) "Estimated Output Size" else "转换前体积预估"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = baseTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                )
                if (!statusHint.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = statusHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$beforeStr → ~$estStr",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = deltaStr,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * 交互式涂鸦 / 荧光笔 / 箭头 / 方框 / 文字 / 马赛克预览画布（归一化坐标，确保预览与 4K 导出严丝合缝）。
 */
@Composable
fun InteractiveMarkupPreviewStage(
    bitmap: Bitmap,
    activeTool: MarkupTool,
    activeColorArgb: Int,
    strokeFraction: Float,
    textScale: Float,
    textHasBackground: Boolean,
    isEn: Boolean,
    onCommitMarkup: (ImageMarkupOp) -> Unit,
    modifier: Modifier = Modifier
) {
    val livePoints = remember { mutableStateListOf<MarkupPoint>() }
    var pendingTextAnchor by remember { mutableStateOf<MarkupPoint?>(null) }
    var textDraft by remember { mutableStateOf("") }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val bmpW = bitmap.width.coerceAtLeast(1).toFloat()
        val bmpH = bitmap.height.coerceAtLeast(1).toFloat()
        val scale = minOf(boxW / bmpW, boxH / bmpH)
        val drawW = bmpW * scale
        val drawH = bmpH * scale
        val offsetX = (boxW - drawW) * 0.5f
        val offsetY = (boxH - drawH) * 0.5f

        fun toNorm(pos: Offset): MarkupPoint {
            val nx = ((pos.x - offsetX) / drawW).coerceIn(0f, 1f)
            val ny = ((pos.y - offsetY) / drawH).coerceIn(0f, 1f)
            return MarkupPoint(nx, ny)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(activeTool, activeColorArgb, strokeFraction, textScale, textHasBackground, drawW, drawH) {
                    if (activeTool == MarkupTool.TEXT) {
                        detectTapGestures { offset ->
                            pendingTextAnchor = toNorm(offset)
                            textDraft = ""
                        }
                    } else {
                        detectDragGestures(
                            onDragStart = { start ->
                                livePoints.clear()
                                livePoints.add(toNorm(start))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val pt = toNorm(change.position)
                                if (activeTool == MarkupTool.ARROW || activeTool == MarkupTool.RECT) {
                                    if (livePoints.size <= 1) livePoints.add(pt)
                                    else livePoints[livePoints.lastIndex] = pt
                                } else {
                                    val last = livePoints.lastOrNull()
                                    if (last == null || hypot((pt.x - last.x).toDouble(), (pt.y - last.y).toDouble()) > 0.004) {
                                        livePoints.add(pt)
                                    }
                                }
                            },
                            onDragEnd = {
                                if (livePoints.isNotEmpty()) {
                                    onCommitMarkup(
                                        ImageMarkupOp(
                                            tool = activeTool,
                                            points = livePoints.toList(),
                                            colorArgb = activeColorArgb,
                                            strokeFraction = strokeFraction
                                        )
                                    )
                                }
                                livePoints.clear()
                            },
                            onDragCancel = {
                                livePoints.clear()
                            }
                        )
                    }
                }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )

            // 实时笔触预览层（松手后由 ImageTransformService 合成真实高精像素与马赛克）
            if (livePoints.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val minSide = minOf(drawW, drawH)
                    val strokePx = (minSide * strokeFraction.coerceIn(0.004f, 0.08f)).coerceAtLeast(3f)
                    val color = Color(activeColorArgb)
                    fun toCanvas(p: MarkupPoint) = Offset(offsetX + p.x * drawW, offsetY + p.y * drawH)

                    when (activeTool) {
                        MarkupTool.PEN, MarkupTool.HIGHLIGHTER, MarkupTool.MOSAIC -> {
                            val drawColor = when (activeTool) {
                                MarkupTool.HIGHLIGHTER -> color.copy(alpha = 0.45f)
                                MarkupTool.MOSAIC -> Color(0xCC94A3B8)
                                else -> color
                            }
                            val width = when (activeTool) {
                                MarkupTool.HIGHLIGHTER -> strokePx * 2.2f
                                MarkupTool.MOSAIC -> strokePx * 2.4f
                                else -> strokePx
                            }
                            if (livePoints.size == 1) {
                                drawCircle(color = drawColor, radius = width * 0.5f, center = toCanvas(livePoints[0]))
                            } else {
                                val path = Path().apply {
                                    val f = toCanvas(livePoints.first())
                                    moveTo(f.x, f.y)
                                    for (i in 1 until livePoints.size) {
                                        val c = toCanvas(livePoints[i])
                                        lineTo(c.x, c.y)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = drawColor,
                                    style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                        MarkupTool.RECT -> {
                            if (livePoints.size >= 2) {
                                val a = toCanvas(livePoints.first())
                                val b = toCanvas(livePoints.last())
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                                    size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)),
                                    cornerRadius = CornerRadius(strokePx * 1.4f, strokePx * 1.4f),
                                    style = Stroke(width = strokePx)
                                )
                            }
                        }
                        MarkupTool.ARROW -> {
                            if (livePoints.size >= 2) {
                                val a = toCanvas(livePoints.first())
                                val b = toCanvas(livePoints.last())
                                val dx = b.x - a.x
                                val dy = b.y - a.y
                                val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                                if (len > 4f) {
                                    val angle = atan2(dy.toDouble(), dx.toDouble())
                                    val headLen = (strokePx * 4.0f).coerceAtMost(len * 0.45f)
                                    val headAngle = Math.toRadians(28.0)
                                    drawLine(color = color, start = a, end = b, strokeWidth = strokePx, cap = StrokeCap.Round)
                                    val p1 = Offset(
                                        b.x - (headLen * cos(angle - headAngle)).toFloat(),
                                        b.y - (headLen * sin(angle - headAngle)).toFloat()
                                    )
                                    val p2 = Offset(
                                        b.x - (headLen * cos(angle + headAngle)).toFloat(),
                                        b.y - (headLen * sin(angle + headAngle)).toFloat()
                                    )
                                    val head = Path().apply {
                                        moveTo(b.x, b.y)
                                        lineTo(p1.x, p1.y)
                                        lineTo(p2.x, p2.y)
                                        close()
                                    }
                                    drawPath(head, color = color)
                                }
                            }
                        }
                        MarkupTool.TEXT -> Unit
                    }
                }
            }
        }
    }

    // 文字标注输入对话框（点击画布任意位置即在该点落字）
    val anchor = pendingTextAnchor
    if (anchor != null) {
        AlertDialog(
            onDismissRequest = { pendingTextAnchor = null },
            title = { Text(if (isEn) "Add Text Label" else "添加文字标注") },
            text = {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    placeholder = { Text(if (isEn) "Enter text..." else "输入要标注的文字...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = textDraft.trim()
                        if (clean.isNotEmpty()) {
                            onCommitMarkup(
                                ImageMarkupOp(
                                    tool = MarkupTool.TEXT,
                                    points = listOf(anchor),
                                    colorArgb = activeColorArgb,
                                    text = clean,
                                    textScale = textScale,
                                    textHasBackground = textHasBackground
                                )
                            )
                        }
                        pendingTextAnchor = null
                    }
                ) {
                    Text(if (isEn) "Place" else "放置")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextAnchor = null }) {
                    Text(if (isEn) "Cancel" else "取消")
                }
            }
        )
    }
}

/**
 * 涂鸦 / 文字 / 马赛克工具栏控件（内嵌面板与全屏画布共用）。
 */
@Composable
fun MarkupToolControlsPanel(
    activeTool: MarkupTool,
    onSelectTool: (MarkupTool) -> Unit,
    activeColorArgb: Int,
    onSelectColor: (Int) -> Unit,
    strokeFraction: Float,
    onStrokeFractionChange: (Float) -> Unit,
    textScale: Float,
    onTextScaleChange: (Float) -> Unit,
    textHasBackground: Boolean,
    onTextHasBackgroundChange: (Boolean) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    hasAnyMarkup: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAll: () -> Unit,
    onOpenFullscreen: (() -> Unit)? = null,
    isEn: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 顶部操作条：撤销 / 重做 / 清空 / 全屏画布
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when (activeTool) {
                    MarkupTool.TEXT -> if (isEn) "Tap image to place text" else "轻点画面放置文字"
                    MarkupTool.MOSAIC -> if (isEn) "Drag to apply mosaic" else "涂抹实时打马赛克"
                    else -> if (isEn) "Drag preview to draw" else "上方画布直接绘制"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = if (isEn) "Undo" else "撤销", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = if (isEn) "Redo" else "重做", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onClearAll, enabled = hasAnyMarkup, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = if (isEn) "Clear" else "清空", modifier = Modifier.size(18.dp))
                }
                if (onOpenFullscreen != null) {
                    Surface(
                        onClick = onOpenFullscreen,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.Fullscreen, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                            Text(
                                text = if (isEn) "Full" else "全屏",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 6 项进阶修图工具
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                Triple(MarkupTool.PEN, Icons.Default.Edit, if (isEn) "Pen" else "画笔"),
                Triple(MarkupTool.HIGHLIGHTER, Icons.Default.Brush, if (isEn) "Glow" else "荧光"),
                Triple(MarkupTool.ARROW, Icons.Default.NorthEast, if (isEn) "Arrow" else "箭头"),
                Triple(MarkupTool.RECT, Icons.Default.CropSquare, if (isEn) "Box" else "方框"),
                Triple(MarkupTool.TEXT, Icons.Default.TextFields, if (isEn) "Text" else "文字"),
                Triple(MarkupTool.MOSAIC, Icons.Default.GridOn, if (isEn) "Mosaic" else "马赛克")
            ).forEach { (tool, icon, label) ->
                val sel = activeTool == tool
                Surface(
                    onClick = { onSelectTool(tool) },
                    shape = CircleShape,
                    color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 颜色盘（马赛克工具无需颜色盘）
        if (activeTool != MarkupTool.MOSAIC) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MARKUP_COLOR_PALETTE.forEach { argb ->
                    val sel = activeColorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(if (sel) 28.dp else 24.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (sel) 2.5.dp else 1.dp,
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                            .clickable { onSelectColor(argb) }
                    )
                }
            }
        }

        // 粗细 / 字号调节
        if (activeTool == MarkupTool.TEXT) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (isEn) "Font Size" else "字号大小", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${(textScale * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                Slider(value = textScale, onValueChange = onTextScaleChange, valueRange = 0.65f..2.0f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (isEn) "Text Background Pill" else "文字高亮底框（防背景干扰）", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = textHasBackground, onCheckedChange = onTextHasBackgroundChange)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        if (activeTool == MarkupTool.MOSAIC) (if (isEn) "Mosaic Brush Size" else "马赛克画笔粗细")
                        else (if (isEn) "Stroke Width" else "笔触粗细"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${(strokeFraction * 1000f).roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(value = strokeFraction, onValueChange = onStrokeFractionChange, valueRange = 0.005f..0.045f)
            }
        }
    }
}

/**
 * 全屏大画布涂鸦 / 文字 / 马赛克工作台（大幅提升手指精细涂抹与打码体验）。
 */
@Composable
fun FullscreenMarkupEditorDialog(
    bitmap: Bitmap,
    activeTool: MarkupTool,
    onSelectTool: (MarkupTool) -> Unit,
    activeColorArgb: Int,
    onSelectColor: (Int) -> Unit,
    strokeFraction: Float,
    onStrokeFractionChange: (Float) -> Unit,
    textScale: Float,
    onTextScaleChange: (Float) -> Unit,
    textHasBackground: Boolean,
    onTextHasBackgroundChange: (Boolean) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    hasAnyMarkup: Boolean,
    onCommitMarkup: (ImageMarkupOp) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    isEn: Boolean
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0D14))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Markup & Mosaic Canvas" else "全屏涂鸦 / 文字 / 马赛克",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = if (isEn) "Done" else "完成",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            ) {
                InteractiveMarkupPreviewStage(
                    bitmap = bitmap,
                    activeTool = activeTool,
                    activeColorArgb = activeColorArgb,
                    strokeFraction = strokeFraction,
                    textScale = textScale,
                    textHasBackground = textHasBackground,
                    isEn = isEn,
                    onCommitMarkup = onCommitMarkup
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    MarkupToolControlsPanel(
                        activeTool = activeTool,
                        onSelectTool = onSelectTool,
                        activeColorArgb = activeColorArgb,
                        onSelectColor = onSelectColor,
                        strokeFraction = strokeFraction,
                        onStrokeFractionChange = onStrokeFractionChange,
                        textScale = textScale,
                        onTextScaleChange = onTextScaleChange,
                        textHasBackground = textHasBackground,
                        onTextHasBackgroundChange = onTextHasBackgroundChange,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        hasAnyMarkup = hasAnyMarkup,
                        onUndo = onUndo,
                        onRedo = onRedo,
                        onClearAll = onClearAll,
                        onOpenFullscreen = null,
                        isEn = isEn
                    )
                }
            }
        }
    }
}
