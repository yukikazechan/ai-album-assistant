package com.example.albumassistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.albumassistant.data.service.AlbumToolRegistry
import com.example.albumassistant.data.service.CropAspectPreset
import com.example.albumassistant.data.service.ImageFilterPreset
import com.example.albumassistant.data.service.PendingActionPlan
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.data.service.TaskManagerService
import com.example.albumassistant.ui.i18n.LocalAppStrings
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import kotlin.math.roundToInt

/**
 * AI 确认卡「详情与微调」面板：
 * 让用户在执行任何 AI 生成的写操作/批量转换/归档计划前，可逐项查看完整参数、
 * 取消勾选个别文件、自由微调画质/格式/长边/替换开关/分类/标签/归档路径，再决定保存或直接执行。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingActionPlanDetailSheet(
    plan: PendingActionPlan,
    onDismiss: () -> Unit,
    onSaveTweaks: (PendingActionPlan) -> Unit,
    onConfirmAndExecute: (PendingActionPlan) -> Unit
) {
    val isEn = LocalAppStrings.current.isEnglish
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    @Suppress("DEPRECATION")
    val initialArgs = remember(plan.id, plan.argumentsJson) {
        runCatching {
            JsonParser().parse(plan.argumentsJson).takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull() ?: JsonObject()
    }

    fun JsonObject.str(k: String, def: String = ""): String =
        get(k)?.takeIf { it.isJsonPrimitive }?.asString ?: def

    fun JsonObject.intVal(k: String, def: Int): Int =
        runCatching { get(k)?.takeIf { it.isJsonPrimitive }?.asInt }.getOrNull() ?: def

    fun JsonObject.boolVal(k: String, def: Boolean): Boolean =
        runCatching { get(k)?.takeIf { it.isJsonPrimitive }?.asBoolean }.getOrNull() ?: def

    fun JsonObject.strList(k: String): List<String> {
        val el = get(k) ?: return emptyList()
        return when {
            el.isJsonArray -> el.asJsonArray.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim() }.filter { it.isNotEmpty() }
            el.isJsonPrimitive -> el.asString.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }

    // 通用微调状态（按 toolName 启用对应控件）
    var targetFormat by remember(plan.id) {
        mutableStateOf(
            TargetImageFormat.fromString(initialArgs.str("target_format"))
                ?: if (plan.toolName == AlbumToolRegistry.TOOL_EDIT_IMAGE_TRANSFORM) TargetImageFormat.KEEP_ORIGINAL
                else TargetImageFormat.JXL
        )
    }
    var quality by remember(plan.id) { mutableFloatStateOf(initialArgs.intVal("quality", targetFormat.defaultQuality).toFloat()) }
    var maxSide by remember(plan.id) { mutableIntStateOf(initialArgs.intVal("max_side", 0)) }
    var replaceOriginal by remember(plan.id) { mutableStateOf(initialArgs.boolVal("replace_original", false)) }
    var recursive by remember(plan.id) { mutableStateOf(initialArgs.boolVal("recursive", true)) }
    var skipIfNotSmaller by remember(plan.id) { mutableStateOf(initialArgs.boolVal("skip_if_not_smaller", true)) }

    // 单图编辑参数
    var rotateDegrees by remember(plan.id) { mutableIntStateOf(initialArgs.intVal("rotate_degrees", 0)) }
    var flipH by remember(plan.id) { mutableStateOf(initialArgs.boolVal("flip_horizontal", false)) }
    var cropAspect by remember(plan.id) { mutableStateOf(CropAspectPreset.fromKey(initialArgs.str("crop_aspect"))) }
    var filterPreset by remember(plan.id) { mutableStateOf(ImageFilterPreset.fromKey(initialArgs.str("filter_preset"))) }

    // 打标任务参数
    val allInitialFolders = remember(plan.id) { initialArgs.strList("folder_paths") }
    var selectedFolders by remember(plan.id) { mutableStateOf(allInitialFolders.toSet()) }
    var skipProcessed by remember(plan.id) { mutableStateOf(initialArgs.boolVal("skip_processed", true)) }

    // 批量改标签参数
    var newCategory by remember(plan.id) { mutableStateOf(initialArgs.str("new_category")) }
    var newSubcategory by remember(plan.id) { mutableStateOf(initialArgs.str("new_subcategory")) }
    var addTagsText by remember(plan.id) { mutableStateOf(initialArgs.strList("add_tags").joinToString(", ")) }
    var removeTagsText by remember(plan.id) { mutableStateOf(initialArgs.strList("remove_tags").joinToString(", ")) }

    // 归档整理参数
    var targetRootDir by remember(plan.id) { mutableStateOf(initialArgs.str("target_root_dir", "AI相册整理")) }
    var moveMode by remember(plan.id) { mutableStateOf(initialArgs.str("move_mode", "copy")) }
    var subcategoryDepth by remember(plan.id) { mutableIntStateOf(initialArgs.intVal("subcategory_depth", 1).coerceIn(1, 3)) }

    // 标签语言治理参数
    var tagTransformMode by remember(plan.id) { mutableStateOf(initialArgs.str("target_mode", TaskManagerService.TAG_TRANSFORM_ZH)) }
    var filterNoiseTags by remember(plan.id) { mutableStateOf(initialArgs.boolVal("filter_noise_tags", true)) }

    // 预览文件剔除清单（取消勾选个别文件时记录到 excluded_paths）
    val initialExcluded = remember(plan.id) { initialArgs.strList("excluded_paths").toSet() }
    var excludedPaths by remember(plan.id) { mutableStateOf(initialExcluded) }

    fun buildEditedPlan(): PendingActionPlan {
        val next = initialArgs.deepCopy()
        if (excludedPaths.isNotEmpty()) {
            val arr = JsonArray()
            excludedPaths.forEach { arr.add(it) }
            next.add("excluded_paths", arr)
        } else {
            next.remove("excluded_paths")
        }

        val updatedSummary = when (plan.toolName) {
            AlbumToolRegistry.TOOL_CONVERT_FOLDER_IMAGES -> {
                next.addProperty("target_format", if (targetFormat == TargetImageFormat.KEEP_ORIGINAL) "keep" else targetFormat.ext)
                next.addProperty("quality", quality.roundToInt())
                next.addProperty("max_side", maxSide)
                next.addProperty("replace_original", replaceOriginal)
                next.addProperty("recursive", recursive)
                next.addProperty("skip_if_not_smaller", skipIfNotSmaller)
                val modeStr = if (replaceOriginal) (if (isEn) "Replace originals" else "替换原图") else (if (isEn) "Save copies" else "另存副本")
                val sizeStr = if (maxSide > 0) " · ${maxSide}px" else ""
                val shrinkStr = if (skipIfNotSmaller) (if (isEn) " · Skip if larger" else " · 未瘦身跳过") else ""
                val exclStr = if (excludedPaths.isNotEmpty()) (if (isEn) " · Excluded ${excludedPaths.size}" else " · 已排除 ${excludedPaths.size} 张") else ""
                "${targetFormat.shortLabel} Q${quality.roundToInt()}$sizeStr · $modeStr$shrinkStr$exclStr"
            }

            AlbumToolRegistry.TOOL_EDIT_IMAGE_TRANSFORM -> {
                next.addProperty("target_format", if (targetFormat == TargetImageFormat.KEEP_ORIGINAL) "keep" else targetFormat.ext)
                next.addProperty("quality", quality.roundToInt())
                next.addProperty("rotate_degrees", rotateDegrees)
                next.addProperty("flip_horizontal", flipH)
                next.addProperty("crop_aspect", cropAspect.key)
                next.addProperty("filter_preset", filterPreset.key)
                next.addProperty("max_side", maxSide)
                next.addProperty("replace_original", replaceOriginal)
                buildList {
                    add(if (targetFormat == TargetImageFormat.KEEP_ORIGINAL) (if (isEn) "Keep Format" else "保持原格式") else "${targetFormat.shortLabel} Q${quality.roundToInt()}")
                    if (rotateDegrees % 360 != 0) add("${rotateDegrees}°")
                    if (flipH) add(if (isEn) "Flip H" else "水平翻转")
                    if (cropAspect != CropAspectPreset.ORIGINAL) add(cropAspect.label)
                    if (filterPreset != ImageFilterPreset.NONE) add(filterPreset.label)
                    if (maxSide > 0) add("${maxSide}px")
                    add(if (replaceOriginal) (if (isEn) "Replace" else "替换原图") else (if (isEn) "Copy" else "另存副本"))
                }.joinToString(" · ")
            }

            AlbumToolRegistry.TOOL_START_TAGGING -> {
                val arr = JsonArray()
                selectedFolders.forEach { arr.add(it) }
                next.add("folder_paths", arr)
                next.addProperty("skip_processed", skipProcessed)
                if (isEn) "${selectedFolders.size} folders · ${if (skipProcessed) "Skip tagged" else "Retag all"}"
                else "共 ${selectedFolders.size} 个目录 · ${if (skipProcessed) "跳过已打标" else "全量重识"}"
            }

            AlbumToolRegistry.TOOL_BATCH_EDIT_LABELS -> {
                if (newCategory.isNotBlank()) next.addProperty("new_category", newCategory.trim()) else next.remove("new_category")
                if (newSubcategory.isNotBlank()) next.addProperty("new_subcategory", newSubcategory.trim()) else next.remove("new_subcategory")
                val addList = addTagsText.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }
                val remList = removeTagsText.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }
                next.add("add_tags", JsonArray().apply { addList.forEach { add(it) } })
                next.add("remove_tags", JsonArray().apply { remList.forEach { add(it) } })
                buildList {
                    if (newCategory.isNotBlank()) add("分类→$newCategory")
                    if (newSubcategory.isNotBlank()) add("细分→$newSubcategory")
                    if (addList.isNotEmpty()) add("+标签:${addList.joinToString("/")}")
                    if (remList.isNotEmpty()) add("-标签:${remList.joinToString("/")}")
                    if (excludedPaths.isNotEmpty()) add("已排除 ${excludedPaths.size} 张")
                }.joinToString(" · ").ifBlank { plan.summary }
            }

            AlbumToolRegistry.TOOL_PLAN_ORGANIZE -> {
                next.addProperty("target_root_dir", targetRootDir.trim().ifBlank { "AI相册整理" })
                next.addProperty("move_mode", moveMode)
                next.addProperty("subcategory_depth", subcategoryDepth)
                val modeStr = if (moveMode == "move") (if (isEn) "Move" else "移动") else (if (isEn) "Copy" else "复制")
                val exclStr = if (excludedPaths.isNotEmpty()) (if (isEn) " · Excluded ${excludedPaths.size}" else " · 已排除 ${excludedPaths.size} 张") else ""
                "$modeStr → ${targetRootDir.trim().ifBlank { "AI相册整理" }} · ${subcategoryDepth}级目录$exclStr"
            }

            AlbumToolRegistry.TOOL_TRANSFORM_TAGS -> {
                next.addProperty("target_mode", tagTransformMode)
                next.addProperty("filter_noise_tags", filterNoiseTags)
                val label = when (tagTransformMode) {
                    TaskManagerService.TAG_TRANSFORM_BILINGUAL -> if (isEn) "Bilingual Tags" else "中英双语标签"
                    TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN -> if (isEn) "Restore Original Tags" else "还原原始标签"
                    else -> if (isEn) "Translate to Chinese" else "全库标签中文化"
                }
                "$label · ${if (filterNoiseTags) (if (isEn) "Filter noise" else "过滤水标签") else (if (isEn) "Keep all tags" else "保留全部标签")}"
            }

            else -> plan.summary
        }

        val updatedCount = if (plan.toolName == AlbumToolRegistry.TOOL_START_TAGGING) {
            selectedFolders.size
        } else {
            (plan.affectedCount - excludedPaths.size).coerceAtLeast(0)
        }
        return plan.copy(
            summary = updatedSummary,
            affectedCount = updatedCount,
            argumentsJson = next.toString()
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEn) "Plan Details & Adjustments" else "执行计划详情与细节微调",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (plan.previewLines.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (isEn) "Plan Overview" else "原始计划明细",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        plan.previewLines.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 按工具类型渲染自由微调表单
            when (plan.toolName) {
                AlbumToolRegistry.TOOL_CONVERT_FOLDER_IMAGES -> {
                    Text(if (isEn) "Target Format" else "目标格式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FormatChipRow(
                        formats = listOf(
                            TargetImageFormat.JXL,
                            TargetImageFormat.AVIF,
                            TargetImageFormat.WEBP,
                            TargetImageFormat.JPEG,
                            TargetImageFormat.HEIC,
                            TargetImageFormat.GIF
                        ),
                        selected = targetFormat,
                        onSelect = {
                            targetFormat = it
                            quality = it.defaultQuality.toFloat()
                        }
                    )
                    if (targetFormat != TargetImageFormat.GIF) {
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (isEn) "Quality" else "压缩画质", style = MaterialTheme.typography.bodyMedium)
                                Text("Q${quality.roundToInt()}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                            Slider(value = quality, onValueChange = { quality = it }, valueRange = 55f..95f)
                        }
                    }
                    MaxSideChipRow(maxSide = maxSide, isEn = isEn, onSelect = { maxSide = it })
                    SwitchRow(
                        title = if (isEn) "Include subfolders" else "包含子文件夹",
                        checked = recursive,
                        onCheckedChange = { recursive = it }
                    )
                    SwitchRow(
                        title = if (isEn) "Skip if not smaller" else "仅在体积变小时保存（防越转越大）",
                        checked = skipIfNotSmaller,
                        onCheckedChange = { skipIfNotSmaller = it }
                    )
                    SwitchRow(
                        title = if (isEn) "Replace originals (keep AI tags)" else "替换原图释放空间（保留 AI 标签）",
                        checked = replaceOriginal,
                        onCheckedChange = { replaceOriginal = it }
                    )
                }

                AlbumToolRegistry.TOOL_EDIT_IMAGE_TRANSFORM -> {
                    Text(if (isEn) "Output Format (Keep Original supported)" else "输出格式（默认可保持原格式）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FormatChipRow(
                        formats = TargetImageFormat.entries,
                        selected = targetFormat,
                        onSelect = {
                            targetFormat = it
                            if (it != TargetImageFormat.KEEP_ORIGINAL) quality = it.defaultQuality.toFloat()
                        }
                    )
                    if (targetFormat != TargetImageFormat.PNG && targetFormat != TargetImageFormat.GIF) {
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (isEn) "Quality" else "导出画质", style = MaterialTheme.typography.bodyMedium)
                                Text("Q${quality.roundToInt()}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                            Slider(value = quality, onValueChange = { quality = it }, valueRange = 50f..100f)
                        }
                    }
                    Text(if (isEn) "Rotate & Flip" else "旋转与翻转", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 90, 180, 270).forEach { deg ->
                            PlanOptionChip("${deg}°", rotateDegrees == deg) { rotateDegrees = deg }
                        }
                        PlanOptionChip(if (isEn) "Flip H" else "水平翻转", flipH) { flipH = !flipH }
                    }
                    Text(if (isEn) "Crop Aspect" else "裁剪比例", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CropAspectPreset.entries.forEach { preset ->
                            PlanOptionChip(preset.label, cropAspect == preset) { cropAspect = preset }
                        }
                    }
                    Text(if (isEn) "Filter Preset" else "滤镜预设", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImageFilterPreset.entries.forEach { preset ->
                            PlanOptionChip(preset.label, filterPreset == preset) { filterPreset = preset }
                        }
                    }
                    MaxSideChipRow(maxSide = maxSide, isEn = isEn, onSelect = { maxSide = it })
                    SwitchRow(
                        title = if (isEn) "Replace original image" else "保存后替换原图",
                        checked = replaceOriginal,
                        onCheckedChange = { replaceOriginal = it }
                    )
                }

                AlbumToolRegistry.TOOL_START_TAGGING -> {
                    SwitchRow(
                        title = if (isEn) "Skip already tagged images" else "跳过已打标图片（增量识别）",
                        checked = skipProcessed,
                        onCheckedChange = { skipProcessed = it }
                    )
                    if (allInitialFolders.isNotEmpty()) {
                        Text(
                            text = if (isEn) "Target Folders (${selectedFolders.size}/${allInitialFolders.size})" else "勾选要打标的目录（${selectedFolders.size}/${allInitialFolders.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        allInitialFolders.forEach { folder ->
                            val checked = folder in selectedFolders
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedFolders = if (checked) selectedFolders - folder else selectedFolders + folder
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    selectedFolders = if (it) selectedFolders + folder else selectedFolders - folder
                                })
                                Text(
                                    text = folder,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                AlbumToolRegistry.TOOL_BATCH_EDIT_LABELS -> {
                    OutlinedTextField(
                        value = newCategory,
                        onValueChange = { newCategory = it },
                        label = { Text(if (isEn) "New Category (blank = unchanged)" else "修改主分类（留空保持不变）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newSubcategory,
                        onValueChange = { newSubcategory = it },
                        label = { Text(if (isEn) "New Subcategory (blank = unchanged)" else "修改细分目录（留空保持不变）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = addTagsText,
                        onValueChange = { addTagsText = it },
                        label = { Text(if (isEn) "Add Tags (comma separated)" else "追加标签（逗号分隔）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = removeTagsText,
                        onValueChange = { removeTagsText = it },
                        label = { Text(if (isEn) "Remove Tags (comma separated)" else "移除标签（逗号分隔）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                AlbumToolRegistry.TOOL_PLAN_ORGANIZE -> {
                    OutlinedTextField(
                        value = targetRootDir,
                        onValueChange = { targetRootDir = it },
                        label = { Text(if (isEn) "Target Root Folder" else "归档目标根目录") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(if (isEn) "File Operation Mode" else "文件写入方式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlanOptionChip(if (isEn) "Safe Copy" else "安全复制", moveMode == "copy") { moveMode = "copy" }
                        PlanOptionChip(if (isEn) "Move Files" else "直接移动", moveMode == "move") { moveMode = "move" }
                    }
                    Text(if (isEn) "Subcategory Depth" else "子目录层级深度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3).forEach { d ->
                            PlanOptionChip(if (isEn) "Depth $d" else "${d}级目录", subcategoryDepth == d) { subcategoryDepth = d }
                        }
                    }
                }

                AlbumToolRegistry.TOOL_TRANSFORM_TAGS -> {
                    Text(if (isEn) "Tag Language Target" else "标签转换模式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlanOptionChip(if (isEn) "Chinese" else "全库中文化", tagTransformMode == TaskManagerService.TAG_TRANSFORM_ZH) {
                            tagTransformMode = TaskManagerService.TAG_TRANSFORM_ZH
                        }
                        PlanOptionChip(if (isEn) "Bilingual" else "中英双语", tagTransformMode == TaskManagerService.TAG_TRANSFORM_BILINGUAL) {
                            tagTransformMode = TaskManagerService.TAG_TRANSFORM_BILINGUAL
                        }
                        PlanOptionChip(if (isEn) "Restore" else "还原原标签", tagTransformMode == TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN) {
                            tagTransformMode = TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN
                        }
                    }
                    SwitchRow(
                        title = if (isEn) "Filter noise tags" else "过滤宽泛水标签",
                        checked = filterNoiseTags,
                        onCheckedChange = { filterNoiseTags = it }
                    )
                }
            }

            // 预览文件逐项勾选/排除
            if (plan.previewImagePaths.isNotEmpty() && plan.toolName != AlbumToolRegistry.TOOL_EDIT_IMAGE_TRANSFORM) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text(
                    text = if (isEn) "Sample Affected Files (uncheck to exclude)" else "涉及文件预览（可取消勾选排除个别文件）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    plan.previewImagePaths.forEach { path ->
                        val included = path !in excludedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable {
                                    excludedPaths = if (included) excludedPaths + path else excludedPaths - path
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = included,
                                onCheckedChange = { checked ->
                                    excludedPaths = if (checked) excludedPaths - path else excludedPaths + path
                                }
                            )
                            val modelData: Any = if (path.startsWith("/")) File(path) else path
                            AsyncImage(
                                model = modelData,
                                contentDescription = path.substringAfterLast('/'),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = path.substringAfterLast('/'),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = path.substringBeforeLast('/', ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            val canExecute = plan.toolName != AlbumToolRegistry.TOOL_START_TAGGING || selectedFolders.isNotEmpty()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onSaveTweaks(buildEditedPlan()) },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = CircleShape
                ) {
                    Text(if (isEn) "Save Tweaks" else "保存微调", maxLines = 1)
                }
                Button(
                    onClick = { onConfirmAndExecute(buildEditedPlan()) },
                    enabled = canExecute,
                    modifier = Modifier.weight(1.35f).height(46.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isEn) "Apply & Run" else "确认并执行", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FormatChipRow(
    formats: List<TargetImageFormat>,
    selected: TargetImageFormat,
    onSelect: (TargetImageFormat) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        formats.forEach { fmt ->
            PlanOptionChip(fmt.shortLabel, selected == fmt) { onSelect(fmt) }
        }
    }
}

@Composable
private fun MaxSideChipRow(
    maxSide: Int,
    isEn: Boolean,
    onSelect: (Int) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            0 to (if (isEn) "Original" else "原尺寸"),
            2560 to "2560px",
            1920 to "1920px",
            1280 to "1280px"
        ).forEach { (px, label) ->
            PlanOptionChip(label, maxSide == px) { onSelect(px) }
        }
    }
}

@Composable
private fun PlanOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
