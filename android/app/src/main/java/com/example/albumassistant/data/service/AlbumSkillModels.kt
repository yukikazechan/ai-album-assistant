package com.example.albumassistant.data.service

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 相册工具安全权限分级：
 * - READ_ONLY: 只读查询/统计，Agent 可自动静默执行
 * - METADATA_WRITE: 标签/分类/任务创建类写操作，生成清晰摘要与确认卡
 * - FILE_OPERATION: 涉及文件移动/复制/目录整理的高危操作，强制可视化预览并由用户点击确认
 */
enum class AlbumToolRiskLevel(val label: String) {
    READ_ONLY("只读查询"),
    METADATA_WRITE("标签与任务"),
    FILE_OPERATION("文件整理（需确认）")
}

data class AlbumToolParam(
    val name: String,
    val type: String, // string | integer | number | boolean | array
    val description: String,
    val required: Boolean = false,
    val enumValues: List<String>? = null,
    val itemsType: String? = null
)

data class AlbumToolSpec(
    val name: String,
    val displayName: String,
    val description: String,
    val riskLevel: AlbumToolRiskLevel,
    val params: List<AlbumToolParam> = emptyList()
)

data class AgentToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

/**
 * AI 助手返回的直达跳转指令（一键跳转到指定相册文件夹、定位单张图片或带条件打开搜索页）
 */
data class AgentNavigationAction(
    val actionType: String, // "folder" | "image" | "search"
    val label: String,
    val targetPath: String = "",
    val highlightImageName: String? = null,
    val searchQuery: String? = null
)

data class AgentToolExecutionRecord(
    val toolName: String,
    val displayName: String,
    val summary: String,
    val ok: Boolean = true,
    val durationMs: Long = 0L,
    val previewImagePaths: List<String> = emptyList(),
    val navigationActions: List<AgentNavigationAction> = emptyList()
)

enum class PlanExecutionState {
    PENDING,
    EXECUTING,
    EXECUTED,
    CANCELLED,
    FAILED
}

/**
 * 高危/写操作的待确认执行计划卡（杜绝 Agent 黑盒改动用户相册）
 */
data class PendingActionPlan(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val title: String,
    val summary: String,
    val riskLevel: AlbumToolRiskLevel,
    val affectedCount: Int = 0,
    val previewLines: List<String> = emptyList(),
    val previewImagePaths: List<String> = emptyList(),
    val argumentsJson: String = "{}",
    val state: PlanExecutionState = PlanExecutionState.PENDING,
    val executionReceipt: String? = null,
    val spawnedTaskId: String? = null
)

/**
 * 可复用的 AI 相册技能（内置精选 + 用户自定义保存）
 */
data class AlbumSkill(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val subtitle: String,
    val promptTemplate: String,
    val badge: String = "内置技能",
    val iconKey: String = "sparkle", // cleanup | curate | tag | dedup | insight | custom
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class AgentChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val toolSteps: List<AgentToolExecutionRecord> = emptyList(),
    val previewImagePaths: List<String> = emptyList(),
    val navigationActions: List<AgentNavigationAction> = emptyList(),
    val pendingPlan: PendingActionPlan? = null,
    val engineLabel: String? = null,
    val isError: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
    val reasoningText: String? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val durationMs: Long = 0L,
    val requestPrompt: String? = null
) {
    val effectiveTotalTokens: Int
        get() = if (totalTokens > 0) totalTokens else (promptTokens + completionTokens).coerceAtLeast(0)
}

@Singleton
class AlbumSkillStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PREFS_NAME = "album_assistant_skills_v2"
        private const val KEY_CUSTOM_SKILLS = "custom_skills_json"

        val BUILTIN_SKILLS: List<AlbumSkill> = listOf(
            AlbumSkill(
                id = "skill_cleanup_messy",
                title = "杂乱目录一键体检整理",
                subtitle = "扫描未打标文件夹，给出打标与归档计划",
                promptTemplate = "请先查看我的相册概览和所有目录情况，找出未打标或待整理图片最多的目录，给我一份清晰的整理建议；如果有明显待打标目录，帮我生成批量打标计划等待我确认。",
                badge = "推荐",
                iconKey = "cleanup",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_tag_health",
                title = "标签体检与一键中文化",
                subtitle = "诊断分类分裂与英文/水标签，一键治理",
                promptTemplate = "请分析我当前相册库的分类和标签健康度：检查是否存在相似/重复分类路径（先用 dry_run 预览），并查看英文标签比例，给出具体的规范化或中文化执行计划。",
                badge = "标签治理",
                iconKey = "tag",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_dedup_screenshots",
                title = "重复图与截图分拣助手",
                subtitle = "排查 MD5 重复图与临时截图、二维码",
                promptTemplate = "请帮我扫描相册库中的重复图片（MD5 相同），并同时检索带有“截图”“文档”“聊天”或“二维码”特征的图片，汇总数量与可优化空间，方便我筛选清理。",
                badge = "省空间",
                iconKey = "dedup",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_smart_curate",
                title = "精选画册智能挑图",
                subtitle = "自动挑出动漫/摄影/美食高分佳作",
                promptTemplate = "请帮我从相册库中检索非敏感（nsfw<=0.3）的动漫插画、摄影或风景类精选图片（最多返回 12 张预览），并告诉我是否需要把它们加上“精选”标签或归档到统一画册目录。",
                badge = "智能挑图",
                iconKey = "curate",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_album_overview",
                title = "相册库全景洞察报告",
                subtitle = "各分类占比、高频标签与整理进度总览",
                promptTemplate = "请调用工具全面统计我的相册库，用简洁易懂的中文向我汇报：已打标与已整理进度、最主要的分类分布、高频标签 Top 10、敏感内容数量以及下一步整理建议。",
                badge = "全景报告",
                iconKey = "insight",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_locate_and_jump",
                title = "找图与路径直达导航",
                subtitle = "描述画面或目录名，AI 检索并一键跳转过去",
                promptTemplate = "请先列出我本地和网盘的相册目录，并结合搜索与导航工具，方便我直接说出想找的图片或文件夹名字后一键跳转到目标路径。",
                badge = "直达跳转",
                iconKey = "curate",
                isBuiltIn = true
            ),
            AlbumSkill(
                id = "skill_compress_jxl_avif",
                title = "空间瘦身：转 JXL / AVIF",
                subtitle = "排查体积最大文件夹，一键批量转码省空间",
                promptTemplate = "我的相册空间占用有点多，请先调用 analyze_folder_storage 扫描本机占用空间最大的相册文件夹和各格式占比，估算转成 JXL 或 AVIF 能省下多少 MB，并询问我是否需要为占用最高的文件夹生成批量转换计划。",
                badge = "格式省空间",
                iconKey = "dedup",
                isBuiltIn = true
            )
        )
    }

    private val gson = Gson()
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun listAllSkills(): List<AlbumSkill> {
        return BUILTIN_SKILLS + listCustomSkills()
    }

    fun listCustomSkills(): List<AlbumSkill> {
        val raw = prefs.getString(KEY_CUSTOM_SKILLS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            gson.fromJson(raw, Array<AlbumSkill>::class.java)?.toList().orEmpty()
                .map { it.copy(isBuiltIn = false) }
        }.getOrDefault(emptyList())
    }

    fun saveCustomSkill(title: String, subtitle: String, promptTemplate: String): AlbumSkill {
        val skill = AlbumSkill(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            title = title.trim().take(24),
            subtitle = subtitle.trim().ifBlank { promptTemplate.trim().take(28) }.take(40),
            promptTemplate = promptTemplate.trim(),
            badge = "我的技能",
            iconKey = "custom",
            isBuiltIn = false,
            createdAt = System.currentTimeMillis()
        )
        val updated = listOf(skill) + listCustomSkills()
        prefs.edit().putString(KEY_CUSTOM_SKILLS, gson.toJson(updated)).apply()
        return skill
    }

    fun saveCustomSkill(skill: AlbumSkill): AlbumSkill {
        val clean = skill.copy(
            id = skill.id.ifBlank { "custom_${UUID.randomUUID().toString().take(8)}" },
            title = skill.title.trim().take(24),
            subtitle = skill.subtitle.trim().ifBlank { skill.promptTemplate.trim().take(28) }.take(40),
            promptTemplate = skill.promptTemplate.trim(),
            isBuiltIn = false
        )
        val updated = listOf(clean) + listCustomSkills().filterNot { it.id == clean.id }
        prefs.edit().putString(KEY_CUSTOM_SKILLS, gson.toJson(updated)).apply()
        return clean
    }

    fun deleteCustomSkill(skillId: String) {
        val updated = listCustomSkills().filterNot { it.id == skillId }
        prefs.edit().putString(KEY_CUSTOM_SKILLS, gson.toJson(updated)).apply()
    }
}
