package com.example.albumassistant.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.albumassistant.BuildConfig
import com.example.albumassistant.ui.i18n.LocalAppStrings
import kotlinx.coroutines.launch

/**
 * 交互式上手教程的实操跳转动作
 */
enum class GuideAction {
    REQUEST_STORAGE_PERMISSION,
    OPEN_SETTINGS_SOURCE,
    OPEN_SETTINGS_AI_CLOUD,
    OPEN_SETTINGS_AI_TWO_STAGE,
    OPEN_SETTINGS_MODEL_STORE,
    OPEN_GALLERY_TO_TAG,
    OPEN_TASKS_TAB,
    OPEN_ASSISTANT,
    OPEN_SETTINGS_STORAGE
}

/**
 * 当前设备与配置的真实就绪状态快照，用于驱动教程步骤勾选项与精准引导。
 */
data class GuideStatusSnapshot(
    val hasStoragePermission: Boolean = true,
    val alistConfigured: Boolean = false,
    val aiReady: Boolean = false,
    val aiStatusSummary: String = "待配置 AI 模型",
    val labeledImageCount: Int = 0,
    val storageSummary: String? = null
) {
    val step1Ready: Boolean get() = hasStoragePermission || alistConfigured
    val step2Ready: Boolean get() = aiReady
    val step3Ready: Boolean get() = labeledImageCount > 0
    val completedCount: Int get() = listOf(step1Ready, step2Ready, step3Ready).count { it }
}

private val ReadyEmerald = Color(0xFF1E8E3E)

/**
 * 极简规范的 Material 3 四步上手引导弹窗：
 * - 统一留白、层级与分割线规范，告别多卡片嵌套拼凑感
 * - 实时映射存储授权 / AI 模型 / 打标进度，每步一键直达实操页面
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UsageGuideDialog(
    status: GuideStatusSnapshot = GuideStatusSnapshot(),
    onAction: (GuideAction) -> Unit = {},
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val stepLabels = remember(strings) {
        listOf(strings.guideStep1, strings.guideStep2, strings.guideStep3, strings.guideStep4)
    }
    val readyFlags = listOf(status.step1Ready, status.step2Ready, status.step3Ready, false)
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { stepLabels.size })
    val selectedStep = pagerState.currentPage
    val scope = rememberCoroutineScope()
    val dialogHeight = (LocalConfiguration.current.screenHeightDp * 0.78f).dp.coerceIn(460.dp, 580.dp)

    val triggerAction: (GuideAction) -> Unit = { action ->
        onDismiss()
        onAction(action)
    }
    val jumpToStep: (Int) -> Unit = { target ->
        scope.launch {
            pagerState.animateScrollToPage(target.coerceIn(0, stepLabels.lastIndex))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .height(dialogHeight),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. 干净克制的顶栏（固定高度容器，彻底消除切页触发 WindowManager 重排卡顿）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 14.dp, top = 18.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.guideTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = strings.guideSubtitleFmt(status.completedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 2. 统一单槽分段步骤条（4 段等宽，无多重嵌套框）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))
                        .padding(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        stepLabels.forEachIndexed { index, label ->
                            val selected = selectedStep == index
                            val done = readyFlags[index]
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.surface else Color.Transparent
                                    )
                                    .clickable { jumpToStep(index) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                done -> ReadyEmerald
                                                selected -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (done) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "${index + 1}",
                                            style = TextStyle(
                                                fontSize = 10.sp,
                                                lineHeight = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                                            ),
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 3. 预组合 4 页 HorizontalPager：切页 0 重新测量、0 重组抖动，支持滑动与按钮丝滑切换
                HorizontalPager(
                    state = pagerState,
                    beyondBoundsPageCount = 3,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { step ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when (step) {
                            0 -> Step1SourceBody(status = status, onTrigger = triggerAction)
                            1 -> Step2ModelBody(status = status, onTrigger = triggerAction)
                            2 -> Step3OrganizeBody(status = status, onTrigger = triggerAction)
                            else -> Step4AssistantBody(status = status, onTrigger = triggerAction)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 4. 规整对称的底部导航栏 + 版权标识
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                if (selectedStep > 0) jumpToStep(selectedStep - 1) else onDismiss()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (selectedStep > 0) strings.guidePrev else strings.guideLater,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            stepLabels.indices.forEach { idx ->
                                val active = idx == selectedStep
                                val dotW by animateDpAsState(
                                    targetValue = if (active) 18.dp else 6.dp,
                                    animationSpec = tween(160),
                                    label = "guide_dot"
                                )
                                Box(
                                    modifier = Modifier
                                        .height(6.dp)
                                        .width(dotW)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                        )
                                        .clickable { jumpToStep(idx) }
                                )
                            }
                        }

                        Button(
                            onClick = {
                                if (selectedStep < stepLabels.lastIndex) jumpToStep(selectedStep + 1) else onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = if (selectedStep < stepLabels.lastIndex) strings.guideNext else strings.guideStart,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Text(
                        text = "Copyright © 2026 arikacips",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun Step1SourceBody(
    status: GuideStatusSnapshot,
    onTrigger: (GuideAction) -> Unit
) {
    val isEn = LocalAppStrings.current.isEnglish
    StepStatusStrip(
        isReady = status.step1Ready,
        text = when {
            status.hasStoragePermission && status.alistConfigured ->
                if (isEn) "Local album permission and AList drive are both ready" else "本地相册权限与 AList 网盘均已就绪"
            status.hasStoragePermission ->
                if (isEn) "Local storage permission ready (AList is optional)" else "本地相册权限已就绪（AList 按需选配）"
            status.alistConfigured ->
                if (isEn) "AList cloud drive is connected and ready" else "AList 网盘已就绪"
            else ->
                if (isEn) "Grant storage permission or configure AList drive first" else "请先授予本地相册权限或配置 AList 网盘"
        }
    )

    GuideFeatureList(
        items = listOf(
            Triple(
                Icons.Default.PhotoLibrary,
                if (isEn) "Full-Format Tiled Viewer, Animation & Video" else "全格式分块看图、动图与视频播放",
                if (isEn) "Native JXL / AVIF / HEIC decoding with 1:1 ROI tiling, progressive tile loading, animated/video badges, and built-in animated JXL/AVIF & video playback."
                else "内置 JXL / AVIF / HEIC 解码与 1:1 分块超清放大，全端采用分块渐进加载，自动标注视频与动图角标并支持动态 JXL/AVIF 与视频原生播放。"
            ),
            Triple(
                Icons.Default.CloudQueue,
                if (isEn) "Local & AList Bidirectional Management" else "本地相册与 AList 双向管理",
                if (isEn) "Manage local albums offline or mount AList with direct remote delete, Local ⇄ AList move/copy, and automatic AI tag sync."
                else "本地相册即开即用；挂载 AList 支持直接删除远程文件，以及本地 ⇄ AList 跨端复制/移动并同步 AI 标签。"
            )
        )
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!status.hasStoragePermission) {
            Button(
                onClick = { onTrigger(GuideAction.REQUEST_STORAGE_PERMISSION) },
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (isEn) "Grant Storage" else "授予存储权限", maxLines = 1, softWrap = false)
            }
        }
        FilledTonalButton(
            onClick = { onTrigger(GuideAction.OPEN_SETTINGS_SOURCE) },
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (isEn) "Configure Sources" else "配置照片来源", maxLines = 1, softWrap = false)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Step2ModelBody(
    status: GuideStatusSnapshot,
    onTrigger: (GuideAction) -> Unit
) {
    val isEn = LocalAppStrings.current.isEnglish
    var pickedPath by remember { mutableIntStateOf(0) }

    StepStatusStrip(
        isReady = status.step2Ready,
        text = if (isEn && !status.step2Ready) "AI model not configured yet — choose offline or cloud below"
        else if (isEn) "AI model ready (${status.aiStatusSummary})"
        else status.aiStatusSummary
    )

    // 统一风格的三段式方案切换条
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val pathLabels = if (isEn) listOf("Free Offline", "Cloud VLM", "Two-Stage") else listOf("免费离线", "云端精标", "智能两步")
            pathLabels.forEachIndexed { idx, label ->
                val active = pickedPath == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent
                        )
                        .clickable { pickedPath = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    val (features, ctaLabel, ctaAction) = when (pickedPath) {
        0 -> Triple(
            listOf(
                Triple(
                    Icons.Default.Memory,
                    if (isEn) "SigLIP 2 + WD14 / Camie ONNX" else "SigLIP 2 与 WD14 / Camie 极速离线",
                    if (isEn) "109-language zero-shot & custom vocabulary tagging offline with ~90MB active vision tower."
                    else "支持 109 种语言与自定义中文词表，约 90MB 轻量化视觉塔毫秒级批处理。"
                ),
                Triple(
                    Icons.Default.AutoAwesome,
                    if (isEn) "On-Device MNN VLMs & Calibrated NSFW" else "本地 MNN 视觉大模型 + 校准 NSFW",
                    if (isEn) "Resumable download for Gemma 4, Qwen3.5, MiniCPM-V & FastVLM (CPU/GPU) with calibrated NSFW scoring."
                    else "内置 Gemma 4 / Qwen3.5 / MiniCPM-V / FastVLM 断点下载（CPU/GPU 加速）与精准 NSFW 评分。"
                ),
                Triple(
                    Icons.Default.PhotoLibrary,
                    if (isEn) "Configurable Video Keyframe Tagging" else "视频 AI 抽帧策略可配",
                    if (isEn) "Pick 1–6 keyframes & sampling strategy in Settings; sampled timestamps are saved in video AI notes."
                    else "可在设置中自选 1~6 帧与抽帧位置，自动拼帧识图并记录采样时间点。"
                )
            ),
            if (isEn) "Open Local Model Store" else "打开本地模型商店",
            GuideAction.OPEN_SETTINGS_MODEL_STORE
        )
        1 -> Triple(
            listOf(
                Triple(
                    Icons.Default.AutoAwesome,
                    if (isEn) "Multi-Protocol Cloud VLMs" else "多协议云端大模型直连",
                    if (isEn) "Supports OpenAI Chat/Responses, Google Gemini & Anthropic Claude with switchable profiles."
                    else "兼容 OpenAI、Google Gemini 与 Anthropic Claude，支持多配置组随时切换。"
                ),
                Triple(
                    Icons.Default.TouchApp,
                    if (isEn) "Fine-Grained Characters & Captions" else "高精度角色识别与自然描述",
                    if (isEn) "Excels at anime/game characters, OCR text & complex scenes."
                    else "擅长细分动漫/游戏角色、票据文字与复杂场景描述。"
                )
            ),
            if (isEn) "Configure Cloud API" else "配置云端 API 模型",
            GuideAction.OPEN_SETTINGS_AI_CLOUD
        )
        else -> Triple(
            listOf(
                Triple(
                    Icons.Default.Route,
                    if (isEn) "Framework + Refinement Collaboration" else "框架定型 + 视觉细分协同",
                    if (isEn) "Stage 1 locks primary categories & NSFW; Stage 2 refines subjects, tags & captions."
                    else "Stage 1 稳大类与 NSFW，Stage 2 精修角色作品与自然描述。"
                ),
                Triple(
                    Icons.Default.Memory,
                    if (isEn) "Offline & Cloud Two-Stage Pipelines" else "离线与云端两步全打通",
                    if (isEn) "Pair ONNX + local MNN completely offline, or Cloud Decision + VLM to save 70%+ cost."
                    else "支持全离线两步（ONNX + MNN）或云端两步协同，兼顾速度、准确度与省流。"
                )
            ),
            if (isEn) "Configure Two-Stage Pipeline" else "配置智能两步策略",
            GuideAction.OPEN_SETTINGS_AI_TWO_STAGE
        )
    }

    GuideFeatureList(items = features)

    FilledTonalButton(
        onClick = { onTrigger(ctaAction) },
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(ctaLabel, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun Step3OrganizeBody(
    status: GuideStatusSnapshot,
    onTrigger: (GuideAction) -> Unit
) {
    val isEn = LocalAppStrings.current.isEnglish
    StepStatusStrip(
        isReady = status.step3Ready,
        text = if (status.labeledImageCount > 0) {
            if (isEn) "${status.labeledImageCount} tagged photos already in your library"
            else "相册库已有 ${status.labeledImageCount} 张已打标图片"
        } else {
            if (isEn) "Tip: test tagging on 3–5 photos first before scanning entire folders"
            else "建议先挑 3~5 张图片试标，确认效果后再大批量扫描"
        }
    )

    GuideFeatureList(
        items = listOf(
            Triple(
                Icons.Default.TouchApp,
                if (isEn) "1. Video to Animated & Full-Format Transcode" else "1. 视频转动图与全格式极速互转",
                if (isEn) "Convert videos to animated JXL / WebP / AVIF / GIF and interconvert animations losslessly or lossy; both Replace and Copy sync AI tags."
                else "支持本地视频一键转动态 JXL / WebP / AVIF / GIF 与全动图互转；后台防卡死编码，替换或另存副本均自动同步 AI 标签。"
            ),
            Triple(
                Icons.Default.PhotoLibrary,
                if (isEn) "2. Random Poster & Live Tag Sync" else "2. 随机画报与实时标签同步",
                if (isEn) "Browse clean Random Posters with tiled loading & instant shuffle; edits in Viewer refresh immediately."
                else "搜索页随机画报零遮挡浏览，带分块加载与动图/视频角标，改标重识返回即刻刷新。"
            ),
            Triple(
                Icons.Default.FolderOpen,
                if (isEn) "3. Cross-Folder Archive & Taxonomy Merge" else "3. 跨目录归档与分类合并",
                if (isEn) "Archive into 1–3 level folders, merge split categories, and tag with up to 128 decision groups."
                else "按 1~3 层分类树批量归档或合并分裂分类，决策模式支持多达 128 组精细标签。"
            )
        )
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FilledTonalButton(
            onClick = { onTrigger(GuideAction.OPEN_GALLERY_TO_TAG) },
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (isEn) "Open Gallery" else "去相册试标", maxLines = 1, softWrap = false)
        }
        OutlinedButton(
            onClick = { onTrigger(GuideAction.OPEN_TASKS_TAB) },
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (isEn) "View Tasks" else "看任务中心", maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Step4AssistantBody(
    status: GuideStatusSnapshot,
    onTrigger: (GuideAction) -> Unit
) {
    val isEn = LocalAppStrings.current.isEnglish
    StepStatusStrip(
        isReady = true,
        text = if (isEn) "AI Album Assistant (with offline instant tools) & v2 Backup ready"
        else (status.storageSummary ?: "AI 相册助手（含免 Key 即时工具）与 v2 脱敏备份均已就绪")
    )

    GuideFeatureList(
        items = listOf(
            Triple(
                Icons.Default.AutoAwesome,
                if (isEn) "AI Assistant & Editable Action Plans" else "AI 相册助手与确认卡",
                if (isEn) "Find photos, shrink folders to JXL/AVIF, or deduplicate by MD5 — every write plan shows an editable preview first."
                else "自然语言搜图、批量瘦身转格式与 MD5 查重，所有修改前均弹出可微调确认卡。"
            ),
            Triple(
                Icons.Default.Storage,
                if (isEn) "Storage Health, Theme Schedule & Backup" else "存储体检、定时主题与备份",
                if (isEn) "Inspect cache/model usage, export sanitized v2 JSON, schedule light/dark themes & switch CN/EN."
                else "透明查看模型与缓存占用，支持 v2 脱敏备份、定时深浅色切换与中英双语。"
            )
        )
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FilledTonalButton(
            onClick = { onTrigger(GuideAction.OPEN_ASSISTANT) },
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (isEn) "Try AI Agent" else "体验 AI 助手", maxLines = 1, softWrap = false)
        }
        OutlinedButton(
            onClick = { onTrigger(GuideAction.OPEN_SETTINGS_STORAGE) },
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (isEn) "Storage & Backup" else "存储与备份", maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun StepStatusStrip(
    isReady: Boolean,
    text: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isReady) ReadyEmerald.copy(alpha = 0.10f)
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (isReady) ReadyEmerald else MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            if (isReady) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (isReady) ReadyEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun GuideFeatureList(
    items: List<Triple<ImageVector, String, String>>
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, (icon, title, body) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 60.dp, end = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }
    }
}
