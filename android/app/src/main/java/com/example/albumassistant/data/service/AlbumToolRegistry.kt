package com.example.albumassistant.data.service

import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.domain.model.isInternalPtMetaTag
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 统一相册工具注册表与安全执行器（10 大原子工具）：
 * - L1 READ_ONLY：直接查询 Room / 目录 / 存储健康状态并立即返回结构化 JSON 给模型
 * - L2 METADATA_WRITE / L3 FILE_OPERATION：先返回「待确认执行计划卡」，绝不私自改动文件或批量改库，
 *   待用户在 UI 点击「确认执行」后由 executeConfirmedPlan(...) 真正执行。
 */
@Singleton
class AlbumToolRegistry @Inject constructor(
    private val database: AppDatabase,
    private val taskRepository: TaskRepository,
    private val configRepository: ConfigRepository,
    private val storageMaintenanceService: StorageMaintenanceService,
    private val imageTransformService: ImageTransformService
) {
    companion object {
        const val TOOL_GET_OVERVIEW = "get_album_overview"
        const val TOOL_LIST_FOLDERS = "list_photo_folders"
        const val TOOL_SEARCH_IMAGES = "search_album_images"
        const val TOOL_FIND_DUPLICATES = "find_duplicate_images"
        const val TOOL_INSPECT_STORAGE = "inspect_storage_health"
        const val TOOL_START_TAGGING = "start_batch_tagging"
        const val TOOL_NORMALIZE_TAXONOMY = "normalize_taxonomy"
        const val TOOL_TRANSFORM_TAGS = "transform_tags_language"
        const val TOOL_BATCH_EDIT_LABELS = "batch_edit_image_labels"
        const val TOOL_PLAN_ORGANIZE = "plan_and_organize_files"
        const val TOOL_NAVIGATE_TO_ALBUM = "navigate_to_album"
        const val TOOL_ANALYZE_FOLDER_STORAGE = "analyze_folder_storage"
        const val TOOL_CONVERT_FOLDER_IMAGES = "convert_folder_images"
        const val TOOL_EDIT_IMAGE_TRANSFORM = "edit_image_transform"

        val ALL_TOOLS: List<AlbumToolSpec> = listOf(
            AlbumToolSpec(
                name = TOOL_GET_OVERVIEW,
                displayName = "统计相册全库概览",
                description = "统计相册库中已打标图片总数、已整理与未整理数量、热门主分类与高频标签、敏感图数量、英文标签占比与 MD5 重复图组数。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY
            ),
            AlbumToolSpec(
                name = TOOL_LIST_FOLDERS,
                displayName = "列出本地与网盘目录",
                description = "列出设备本地及 AList 相册目录，包含每个目录的总图片数、未打标数与待整理数，用于找出最杂乱或待处理的文件夹。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY,
                params = listOf(
                    AlbumToolParam(
                        name = "scope",
                        type = "string",
                        description = "查询范围：all（全部）、local（仅本地）、alist（仅网盘）",
                        enumValues = listOf("all", "local", "alist")
                    ),
                    AlbumToolParam(
                        name = "limit",
                        type = "integer",
                        description = "最多返回目录数（默认 15，最大 30）"
                    )
                )
            ),
            AlbumToolSpec(
                name = TOOL_SEARCH_IMAGES,
                displayName = "组合检索相册图片",
                description = "按关键词、分类、标签、敏感度上限或整理状态检索已打标图片，返回命中总数与缩略图预览列表。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY,
                params = listOf(
                    AlbumToolParam("query", "string", "模糊搜索关键词（匹配分类、子分类、标签、描述或文件名）"),
                    AlbumToolParam("category", "string", "限定主分类（如 动漫、摄影、美食、截图）"),
                    AlbumToolParam("tag", "string", "限定包含的标签词"),
                    AlbumToolParam("exclude_category", "string", "排除某主分类（如 截图）"),
                    AlbumToolParam("max_nsfw", "number", "NSFW 上限（0.0~1.0，例如 0.3 表示过滤敏感图）"),
                    AlbumToolParam("only_unorganized", "boolean", "仅看尚未整理归档的图片"),
                    AlbumToolParam("limit", "integer", "返回预览数量（默认 12，最大 30）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_FIND_DUPLICATES,
                displayName = "查找重复图片 (MD5)",
                description = "基于文件内容 MD5 扫描相册库中的重复图片分组，统计冗余张数与可释放存储空间。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY,
                params = listOf(
                    AlbumToolParam("limit_groups", "integer", "最多返回重复组数（默认 10，最大 25）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_INSPECT_STORAGE,
                displayName = "体检应用存储与脏数据",
                description = "统计数据库、本地 ONNX/MNN 模型、图片与预览缓存的空间占用，以及失效记录、失败/空记录、孤儿原标签备份等可清理项（只读，不改动原图）。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY
            ),
            AlbumToolSpec(
                name = TOOL_START_TAGGING,
                displayName = "生成批量打标计划",
                description = "为一个或多个目录生成跨目录批量打标任务计划（仅创建待确认卡片，用户确认后启动后台打标任务）。",
                riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
                params = listOf(
                    AlbumToolParam("folder_paths", "array", "要打标的目录路径列表（来自 list_photo_folders 返回的 folderPath）", required = true, itemsType = "string"),
                    AlbumToolParam("skip_processed", "boolean", "是否跳过已打标图片（默认 true）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_NORMALIZE_TAXONOMY,
                displayName = "预览/规范化分类路径",
                description = "检测全库相似或分裂的分类路径（如 游戏/二次元/胡桃 -> 游戏/原神/胡桃）。dry_run=true 时直接只读预览；dry_run=false 时生成待确认执行计划卡。",
                riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
                params = listOf(
                    AlbumToolParam("dry_run", "boolean", "true 仅分析预览，false 生成待确认规范化计划（默认 true）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_TRANSFORM_TAGS,
                displayName = "生成全库标签语言转换计划",
                description = "为全库图片标签生成一键切中文(zh)、双语(bilingual)或无损还原原标签(restore_origin)的执行计划卡，待用户确认后启动。",
                riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
                params = listOf(
                    AlbumToolParam("target_mode", "string", "目标语言模式：zh | bilingual | restore_origin", required = true, enumValues = listOf("zh", "bilingual", "restore_origin")),
                    AlbumToolParam("filter_noise_tags", "boolean", "是否同时清理水标签（如 1girl、solo，默认 true）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_BATCH_EDIT_LABELS,
                displayName = "生成批量修分类/标签计划",
                description = "按条件筛选图片，生成批量新增/删除标签或修改主/子分类的待确认计划卡（用户确认后写入相册库）。",
                riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
                params = listOf(
                    AlbumToolParam("query", "string", "筛选关键词（可选）"),
                    AlbumToolParam("category", "string", "筛选当前主分类（可选）"),
                    AlbumToolParam("tag", "string", "筛选当前包含标签（可选）"),
                    AlbumToolParam("add_tags", "array", "要新增的标签列表", itemsType = "string"),
                    AlbumToolParam("remove_tags", "array", "要移除的标签列表", itemsType = "string"),
                    AlbumToolParam("new_category", "string", "要修改为的新主分类（可选）"),
                    AlbumToolParam("new_subcategory", "string", "要修改为的新子分类（可选）"),
                    AlbumToolParam("limit", "integer", "最多影响的匹配图片数（默认 50，最大 200）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_PLAN_ORGANIZE,
                displayName = "生成跨目录文件归档计划",
                description = "高危文件操作：按条件筛选已打标图片并生成整理归档预览计划卡（复制或移动到目标目录），必须经用户点击「确认执行」才真正操作文件。",
                riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
                params = listOf(
                    AlbumToolParam("query", "string", "筛选关键词（可选）"),
                    AlbumToolParam("category", "string", "筛选主分类（可选）"),
                    AlbumToolParam("tag", "string", "筛选标签（可选）"),
                    AlbumToolParam("target_root_dir", "string", "目标整理目录名或绝对路径（如 AI相册整理/我的精选）", required = true),
                    AlbumToolParam("move_mode", "string", "整理方式：copy（推荐安全复制）或 move（移动）", enumValues = listOf("copy", "move")),
                    AlbumToolParam("subcategory_depth", "integer", "输出子目录层级 1~3（默认沿用设置）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_NAVIGATE_TO_ALBUM,
                displayName = "定位并生成路径跳转",
                description = "当用户找不到某张图片、想打开某个相册文件夹，或想按条件直接去搜索页浏览时调用。支持模糊匹配目录名、文件名或画面描述，返回可直接点击直达的相册/大图/搜索跳转按钮。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY,
                params = listOf(
                    AlbumToolParam("target_type", "string", "跳转目标类型：folder（相册目录）、image（定位单图并可查看大图）、search（按条件跳转搜索页）", required = true, enumValues = listOf("folder", "image", "search")),
                    AlbumToolParam("path_or_keyword", "string", "目标路径、目录关键词、图片文件名或画面描述关键词（如 Pictures/壁纸、微信、白发猫耳少女）", required = true)
                )
            ),
            AlbumToolSpec(
                name = TOOL_ANALYZE_FOLDER_STORAGE,
                displayName = "分析文件夹空间占用与省空间潜力",
                description = "扫描本机指定目录或所有热门相册目录的真实体积（MB）、各图片格式分布（PNG/JPG/WebP/JXL/AVIF/GIF），并估算转为 JXL / AVIF 后可释放的空间大小。",
                riskLevel = AlbumToolRiskLevel.READ_ONLY,
                params = listOf(
                    AlbumToolParam("folder_path", "string", "指定要分析的目录路径或目录名关键词（留空则自动扫描空间占用最高的本机相册目录）"),
                    AlbumToolParam("limit", "integer", "留空自动排行时最多返回的目录数量（默认 6，最大 15）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_CONVERT_FOLDER_IMAGES,
                displayName = "生成文件夹批量转 JXL/AVIF 计划",
                description = "高危文件操作：将指定本机文件夹内的图片批量转换为高压缩率格式（JXL / AVIF / WebP / HEIC / JPG），支持画质、限长边和是否替换原图（替换时自动保留原修改时间与 AI 标签）。生成预览计划卡，待用户确认后执行。",
                riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
                params = listOf(
                    AlbumToolParam("folder_path", "string", "要转换的本机目录路径或目录关键词（如 Pictures/截图、Camera、壁纸）", required = true),
                    AlbumToolParam("target_format", "string", "目标图片格式：jxl | avif | webp | jpg | heic", required = true, enumValues = listOf("jxl", "avif", "webp", "jpg", "heic")),
                    AlbumToolParam("quality", "integer", "编码质量 55~95（默认 JXL=85, AVIF=80, WebP=85）"),
                    AlbumToolParam("max_side", "integer", "可选最大长边像素限制（如 2560 或 1920，0 表示保持原尺寸）"),
                    AlbumToolParam("replace_original", "boolean", "是否转换校验通过后删除原图释放空间（默认 false 仅另存副本；若用户明确要求省空间替换原图可传 true）"),
                    AlbumToolParam("recursive", "boolean", "是否包含子目录（默认 true）")
                )
            ),
            AlbumToolSpec(
                name = TOOL_EDIT_IMAGE_TRANSFORM,
                displayName = "生成单图编辑与转格式计划",
                description = "对单张本机图片执行旋转、镜像翻转、居中比例裁剪、质感滤镜、缩图或格式转换（原格式/JXL/AVIF/WebP/JPG/PNG/HEIC/GIF），生成待确认计划卡后执行。若用户仅做滤镜/旋转/裁剪/缩图而未要求换格式，target_format 请传 keep。",
                riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
                params = listOf(
                    AlbumToolParam("image_path", "string", "目标本机图片的绝对路径或文件名关键词", required = true),
                    AlbumToolParam("target_format", "string", "输出格式：keep（保持原格式）| jxl | avif | webp | jpg | png | heic | gif（纯滤镜/裁剪默认 keep）", enumValues = listOf("keep", "jxl", "avif", "webp", "jpg", "png", "heic", "gif")),
                    AlbumToolParam("rotate_degrees", "integer", "顺时针旋转角度：0 | 90 | 180 | 270"),
                    AlbumToolParam("flip_horizontal", "boolean", "是否水平镜像翻转"),
                    AlbumToolParam("crop_aspect", "string", "比例裁剪：original | 1:1 | 4:3 | 3:4 | 16:9 | 9:16", enumValues = listOf("original", "1:1", "4:3", "3:4", "16:9", "9:16")),
                    AlbumToolParam("filter_preset", "string", "滤镜预设：none | vivid | warm | cool | bw | film | soft", enumValues = listOf("none", "vivid", "warm", "cool", "bw", "film", "soft")),
                    AlbumToolParam("max_side", "integer", "最大长边像素限制（0 保持原尺寸）"),
                    AlbumToolParam("quality", "integer", "画质 50~100"),
                    AlbumToolParam("replace_original", "boolean", "是否替换原图（默认 false 另存副本）")
                )
            )
        )
    }

    data class ToolCallOutput(
        val llmResultJson: String,
        val record: AgentToolExecutionRecord,
        val pendingPlan: PendingActionPlan? = null
    )

    private val gson = Gson()
    private val resultDao get() = database.imageResultDao()

    @Suppress("DEPRECATION")
    private fun parseArgs(rawJson: String): JsonObject {
        if (rawJson.isBlank()) return JsonObject()
        return runCatching {
            JsonParser().parse(rawJson).takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull() ?: JsonObject()
    }

    suspend fun invokeTool(call: AgentToolCall): ToolCallOutput = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val args = parseArgs(call.argumentsJson)
        val spec = ALL_TOOLS.find { it.name == call.name }
        if (spec == null) {
            val msg = "未知工具：${call.name}"
            return@withContext ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to msg)),
                record = AgentToolExecutionRecord(call.name, call.name, msg, ok = false, durationMs = 0L)
            )
        }
        return@withContext try {
            val out = when (call.name) {
                TOOL_GET_OVERVIEW -> runGetOverview()
                TOOL_LIST_FOLDERS -> runListFolders(args)
                TOOL_SEARCH_IMAGES -> runSearchImages(args)
                TOOL_FIND_DUPLICATES -> runFindDuplicates(args)
                TOOL_INSPECT_STORAGE -> runInspectStorageHealth()
                TOOL_START_TAGGING -> buildStartTaggingPlan(args)
                TOOL_NORMALIZE_TAXONOMY -> runNormalizeTaxonomy(args)
                TOOL_TRANSFORM_TAGS -> buildTransformTagsPlan(args)
                TOOL_BATCH_EDIT_LABELS -> buildBatchEditLabelsPlan(args)
                TOOL_PLAN_ORGANIZE -> buildOrganizePlan(args)
                TOOL_NAVIGATE_TO_ALBUM -> runNavigateToAlbum(args)
                TOOL_ANALYZE_FOLDER_STORAGE -> runAnalyzeFolderStorage(args)
                TOOL_CONVERT_FOLDER_IMAGES -> buildConvertFolderPlan(args)
                TOOL_EDIT_IMAGE_TRANSFORM -> buildEditImageTransformPlan(args)
                else -> error("未实现工具：${call.name}")
            }
            val elapsed = System.currentTimeMillis() - startMs
            out.copy(record = out.record.copy(durationMs = elapsed))
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - startMs
            val err = e.message ?: "工具执行异常"
            ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to err)),
                record = AgentToolExecutionRecord(
                    toolName = spec.name,
                    displayName = spec.displayName,
                    summary = "执行失败：$err",
                    ok = false,
                    durationMs = elapsed
                )
            )
        }
    }

    /**
     * 用户在 UI 点击「确认执行」后，真实落库或发起后台任务
     */
    suspend fun executeConfirmedPlan(plan: PendingActionPlan): Result<Pair<String, String?>> = withContext(Dispatchers.IO) {
        runCatching {
            val args = parseArgs(plan.argumentsJson)
            when (plan.toolName) {
                TOOL_START_TAGGING -> {
                    val paths = args.optStringList("folder_paths").distinct()
                    require(paths.isNotEmpty()) { "未指定要打标的目录" }
                    val skipProcessed = args.optBool("skip_processed", true)
                    val taskId = taskRepository.startClassification(
                        paths = paths,
                        overrideTaskMode = "tag_only",
                        overrideSkipProcessed = skipProcessed
                    )
                    "已启动跨目录打标任务（共 ${paths.size} 个目录），可在「任务」页查看实时进度" to taskId
                }

                TOOL_NORMALIZE_TAXONOMY -> {
                    val summary = taskRepository.normalizeAllDatabaseTaxonomy()
                    val msg = if (summary.mergedRuleCount > 0) {
                        "规范化完成：归并 ${summary.mergedRuleCount} 组分类路径，更新 ${summary.updatedImages} 张图片"
                    } else {
                        "已扫描 ${summary.uniquePathsBefore} 个路径，当前分类结构已很规整，无需合并"
                    }
                    msg to null
                }

                TOOL_TRANSFORM_TAGS -> {
                    val targetMode = args.optStr("target_mode").ifBlank { TaskManagerService.TAG_TRANSFORM_ZH }
                    val filterNoise = args.optBool("filter_noise_tags", true)
                    val taskId = taskRepository.startTagLanguageTransformTask(
                        targetMode = targetMode,
                        selectedProfileId = null,
                        filterNoiseTags = filterNoise
                    )
                    val modeText = when (targetMode) {
                        TaskManagerService.TAG_TRANSFORM_BILINGUAL -> "中英双语"
                        TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN -> "还原原标签"
                        else -> "全库中文化"
                    }
                    "已启动「$modeText」任务，可在「任务」页查看进度与变更明细" to taskId
                }

                TOOL_BATCH_EDIT_LABELS -> {
                    val excluded = args.optStringList("excluded_paths").toSet()
                    val matches = filterEntities(args, defaultLimit = 50, maxLimit = 200)
                        .filterNot { it.imagePath in excluded }
                    require(matches.isNotEmpty()) { "没有命中任何可修改的图片" }
                    val addTags = args.optStringList("add_tags").map { it.trim() }.filter { it.isNotEmpty() }
                    val removeTags = args.optStringList("remove_tags").map { it.trim().lowercase() }.toSet()
                    val newCat = args.optStr("new_category").trim().takeIf { it.isNotBlank() }
                    val newSub = args.optStr("new_subcategory").trim().takeIf { it.isNotBlank() }
                    var updated = 0
                    for (entity in matches) {
                        val oldTags = parseEntityTags(entity.tagsJson)
                        val nextTags = (oldTags.filterNot { it.trim().lowercase() in removeTags } + addTags).distinct()
                        val nextEntity = entity.copy(
                            category = newCat ?: entity.category,
                            subcategory = if (newSub != null) newSub else entity.subcategory,
                            tagsJson = if (nextTags.isNotEmpty()) gson.toJson(nextTags) else null
                        )
                        resultDao.update(nextEntity)
                        updated++
                    }
                    "已批量更新 $updated 张图片的分类/标签" to null
                }

                TOOL_PLAN_ORGANIZE -> {
                    val excluded = args.optStringList("excluded_paths").toSet()
                    val matches = filterEntities(args, defaultLimit = 300, maxLimit = 1000)
                        .filterNot { it.imagePath in excluded }
                    require(matches.isNotEmpty()) { "没有找到符合条件的已打标图片" }
                    val targetRoot = args.optStr("target_root_dir").trim().ifBlank { "AI相册整理" }
                    val cfg = configRepository.loadConfig()
                    val moveMode = args.optStr("move_mode").takeIf { it == "copy" || it == "move" } ?: cfg.moveMode
                    val depth = args.optInt("subcategory_depth", cfg.subcategoryDepth).coerceIn(1, 3)
                    val localPaths = matches.map { it.imagePath }.filter { !it.startsWith("alist://") }
                    val alistPaths = matches.map { it.imagePath }.filter { it.startsWith("alist://") }
                    val useLocal = localPaths.isNotEmpty()
                    val targetPaths = if (useLocal) localPaths else alistPaths
                    val (taskId, _) = taskRepository.startCrossFolderOrganize(
                        selectedImagePaths = targetPaths,
                        isLocalScope = useLocal,
                        targetRootDir = targetRoot,
                        moveMode = moveMode,
                        subcategoryDepth = depth,
                        includeAlreadyOrganized = true,
                        normalizeBeforeOrganize = true
                    )
                    val modeLabel = if (moveMode == "move") "移动" else "复制"
                    "已启动归档整理任务（${modeLabel} ${targetPaths.size} 张至 $targetRoot），请在「任务」页查看进度" to taskId
                }

                TOOL_CONVERT_FOLDER_IMAGES -> {
                    val folderPath = args.optStr("folder_path").trim()
                    require(folderPath.isNotBlank()) { "未指定要转换的文件夹路径" }
                    val fmt = TargetImageFormat.fromString(args.optStr("target_format")) ?: TargetImageFormat.JXL
                    val quality = args.optInt("quality", fmt.defaultQuality).coerceIn(50, 100)
                    val maxSide = args.optInt("max_side", 0).coerceAtLeast(0)
                    val replaceOriginal = args.optBool("replace_original", false)
                    val recursive = args.optBool("recursive", true)
                    val skipIfNotSmaller = args.optBool("skip_if_not_smaller", true)
                    val excluded = args.optStringList("excluded_paths").toSet()
                    val (taskId, totalCount) = taskRepository.startFormatConvertFolderTask(
                        folderPath = folderPath,
                        targetFormat = fmt,
                        quality = quality,
                        maxSide = maxSide,
                        replaceOriginal = replaceOriginal,
                        recursive = recursive,
                        skipIfNotSmaller = skipIfNotSmaller,
                        excludedPaths = excluded,
                        imageTransformService = imageTransformService
                    )
                    require(totalCount > 0) { "目录中没有找到可转换的本地图片" }
                    "已启动格式转换任务（目标 ${fmt.shortLabel}，共 $totalCount 张），请在「任务」页实时查看进度、暂停或查看省空间明细" to taskId
                }

                TOOL_EDIT_IMAGE_TRANSFORM -> {
                    val imagePath = args.optStr("image_path").trim()
                    require(imagePath.isNotBlank()) { "未指定要处理的图片路径" }
                    val fmt = TargetImageFormat.fromString(args.optStr("target_format")) ?: TargetImageFormat.KEEP_ORIGINAL
                    val quality = args.optInt("quality", fmt.defaultQuality).coerceIn(50, 100)
                    val edit = ImageEditSpec(
                        rotateDegrees = args.optInt("rotate_degrees", 0),
                        flipHorizontal = args.optBool("flip_horizontal", false),
                        cropAspect = CropAspectPreset.fromKey(args.optStr("crop_aspect")),
                        filterPreset = ImageFilterPreset.fromKey(args.optStr("filter_preset")),
                        maxSide = args.optInt("max_side", 0).coerceAtLeast(0)
                    )
                    val replaceOriginal = args.optBool("replace_original", false)
                    val res = imageTransformService.transformSingleImage(
                        sourcePath = imagePath,
                        targetFormat = fmt,
                        quality = quality,
                        edit = edit,
                        replaceOriginal = replaceOriginal
                    ).getOrThrow()
                    if (!res.skippedNotSmaller) {
                        taskRepository.recordSingleImageTransformTask(imagePath, res)
                    }
                    val beforeStr = ImageTransformService.formatBytesShort(res.beforeBytes)
                    val afterStr = ImageTransformService.formatBytesShort(res.afterBytes)
                    val animTag = if (res.preservedAnimation) "，动图多帧已保留" else ""
                    "已完成图片处理并导出：${java.io.File(res.outputPath).name}（$beforeStr → $afterStr$animTag）" to null
                }

                else -> error("该计划暂不支持确认执行：${plan.toolName}")
            }
        }
    }

    // ==================== L1 只读工具实现 ====================

    private suspend fun runGetOverview(): ToolCallOutput {
        val all = resultDao.getAllCompletedLabeledResults()
        val total = all.size
        val organized = all.count { it.organized }
        val unorganized = total - organized
        val nsfwCount = all.count { (it.nsfw ?: 0f) >= 0.7f }
        val categoryCounts = all.groupingBy { it.category ?: "未分类" }.eachCount()
            .entries.sortedByDescending { it.value }.take(12)
        val tagCounter = mutableMapOf<String, Int>()
        var englishTagImages = 0
        for (item in all) {
            val tags = parseEntityTags(item.tagsJson).filterNot { isInternalPtMetaTag(it) }
            if (tags.any { t -> t.any { ch -> ch in 'a'..'z' || ch in 'A'..'Z' } && t.none { ch -> ch.code in 0x4E00..0x9FFF } }) {
                englishTagImages++
            }
            tags.forEach { t -> tagCounter[t] = (tagCounter[t] ?: 0) + 1 }
        }
        val topTags = tagCounter.entries.sortedByDescending { it.value }.take(15)
        val dupGroups = all.filter { !it.md5.isNullOrBlank() }
            .groupBy { it.md5!! }
            .count { it.value.size >= 2 }

        val activeEngine = runCatching { taskRepository.currentAiEngineSummary() }.getOrDefault("默认模型")
        val payload = mapOf(
            "ok" to true,
            "total_labeled_images" to total,
            "organized_count" to organized,
            "unorganized_count" to unorganized,
            "nsfw_high_count" to nsfwCount,
            "images_with_english_tags" to englishTagImages,
            "duplicate_md5_groups" to dupGroups,
            "active_engine" to activeEngine,
            "top_categories" to categoryCounts.map { mapOf("category" to it.key, "count" to it.value) },
            "top_tags" to topTags.map { mapOf("tag" to it.key, "count" to it.value) }
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_GET_OVERVIEW,
                displayName = "统计相册全库概览",
                summary = "全库已标 $total 张（待整理 $unorganized 张 · ${categoryCounts.size} 个主分类 · 重复组 $dupGroups）"
            )
        )
    }

    private suspend fun runListFolders(args: JsonObject): ToolCallOutput {
        val scope = args.optStr("scope").lowercase().ifBlank { "all" }
        val limit = args.optInt("limit", 15).coerceIn(1, 30)
        val tagGroups = runCatching { taskRepository.getPhotoFolderGroupsForTagging() }.getOrDefault(emptyList())
        val orgMap = runCatching { taskRepository.getLabeledFolderGroups() }.getOrDefault(emptyList())
            .associateBy { it.folderPath }

        val filtered = tagGroups.filter { grp ->
            when (scope) {
                "local" -> grp.isLocal
                "alist" -> !grp.isLocal
                else -> true
            }
        }.sortedByDescending { it.unlabeledCount * 2 + it.totalCount }.take(limit)

        val rows = filtered.map { g ->
            val org = orgMap[g.folderPath]
            mapOf(
                "displayName" to g.displayName,
                "folderPath" to g.folderPath,
                "source" to if (g.isLocal) "local" else "alist",
                "totalCount" to g.totalCount,
                "unlabeledCount" to g.unlabeledCount,
                "unorganizedCount" to (org?.unorganizedCount ?: 0)
            )
        }
        val payload = mapOf("ok" to true, "folder_count" to rows.size, "folders" to rows)
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_LIST_FOLDERS,
                displayName = "列出本地与网盘目录",
                summary = "扫描到 ${rows.size} 个相册目录（未标合计 ${filtered.sumOf { it.unlabeledCount }} 张）"
            )
        )
    }

    private suspend fun runSearchImages(args: JsonObject): ToolCallOutput {
        val limit = args.optInt("limit", 12).coerceIn(1, 30)
        val allMatched = filterEntities(args, defaultLimit = 200, maxLimit = 500)
        val top = allMatched.take(limit)
        val items = top.map { e ->
            mapOf(
                "fileName" to e.imagePath.substringAfterLast('/'),
                "path" to e.imagePath,
                "category" to (e.category ?: "未分类"),
                "subcategory" to (e.subcategory ?: ""),
                "tags" to parseEntityTags(e.tagsJson).filterNot { isInternalPtMetaTag(it) }.take(6),
                "description" to (e.description ?: "").take(60),
                "nsfw" to (e.nsfw ?: 0f),
                "organized" to e.organized
            )
        }
        val previewPaths = top.map { it.imagePath }
        val payload = mapOf(
            "ok" to true,
            "total_matched" to allMatched.size,
            "returned" to items.size,
            "images" to items
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_SEARCH_IMAGES,
                displayName = "组合检索相册图片",
                summary = "命中 ${allMatched.size} 张图片（展示前 ${previewPaths.size} 张预览）",
                previewImagePaths = previewPaths
            )
        )
    }

    private suspend fun runFindDuplicates(args: JsonObject): ToolCallOutput {
        val limitGroups = args.optInt("limit_groups", 10).coerceIn(1, 25)
        val all = resultDao.getAllCompletedLabeledResults()
        val dupEntries = all.filter { !it.md5.isNullOrBlank() }
            .groupBy { it.md5!! }
            .values
            .filter { it.size >= 2 }
            .sortedByDescending { grp -> grp.sumOf { it.size } }

        val totalExtraFiles = dupEntries.sumOf { it.size - 1 }
        val reclaimableMb = dupEntries.sumOf { grp ->
            val single = grp.maxOfOrNull { it.size } ?: 0L
            single * (grp.size - 1)
        } / (1024.0 * 1024.0)

        val previewPaths = dupEntries.take(limitGroups).flatMap { it.take(2) }.map { it.imagePath }.take(12)
        val groupSummaries = dupEntries.take(limitGroups).map { grp ->
            mapOf(
                "count" to grp.size,
                "category" to (grp.first().category ?: "未分类"),
                "files" to grp.map { it.imagePath.substringAfterLast('/') }.take(4),
                "size_mb" to String.format(java.util.Locale.US, "%.2f", (grp.first().size / (1024.0 * 1024.0)))
            )
        }
        val payload = mapOf(
            "ok" to true,
            "duplicate_groups" to dupEntries.size,
            "extra_duplicate_files" to totalExtraFiles,
            "reclaimable_mb" to String.format(java.util.Locale.US, "%.1f", reclaimableMb),
            "groups" to groupSummaries
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_FIND_DUPLICATES,
                displayName = "查找重复图片 (MD5)",
                summary = if (dupEntries.isEmpty()) "未发现重复图片" else "发现 ${dupEntries.size} 组重复图（多出 $totalExtraFiles 张，约 ${String.format(java.util.Locale.US, "%.1f", reclaimableMb)} MB）",
                previewImagePaths = previewPaths
            )
        )
    }

    // ==================== L2/L3 写操作（计划卡预览，确认后执行） ====================

    private suspend fun buildStartTaggingPlan(args: JsonObject): ToolCallOutput {
        val paths = args.optStringList("folder_paths").distinct()
        if (paths.isEmpty()) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "请先调用 list_photo_folders 获取有效 folder_paths")),
                record = AgentToolExecutionRecord(TOOL_START_TAGGING, "生成批量打标计划", "缺少目标目录路径", ok = false)
            )
        }
        val skipProcessed = args.optBool("skip_processed", true)
        val engine = runCatching { taskRepository.currentAiEngineSummary() }.getOrDefault("当前已配置引擎")
        val plan = PendingActionPlan(
            toolName = TOOL_START_TAGGING,
            title = "批量打标计划（${paths.size} 个目录）",
            summary = "使用「$engine」对所选目录执行仅打标签扫描（${if (skipProcessed) "跳过已打标图片" else "全量重新打标"}），不移动原文件。",
            riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
            affectedCount = paths.size,
            previewLines = paths.take(5).map { p -> p.substringAfter("/storage/emulated/0/", p) },
            argumentsJson = gson.toJson(mapOf("folder_paths" to paths, "skip_processed" to skipProcessed))
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(mapOf("ok" to true, "status" to "awaiting_user_confirmation", "plan_title" to plan.title)),
            record = AgentToolExecutionRecord(TOOL_START_TAGGING, "生成批量打标计划", "已生成 ${paths.size} 个目录的打标计划，等待用户确认"),
            pendingPlan = plan
        )
    }

    private suspend fun runInspectStorageHealth(): ToolCallOutput {
        val snap = storageMaintenanceService.inspectStorageAndHealth()
        val payload = mapOf(
            "ok" to true,
            "total_app_size" to StorageMaintenanceService.formatBytes(snap.totalAppBytes),
            "metadata_size" to StorageMaintenanceService.formatBytes(snap.metadataBytes),
            "models_size" to StorageMaintenanceService.formatBytes(snap.modelsBytes),
            "onnx_models_size" to StorageMaintenanceService.formatBytes(snap.onnxModelsBytes),
            "mnn_models_size" to StorageMaintenanceService.formatBytes(snap.mnnModelsBytes),
            "cache_size" to StorageMaintenanceService.formatBytes(snap.cacheBytes),
            "reclaimable_cache_size" to StorageMaintenanceService.formatBytes(snap.reclaimableCacheBytes),
            "coil_cache_limit_mb" to snap.coilCacheLimitMb,
            "labeled_images" to snap.labeledImageCount,
            "total_db_rows" to snap.totalImageRows,
            "task_count" to snap.taskCount,
            "custom_skill_count" to snap.customSkillCount,
            "invalid_local_records" to snap.invalidLocalRecordCount,
            "ghost_cleared_records" to snap.ghostClearedRecordCount,
            "failed_records" to snap.failedRecordCount,
            "orphan_origin_backup_entries" to snap.orphanOriginBackupCount,
            "tip" to "可前往「设置 → 存储、清理与备份 → 数据体检与分项清理」按项释放缓存与脏数据（不会删除相册原图）。"
        )
        val summary = "应用共占 ${StorageMaintenanceService.formatBytes(snap.totalAppBytes)}" +
            "（模型 ${StorageMaintenanceService.formatBytes(snap.modelsBytes)} · 缓存 ${StorageMaintenanceService.formatBytes(snap.cacheBytes)} · 脏记录 ${snap.totalDirtyRecordCount} 条）"
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_INSPECT_STORAGE,
                displayName = "体检应用存储与脏数据",
                summary = summary
            )
        )
    }

    private suspend fun runNormalizeTaxonomy(args: JsonObject): ToolCallOutput {
        val dryRun = args.optBool("dry_run", true)
        val cfg = configRepository.loadConfig()
        val counts = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        val detPlan = TaxonomyNormalizer.buildDeterministicPlan(counts, maxDepth = cfg.subcategoryDepth.coerceIn(1, 3))
        val mergeSamples = detPlan.merges.take(8).map { "${it.fromPath} → ${it.toPath}" }
        val payload = mapOf(
            "ok" to true,
            "dry_run" to dryRun,
            "unique_paths" to counts.size,
            "deterministic_merge_count" to detPlan.merges.size,
            "sample_merges" to mergeSamples
        )
        if (dryRun) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(payload),
                record = AgentToolExecutionRecord(
                    toolName = TOOL_NORMALIZE_TAXONOMY,
                    displayName = "预览分类规范化",
                    summary = "扫描 ${counts.size} 条路径，检出 ${detPlan.merges.size} 组可合并分类"
                )
            )
        }
        val plan = PendingActionPlan(
            toolName = TOOL_NORMALIZE_TAXONOMY,
            title = "全库分类规范化计划",
            summary = "扫描全库 ${counts.size} 条分类路径，执行确定性合并与 AI 语义归并（仅更新库内分类，不移动原文件）。",
            riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
            affectedCount = detPlan.merges.size,
            previewLines = mergeSamples.ifEmpty { listOf("将结合当前 AI 引擎进一步检测近义/中英重复分类") },
            argumentsJson = gson.toJson(mapOf("dry_run" to false))
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload + ("status" to "awaiting_user_confirmation")),
            record = AgentToolExecutionRecord(TOOL_NORMALIZE_TAXONOMY, "生成分类规范化计划", "已生成规范化计划（预检 ${detPlan.merges.size} 组），等待确认"),
            pendingPlan = plan
        )
    }

    private suspend fun buildTransformTagsPlan(args: JsonObject): ToolCallOutput {
        val mode = args.optStr("target_mode").ifBlank { TaskManagerService.TAG_TRANSFORM_ZH }
        val filterNoise = args.optBool("filter_noise_tags", true)
        val total = resultDao.getAllCompletedLabeledResults().size
        val modeLabel = when (mode) {
            TaskManagerService.TAG_TRANSFORM_BILINGUAL -> "中英双语标签"
            TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN -> "无损还原原始标签"
            else -> "全库标签中文化"
        }
        val plan = PendingActionPlan(
            toolName = TOOL_TRANSFORM_TAGS,
            title = "$modeLabel 计划",
            summary = "将对全库 $total 张已标图片执行「$modeLabel」${if (filterNoise && mode != TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN) "并清理常见水标签" else ""}（自动保留原标签备份，可随时还原）。",
            riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
            affectedCount = total,
            previewLines = listOf("模式：$modeLabel", "水标签过滤：${if (filterNoise) "开启" else "关闭"}", "覆盖范围：$total 张已标图"),
            argumentsJson = gson.toJson(mapOf("target_mode" to mode, "filter_noise_tags" to filterNoise))
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(mapOf("ok" to true, "status" to "awaiting_user_confirmation", "affected_count" to total)),
            record = AgentToolExecutionRecord(TOOL_TRANSFORM_TAGS, "生成标签转换计划", "已生成「$modeLabel」计划（覆盖 $total 张）"),
            pendingPlan = plan
        )
    }

    private suspend fun buildBatchEditLabelsPlan(args: JsonObject): ToolCallOutput {
        val matches = filterEntities(args, defaultLimit = 50, maxLimit = 200)
        if (matches.isEmpty()) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "按当前筛选条件未命中任何图片")),
                record = AgentToolExecutionRecord(TOOL_BATCH_EDIT_LABELS, "生成批量改标签计划", "未命中符合条件的图片", ok = false)
            )
        }
        val addTags = args.optStringList("add_tags")
        val removeTags = args.optStringList("remove_tags")
        val newCat = args.optStr("new_category").trim()
        val newSub = args.optStr("new_subcategory").trim()
        val changes = buildList {
            if (newCat.isNotBlank()) add("主分类 → $newCat")
            if (newSub.isNotBlank()) add("子分类 → $newSub")
            if (addTags.isNotEmpty()) add("新增标签：${addTags.joinToString("、")}")
            if (removeTags.isNotEmpty()) add("移除标签：${removeTags.joinToString("、")}")
        }
        val plan = PendingActionPlan(
            toolName = TOOL_BATCH_EDIT_LABELS,
            title = "批量修改标签/分类（${matches.size} 张）",
            summary = changes.joinToString(" · ").ifBlank { "更新命中图片的标签元数据" },
            riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
            affectedCount = matches.size,
            previewLines = matches.take(4).map { "${it.imagePath.substringAfterLast('/')} (${it.category ?: "未分类"})" },
            previewImagePaths = matches.take(8).map { it.imagePath },
            argumentsJson = args.toString()
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(mapOf("ok" to true, "status" to "awaiting_user_confirmation", "matched_count" to matches.size)),
            record = AgentToolExecutionRecord(
                TOOL_BATCH_EDIT_LABELS,
                "生成批量改标签计划",
                "命中 ${matches.size} 张图片，已生成待确认修改计划",
                previewImagePaths = plan.previewImagePaths
            ),
            pendingPlan = plan
        )
    }

    private suspend fun buildOrganizePlan(args: JsonObject): ToolCallOutput {
        val matches = filterEntities(args, defaultLimit = 300, maxLimit = 1000)
        if (matches.isEmpty()) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未找到可归档整理的已打标图片")),
                record = AgentToolExecutionRecord(TOOL_PLAN_ORGANIZE, "生成文件归档计划", "未命中可归档图片", ok = false)
            )
        }
        val cfg = configRepository.loadConfig()
        val targetRoot = args.optStr("target_root_dir").trim().ifBlank { cfg.albumsRoot.ifBlank { "AI相册整理" } }
        val moveMode = args.optStr("move_mode").takeIf { it == "copy" || it == "move" } ?: "copy"
        val depth = args.optInt("subcategory_depth", cfg.subcategoryDepth).coerceIn(1, 3)
        val modeLabel = if (moveMode == "move") "移动原文件" else "安全复制（保留原图）"
        val sampleLines = matches.take(4).map { e ->
            val catPath = listOfNotNull(e.category, e.subcategory?.takeIf { it.isNotBlank() }).joinToString("/")
            "${e.imagePath.substringAfterLast('/')} → $targetRoot/$catPath"
        }
        val normalizedArgs = JsonObject().apply {
            args.entrySet().forEach { (k, v) -> add(k, v) }
            addProperty("target_root_dir", targetRoot)
            addProperty("move_mode", moveMode)
            addProperty("subcategory_depth", depth)
        }
        val plan = PendingActionPlan(
            toolName = TOOL_PLAN_ORGANIZE,
            title = "文件归档整理计划（${matches.size} 张）",
            summary = "$modeLabel · 目标目录「$targetRoot」· 最多 $depth 级子分类目录（先自动规范化分类路径）。",
            riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
            affectedCount = matches.size,
            previewLines = sampleLines,
            previewImagePaths = matches.take(8).map { it.imagePath },
            argumentsJson = normalizedArgs.toString()
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(
                mapOf(
                    "ok" to true,
                    "status" to "awaiting_user_confirmation",
                    "matched_count" to matches.size,
                    "target_root_dir" to targetRoot,
                    "move_mode" to moveMode
                )
            ),
            record = AgentToolExecutionRecord(
                TOOL_PLAN_ORGANIZE,
                "生成文件归档计划",
                "已为 ${matches.size} 张图片生成归档预览（等待用户确认）",
                previewImagePaths = plan.previewImagePaths
            ),
            pendingPlan = plan
        )
    }

    /**
     * 模糊解析本机或 AList 目录路径：支持直接路径、Pictures/DCIM/Download 相对路径以及目录关键词匹配
     */
    private suspend fun resolveFolderPathFuzzy(rawInput: String, localOnly: Boolean = false): String? {
        val cleaned = rawInput.trim().trim('"', '\'', '「', '」')
        if (cleaned.isBlank()) return null

        if (cleaned.startsWith("alist://")) {
            return if (localOnly) null else cleaned
        }
        val direct = java.io.File(cleaned)
        if (direct.exists() && direct.isDirectory) return direct.absolutePath

        val extRoot = android.os.Environment.getExternalStorageDirectory().absolutePath
        val relCandidates = listOf(
            "$extRoot/${cleaned.trimStart('/')}",
            "$extRoot/Pictures/${cleaned.trimStart('/')}",
            "$extRoot/DCIM/${cleaned.trimStart('/')}",
            "$extRoot/Download/${cleaned.trimStart('/')}"
        )
        relCandidates.forEach { cand ->
            val f = java.io.File(cand)
            if (f.exists() && f.isDirectory) return f.absolutePath
        }

        val needle = cleaned.lowercase()
        val groups = runCatching { taskRepository.getPhotoFolderGroupsForTagging() }.getOrDefault(emptyList())
        val matchedGroup = groups
            .filter { !localOnly || !it.folderPath.startsWith("alist://") }
            .firstOrNull { g ->
                g.folderPath.lowercase().endsWith("/$needle") ||
                    g.folderPath.substringAfterLast('/').lowercase() == needle
            }
            ?: groups
                .filter { !localOnly || !it.folderPath.startsWith("alist://") }
                .firstOrNull { g ->
                    g.folderPath.lowercase().contains(needle) || g.displayName.lowercase().contains(needle)
                }
        if (matchedGroup != null) return matchedGroup.folderPath

        // 兜底在常用存储根目录向下 2 层按目录名模糊查找
        val searchRoots = listOf(
            java.io.File(extRoot, "Pictures"),
            java.io.File(extRoot, "DCIM"),
            java.io.File(extRoot, "Download"),
            java.io.File(extRoot)
        )
        for (root in searchRoots) {
            if (!root.exists() || !root.isDirectory) continue
            val hit = root.walkTopDown().maxDepth(2)
                .firstOrNull { it.isDirectory && !it.name.startsWith(".") && it.name.lowercase().contains(needle) }
            if (hit != null) return hit.absolutePath
        }
        return null
    }

    private suspend fun runNavigateToAlbum(args: JsonObject): ToolCallOutput {
        val targetType = args.optStr("target_type").trim().lowercase().ifBlank { "folder" }
        val keyword = args.optStr("path_or_keyword").trim()
        if (keyword.isBlank()) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "请提供要跳转的目录名、图片名或搜索关键词")),
                record = AgentToolExecutionRecord(TOOL_NAVIGATE_TO_ALBUM, "定位路径跳转", "缺少跳转关键词", ok = false)
            )
        }

        when (targetType) {
            "search" -> {
                val action = AgentNavigationAction(
                    actionType = "search",
                    label = "前往搜索：$keyword",
                    searchQuery = keyword
                )
                return ToolCallOutput(
                    llmResultJson = gson.toJson(mapOf("ok" to true, "target_type" to "search", "query" to keyword)),
                    record = AgentToolExecutionRecord(
                        toolName = TOOL_NAVIGATE_TO_ALBUM,
                        displayName = "生成搜索跳转",
                        summary = "已生成「前往搜索：$keyword」直达按钮",
                        navigationActions = listOf(action)
                    )
                )
            }

            "image" -> {
                val directFile = java.io.File(keyword)
                val matchedPaths = mutableListOf<String>()
                if (directFile.exists() && directFile.isFile) {
                    matchedPaths.add(directFile.absolutePath)
                } else {
                    val needle = keyword.lowercase()
                    val all = resultDao.getAllImages()
                    all.filter { e ->
                        e.imagePath.lowercase().contains(needle) ||
                            (e.category ?: "").lowercase().contains(needle) ||
                            (e.subcategory ?: "").lowercase().contains(needle) ||
                            (e.description ?: "").lowercase().contains(needle) ||
                            (e.tagsJson ?: "").lowercase().contains(needle)
                    }.take(4).forEach { matchedPaths.add(it.imagePath) }
                }
                if (matchedPaths.isEmpty()) {
                    val fallbackSearch = AgentNavigationAction(
                        actionType = "search",
                        label = "去搜索页找：$keyword",
                        searchQuery = keyword
                    )
                    return ToolCallOutput(
                        llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未直接匹配到「$keyword」对应的图片，已提供搜索页直达按钮")),
                        record = AgentToolExecutionRecord(
                            toolName = TOOL_NAVIGATE_TO_ALBUM,
                            displayName = "定位图片路径",
                            summary = "未精确命中图片，已生成搜索直达入口",
                            ok = true,
                            navigationActions = listOf(fallbackSearch)
                        )
                    )
                }
                val first = matchedPaths.first()
                val dir = first.substringBeforeLast('/', "")
                val name = first.substringAfterLast('/')
                val actions = buildList {
                    if (dir.isNotBlank()) {
                        add(
                            AgentNavigationAction(
                                actionType = "folder",
                                label = "在相册中定位：$name",
                                targetPath = dir,
                                highlightImageName = name
                            )
                        )
                    }
                    add(
                        AgentNavigationAction(
                            actionType = "image",
                            label = "直接查看大图：$name",
                            targetPath = first
                        )
                    )
                }
                return ToolCallOutput(
                    llmResultJson = gson.toJson(
                        mapOf(
                            "ok" to true,
                            "target_type" to "image",
                            "matched_count" to matchedPaths.size,
                            "primary_path" to first,
                            "parent_folder" to dir
                        )
                    ),
                    record = AgentToolExecutionRecord(
                        toolName = TOOL_NAVIGATE_TO_ALBUM,
                        displayName = "定位图片并生成跳转",
                        summary = "已定位「$name」（位于 ${dir.substringAfterLast('/')}），可点击下方按钮直达",
                        previewImagePaths = matchedPaths,
                        navigationActions = actions
                    )
                )
            }

            else -> {
                val resolved = resolveFolderPathFuzzy(keyword, localOnly = false)
                if (resolved == null) {
                    val fallback = AgentNavigationAction(
                        actionType = "search",
                        label = "在搜索页查找：$keyword",
                        searchQuery = keyword
                    )
                    return ToolCallOutput(
                        llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未找到名称包含「$keyword」的相册目录")),
                        record = AgentToolExecutionRecord(
                            toolName = TOOL_NAVIGATE_TO_ALBUM,
                            displayName = "定位相册目录",
                            summary = "未找到目录「$keyword」，已提供搜索直达按钮",
                            ok = false,
                            navigationActions = listOf(fallback)
                        )
                    )
                }
                val shortName = resolved.trimEnd('/').substringAfterLast('/').ifBlank { resolved }
                val action = AgentNavigationAction(
                    actionType = "folder",
                    label = "跳转到目录：$shortName",
                    targetPath = resolved
                )
                return ToolCallOutput(
                    llmResultJson = gson.toJson(mapOf("ok" to true, "target_type" to "folder", "resolved_path" to resolved)),
                    record = AgentToolExecutionRecord(
                        toolName = TOOL_NAVIGATE_TO_ALBUM,
                        displayName = "定位目录并生成跳转",
                        summary = "已匹配目录：$resolved（点击下方按钮直达）",
                        navigationActions = listOf(action)
                    )
                )
            }
        }
    }

    private suspend fun runAnalyzeFolderStorage(args: JsonObject): ToolCallOutput {
        val rawFolder = args.optStr("folder_path").trim()
        val limit = args.optInt("limit", 6).coerceIn(1, 15)

        if (rawFolder.isNotBlank()) {
            val resolved = resolveFolderPathFuzzy(rawFolder, localOnly = true)
                ?: return ToolCallOutput(
                    llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未找到本机文件夹：$rawFolder")),
                    record = AgentToolExecutionRecord(TOOL_ANALYZE_FOLDER_STORAGE, "分析文件夹空间", "未找到本机目录：$rawFolder", ok = false)
                )
            val analysis = imageTransformService.analyzeFolderStorage(resolved, recursive = true)
            val totalStr = ImageTransformService.formatBytesShort(analysis.totalBytes)
            val jxlSaveStr = ImageTransformService.formatBytesShort(analysis.estimatedJxlSavedBytes)
            val avifSaveStr = ImageTransformService.formatBytesShort(analysis.estimatedAvifSavedBytes)
            val payload = mapOf(
                "ok" to true,
                "folder_path" to analysis.folderPath,
                "image_count" to analysis.totalImageCount,
                "total_size" to totalStr,
                "total_bytes" to analysis.totalBytes,
                "animated_gif_count" to analysis.animatedGifCount,
                "formats" to analysis.formatBreakdown.map {
                    mapOf("format" to it.format, "count" to it.count, "size" to ImageTransformService.formatBytesShort(it.totalBytes))
                },
                "estimated_jxl_savings" to jxlSaveStr,
                "estimated_avif_savings" to avifSaveStr
            )
            return ToolCallOutput(
                llmResultJson = gson.toJson(payload),
                record = AgentToolExecutionRecord(
                    toolName = TOOL_ANALYZE_FOLDER_STORAGE,
                    displayName = "分析目录空间占用",
                    summary = "${java.io.File(resolved).name} 共 ${analysis.totalImageCount} 张 ($totalStr)，转 JXL 预计省 $jxlSaveStr / 转 AVIF 预计省 $avifSaveStr",
                    navigationActions = listOf(
                        AgentNavigationAction("folder", "打开目录：${java.io.File(resolved).name}", resolved)
                    )
                )
            )
        }

        // 未指定目录时，自动扫描本机相册分组并按体积降序排行
        val groups = runCatching { taskRepository.getPhotoFolderGroupsForTagging() }.getOrDefault(emptyList())
            .filter { !it.folderPath.startsWith("alist://") }
            .distinctBy { it.folderPath }
            .take(25)

        val analyses = groups.mapNotNull { g ->
            runCatching { imageTransformService.analyzeFolderStorage(g.folderPath, recursive = false) }.getOrNull()
        }.filter { it.totalImageCount > 0 }
            .sortedByDescending { it.totalBytes }
            .take(limit)

        val payload = mapOf(
            "ok" to true,
            "folder_count" to analyses.size,
            "top_folders" to analyses.map { a ->
                mapOf(
                    "folder_path" to a.folderPath,
                    "name" to java.io.File(a.folderPath).name,
                    "image_count" to a.totalImageCount,
                    "total_size" to ImageTransformService.formatBytesShort(a.totalBytes),
                    "top_formats" to a.formatBreakdown.take(3).joinToString(", ") { "${it.format}:${it.count}张(${ImageTransformService.formatBytesShort(it.totalBytes)})" },
                    "est_jxl_save" to ImageTransformService.formatBytesShort(a.estimatedJxlSavedBytes),
                    "est_avif_save" to ImageTransformService.formatBytesShort(a.estimatedAvifSavedBytes)
                )
            }
        )
        val topNavs = analyses.take(3).map { a ->
            AgentNavigationAction("folder", "打开：${java.io.File(a.folderPath).name}", a.folderPath)
        }
        val topSummary = analyses.firstOrNull()?.let {
            "空间占用最高：${java.io.File(it.folderPath).name}（${it.totalImageCount} 张 · ${ImageTransformService.formatBytesShort(it.totalBytes)}，转 JXL 约省 ${ImageTransformService.formatBytesShort(it.estimatedJxlSavedBytes)}）"
        } ?: "未检测到占空间较大的本机相册目录"
        return ToolCallOutput(
            llmResultJson = gson.toJson(payload),
            record = AgentToolExecutionRecord(
                toolName = TOOL_ANALYZE_FOLDER_STORAGE,
                displayName = "扫描空间占用排行",
                summary = topSummary,
                navigationActions = topNavs
            )
        )
    }

    private suspend fun buildConvertFolderPlan(args: JsonObject): ToolCallOutput {
        val rawFolder = args.optStr("folder_path").trim()
        val resolved = resolveFolderPathFuzzy(rawFolder, localOnly = true)
            ?: return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未找到本机目录「$rawFolder」，请先调用 list_photo_folders 或 analyze_folder_storage 确认路径")),
                record = AgentToolExecutionRecord(TOOL_CONVERT_FOLDER_IMAGES, "生成批量转格式计划", "未找到本机目录：$rawFolder", ok = false)
            )
        val fmt = TargetImageFormat.fromString(args.optStr("target_format")) ?: TargetImageFormat.JXL
        val quality = args.optInt("quality", fmt.defaultQuality).coerceIn(50, 100)
        val maxSide = args.optInt("max_side", 0).coerceAtLeast(0)
        val replaceOriginal = args.optBool("replace_original", false)
        val recursive = args.optBool("recursive", true)

        val analysis = imageTransformService.analyzeFolderStorage(resolved, recursive = recursive)
        if (analysis.totalImageCount <= 0) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "该目录下没有可转换的图片")),
                record = AgentToolExecutionRecord(TOOL_CONVERT_FOLDER_IMAGES, "生成批量转格式计划", "目录下无图片", ok = false)
            )
        }

        val estSaved = when (fmt) {
            TargetImageFormat.JXL -> analysis.estimatedJxlSavedBytes
            TargetImageFormat.AVIF -> analysis.estimatedAvifSavedBytes
            else -> (analysis.estimatedJxlSavedBytes * 0.7f).toLong()
        }
        val normalizedArgs = JsonObject().apply {
            addProperty("folder_path", resolved)
            addProperty("target_format", fmt.ext)
            addProperty("quality", quality)
            addProperty("max_side", maxSide)
            addProperty("replace_original", replaceOriginal)
            addProperty("recursive", recursive)
            addProperty("skip_if_not_smaller", true)
        }
        val samplePaths = runCatching {
            val dir = java.io.File(resolved)
            (if (recursive) dir.walkTopDown().maxDepth(4) else dir.listFiles()?.asSequence().orEmpty())
                .filter { it.isFile && !it.name.startsWith(".") && SupportedImageFormats.isSupportedImageName(it.name) }
                .sortedByDescending { it.length() }
                .take(16)
                .map { it.absolutePath }
                .toList()
        }.getOrDefault(emptyList())
        val modeLabel = if (replaceOriginal) "替换原图释放空间（保留原修改时间与 AI 标签）" else "安全另存副本（保留原图）"
        val previewLines = buildList {
            add("目录：$resolved（共 ${analysis.totalImageCount} 张，当前 ${ImageTransformService.formatBytesShort(analysis.totalBytes)}）")
            add("目标格式：${fmt.displayName} · 画质 Q$quality" + if (maxSide > 0) " · 限长边 ${maxSide}px" else "")
            add("写入策略：$modeLabel · 未变小自动跳过")
            if (estSaved > 0L) add("预估可节省空间：约 ${ImageTransformService.formatBytesShort(estSaved)}（JXL / WebP / GIF 支持保留动图多帧）")
        }
        val plan = PendingActionPlan(
            toolName = TOOL_CONVERT_FOLDER_IMAGES,
            title = "批量转换为 ${fmt.shortLabel}（${java.io.File(resolved).name}）",
            summary = "扫描 ${analysis.totalImageCount} 张图片（${ImageTransformService.formatBytesShort(analysis.totalBytes)}），$modeLabel。",
            riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
            affectedCount = analysis.totalImageCount,
            previewLines = previewLines,
            previewImagePaths = samplePaths,
            argumentsJson = normalizedArgs.toString()
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(
                mapOf(
                    "ok" to true,
                    "status" to "awaiting_user_confirmation",
                    "folder_path" to resolved,
                    "target_format" to fmt.ext,
                    "image_count" to analysis.totalImageCount,
                    "current_size" to ImageTransformService.formatBytesShort(analysis.totalBytes),
                    "estimated_saved" to ImageTransformService.formatBytesShort(estSaved),
                    "replace_original" to replaceOriginal
                )
            ),
            record = AgentToolExecutionRecord(
                toolName = TOOL_CONVERT_FOLDER_IMAGES,
                displayName = "生成批量转 ${fmt.shortLabel} 计划",
                summary = "已为「${java.io.File(resolved).name}」(${analysis.totalImageCount} 张) 生成转 ${fmt.shortLabel} 计划（等待确认）",
                navigationActions = listOf(AgentNavigationAction("folder", "查看目录：${java.io.File(resolved).name}", resolved))
            ),
            pendingPlan = plan
        )
    }

    private suspend fun buildEditImageTransformPlan(args: JsonObject): ToolCallOutput {
        val rawImg = args.optStr("image_path").trim()
        val directFile = java.io.File(rawImg)
        val resolvedPath = if (directFile.exists() && directFile.isFile) {
            directFile.absolutePath
        } else {
            val needle = rawImg.lowercase()
            resultDao.getAllImages()
                .firstOrNull { !it.imagePath.startsWith("alist://") && it.imagePath.lowercase().contains(needle) }
                ?.imagePath
        }
        if (resolvedPath.isNullOrBlank()) {
            return ToolCallOutput(
                llmResultJson = gson.toJson(mapOf("ok" to false, "error" to "未找到对应的本机图片：$rawImg")),
                record = AgentToolExecutionRecord(TOOL_EDIT_IMAGE_TRANSFORM, "生成单图处理计划", "未找到图片：$rawImg", ok = false)
            )
        }
        val rot = args.optInt("rotate_degrees", 0)
        val flipH = args.optBool("flip_horizontal", false)
        val crop = CropAspectPreset.fromKey(args.optStr("crop_aspect"))
        val filter = ImageFilterPreset.fromKey(args.optStr("filter_preset"))
        val maxSide = args.optInt("max_side", 0).coerceAtLeast(0)
        val replaceOriginal = args.optBool("replace_original", false)
        val hasVisual = rot % 360 != 0 || flipH || crop != CropAspectPreset.ORIGINAL || filter != ImageFilterPreset.NONE || maxSide > 0
        val fmt = TargetImageFormat.fromString(args.optStr("target_format"))
            ?: if (hasVisual) TargetImageFormat.KEEP_ORIGINAL else TargetImageFormat.JXL
        val resolvedFmt = TargetImageFormat.resolveForSource(fmt, java.io.File(resolvedPath).extension)
        val quality = args.optInt("quality", resolvedFmt.defaultQuality).coerceIn(50, 100)

        val normalizedArgs = JsonObject().apply {
            addProperty("image_path", resolvedPath)
            addProperty("target_format", if (fmt == TargetImageFormat.KEEP_ORIGINAL) "keep" else fmt.ext)
            addProperty("quality", quality)
            addProperty("rotate_degrees", rot)
            addProperty("flip_horizontal", flipH)
            addProperty("crop_aspect", crop.key)
            addProperty("filter_preset", filter.key)
            addProperty("max_side", maxSide)
            addProperty("replace_original", replaceOriginal)
        }
        val fileName = java.io.File(resolvedPath).name
        val ops = buildList {
            add(if (fmt == TargetImageFormat.KEEP_ORIGINAL) "保持原格式(${resolvedFmt.shortLabel})" else "格式 ${fmt.shortLabel} (Q$quality)")
            if (rot % 360 != 0) add("旋转 ${rot}°")
            if (flipH) add("水平翻转")
            if (crop != CropAspectPreset.ORIGINAL) add("裁剪 ${crop.label}")
            if (filter != ImageFilterPreset.NONE) add("滤镜 ${filter.label}")
            if (maxSide > 0) add("限长边 ${maxSide}px")
            add(if (replaceOriginal) "替换原图" else "另存副本")
        }
        val plan = PendingActionPlan(
            toolName = TOOL_EDIT_IMAGE_TRANSFORM,
            title = "单图编辑与转码：$fileName",
            summary = ops.joinToString(" · "),
            riskLevel = AlbumToolRiskLevel.FILE_OPERATION,
            affectedCount = 1,
            previewLines = listOf("源文件：$resolvedPath", "操作：${ops.joinToString(" / ")}"),
            previewImagePaths = listOf(resolvedPath),
            argumentsJson = normalizedArgs.toString()
        )
        return ToolCallOutput(
            llmResultJson = gson.toJson(mapOf("ok" to true, "status" to "awaiting_user_confirmation", "image_path" to resolvedPath, "ops" to ops)),
            record = AgentToolExecutionRecord(
                toolName = TOOL_EDIT_IMAGE_TRANSFORM,
                displayName = "生成单图编辑/转码计划",
                summary = "已为 $fileName 生成处理计划（等待确认）",
                previewImagePaths = listOf(resolvedPath)
            ),
            pendingPlan = plan
        )
    }

    private suspend fun filterEntities(
        args: JsonObject,
        defaultLimit: Int,
        maxLimit: Int
    ): List<ImageResultEntity> {
        val query = args.optStr("query").trim().lowercase()
        val category = args.optStr("category").trim().lowercase()
        val tag = args.optStr("tag").trim().lowercase()
        val excludeCategory = args.optStr("exclude_category").trim().lowercase()
        val maxNsfw = args.optDouble("max_nsfw", 1.1).toFloat()
        val onlyUnorganized = args.optBool("only_unorganized", false)
        val limit = args.optInt("limit", defaultLimit).coerceIn(1, maxLimit)

        val all = resultDao.getAllCompletedLabeledResults()
        return all.asSequence().filter { e ->
            if (onlyUnorganized && e.organized) return@filter false
            if (maxNsfw <= 1.0f && (e.nsfw ?: 0f) > maxNsfw) return@filter false
            val catLower = (e.category ?: "").lowercase()
            if (category.isNotBlank() && !catLower.contains(category)) return@filter false
            if (excludeCategory.isNotBlank() && catLower.contains(excludeCategory)) return@filter false
            val tags = parseEntityTags(e.tagsJson)
            if (tag.isNotBlank() && tags.none { it.lowercase().contains(tag) }) return@filter false
            if (query.isNotBlank()) {
                val hay = buildString {
                    append(catLower).append(' ')
                    append((e.subcategory ?: "").lowercase()).append(' ')
                    append((e.description ?: "").lowercase()).append(' ')
                    append(e.imagePath.substringAfterLast('/').lowercase()).append(' ')
                    append(tags.joinToString(" ").lowercase())
                }
                val terms = query.split(' ', ',', '，', '、').filter { it.isNotBlank() }
                if (terms.none { it in hay }) return@filter false
            }
            true
        }.take(limit).toList()
    }

    private fun parseEntityTags(tagsJson: String?): List<String> {
        if (tagsJson.isNullOrBlank()) return emptyList()
        return runCatching {
            gson.fromJson(tagsJson, Array<String>::class.java).toList()
        }.getOrDefault(emptyList())
    }

    private fun JsonObject.optStr(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: ""

    private fun JsonObject.optInt(key: String, def: Int): Int =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asInt }.getOrNull() ?: def

    private fun JsonObject.optDouble(key: String, def: Double): Double =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asDouble }.getOrNull() ?: def

    private fun JsonObject.optBool(key: String, def: Boolean): Boolean =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean }.getOrNull() ?: def

    private fun JsonObject.optStringList(key: String): List<String> {
        val el: JsonElement = get(key) ?: return emptyList()
        return when {
            el.isJsonArray -> el.asJsonArray.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim() }.filter { it.isNotEmpty() }
            el.isJsonPrimitive -> el.asString.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }
}
