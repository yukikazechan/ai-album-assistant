package com.example.albumassistant.data.service

import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.local.entity.TaskEntity
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.ui.components.InlineSpan
import com.example.albumassistant.ui.components.MarkdownBlock
import com.example.albumassistant.ui.components.parseInlineMarkdown
import com.example.albumassistant.ui.components.parseMarkdownBlocks
import com.example.albumassistant.ui.screens.settings.AppConfig
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.0.0 深度打磨专项单元测试：
 * 1. JPEG XL (.jxl) 魔数探测与统一图片格式/MIME 白名单
 * 2. v2 备份配置脱敏与恢复时保留本机密钥
 * 3. v2 智能合并（保留较新有效记录 & 同 MD5 归一化）
 * 4. Excel 兼容 UTF-8 BOM CSV 转义与 Markdown 报告生成
 * 5. 孤儿原标签备份裁剪逻辑
 */
class V2DeepPolishTest {

    @Test
    fun `supported image formats cover jxl avif heic and map mime cleanly`() {
        assertTrue(SupportedImageFormats.isSupportedImageName("/storage/emulated/0/DCIM/sample.JXL"))
        assertTrue(SupportedImageFormats.isSupportedImageName("alist:///photo/test.jxl?sign=abc"))
        assertTrue(SupportedImageFormats.isSupportedImageName("photo.avif"))
        assertTrue(SupportedImageFormats.isSupportedImageName("photo.heic"))
        assertFalse(SupportedImageFormats.isSupportedImageName("readme.pdf"))

        assertEquals("image/jxl", SupportedImageFormats.mimeTypeForPath("/a/b/img.jxl"))
        assertEquals("image/avif", SupportedImageFormats.mimeTypeForExtension(".AVIF"))
        assertEquals("image/heic", SupportedImageFormats.mimeTypeForExtension("heic"))
    }

    @Test
    fun `jxl magic detection recognizes both bare codestream and isobmff container`() {
        val bareCodestream = byteArrayOf(0xFF.toByte(), 0x0A.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val container = byteArrayOf(
            0x00, 0x00, 0x00, 0x0C,
            'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
            0x0D, 0x0A, 0x87.toByte(), 0x0A
        )
        val htmlError = "<html><body>403 Forbidden</body></html>".toByteArray()

        assertTrue(ImageDecodeCompat.isJxl(bareCodestream))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(bareCodestream))
        assertTrue(ImageDecodeCompat.isJxl(container))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(container))
        assertFalse(ImageDecodeCompat.isJxl(htmlError))
        assertFalse(ImageDecodeCompat.isLikelyValidImageBytes(htmlError))
    }

    @Test
    fun `sanitizeAppConfig removes all secrets and restore preserves local secrets`() {
        val localCfg = AppConfig(
            apiKey = "sk-live-secret",
            alistPassword = "alist-secret-password",
            alistToken = "alist-live-token",
            apiProfiles = listOf(
                ApiProfile(
                    id = "p1",
                    name = "OpenAI",
                    provider = ApiProfile.PROVIDER_OPENAI,
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = "sk-profile-1",
                    modelName = "gpt-4o"
                ),
                ApiProfile(
                    id = "p2",
                    name = "Gemini",
                    provider = ApiProfile.PROVIDER_GEMINI,
                    baseUrl = "https://generativelanguage.googleapis.com",
                    apiKey = "AIza-secret",
                    modelName = "gemini-2.5-flash"
                )
            )
        )

        val sanitized = DatabaseBackupService.sanitizeAppConfig(localCfg)
        assertEquals("", sanitized.apiKey)
        assertEquals("", sanitized.alistPassword)
        assertEquals("", sanitized.alistToken)
        assertTrue(sanitized.apiProfiles.all { it.apiKey.isEmpty() })

        val importedModified = sanitized.copy(thumbSize = 512, moveMode = "move")
        val merged = DatabaseBackupService.mergeAppConfigPreservingLocalSecrets(
            current = localCfg,
            imported = importedModified,
            wasSanitized = true
        )
        assertEquals(512, merged.thumbSize)
        assertEquals("move", merged.moveMode)
        assertEquals("sk-live-secret", merged.apiKey)
        assertEquals("alist-secret-password", merged.alistPassword)
        assertEquals("alist-live-token", merged.alistToken)
        assertEquals("sk-profile-1", merged.apiProfiles.first { it.id == "p1" }.apiKey)
        assertEquals("AIza-secret", merged.apiProfiles.first { it.id == "p2" }.apiKey)
    }

    @Test
    fun `smart merge preserves newer labeled records and unifies same md5`() {
        val existing = listOf(
            ImageResultEntity(
                id = "1",
                taskId = "t1",
                imagePath = "/local/a.jxl",
                status = "completed",
                category = "插画",
                tagsJson = """["二次元","旧标签"]""",
                md5 = "md5-a",
                processedAt = "1000"
            ),
            ImageResultEntity(
                id = "2",
                taskId = "t1",
                imagePath = "/local/only_local.jpg",
                status = "completed",
                category = "摄影",
                tagsJson = """["夜景"]""",
                md5 = "md5-local",
                processedAt = "1500"
            )
        )
        val incoming = listOf(
            ImageResultEntity(
                id = "1b",
                taskId = "t2",
                imagePath = "/local/a.jxl",
                status = "completed",
                category = "动漫",
                tagsJson = """["二次元","新标签"]""",
                md5 = "md5-a",
                processedAt = "2000"
            ),
            ImageResultEntity(
                id = "3",
                taskId = "t2",
                imagePath = "/local/a_copy.jxl",
                status = "completed",
                category = "旧分类",
                tagsJson = """["旧"]""",
                md5 = "md5-a",
                processedAt = "1200"
            )
        )

        val merged = DatabaseBackupService.mergeImageResults(existing, incoming)
        assertEquals(3, merged.size)
        val a = merged.first { it.imagePath == "/local/a.jxl" }
        val aCopy = merged.first { it.imagePath == "/local/a_copy.jxl" }
        val onlyLocal = merged.first { it.imagePath == "/local/only_local.jpg" }
        assertEquals("动漫", a.category)
        assertEquals("动漫", aCopy.category) // same MD5 unified to latest
        assertEquals("摄影", onlyLocal.category) // local-only preserved
    }

    @Test
    fun `csv export includes utf8 bom and escapes commas quotes and newlines`() {
        val images = listOf(
            ImageResultEntity(
                id = "1",
                taskId = "t1",
                imagePath = "/Pictures/test, 1.jxl",
                status = "completed",
                category = "插画",
                subcategory = "二次元",
                tagsJson = """["少女","PT白底标签:隐藏","樱花"]""",
                description = "描述含\"引号\"\n与换行",
                confidence = 0.95f,
                nsfw = 0.05f,
                md5 = "abc123",
                organized = true,
                processedAt = "2026-11-22"
            )
        )
        val csv = DatabaseBackupService.buildCsvContent(images)
        assertTrue(csv.startsWith("\uFEFF图片路径,文件名,来源"))
        assertTrue(csv.contains("\"/Pictures/test, 1.jxl\""))
        assertTrue(csv.contains("少女 | 樱花"))
        assertFalse(csv.contains("PT白底标签"))
        assertTrue(csv.contains("\"描述含\"\"引号\"\"\n与换行\""))
    }

    @Test
    fun `markdown report summarizes categories tags duplicates and unorganized folders`() {
        val images = listOf(
            ImageResultEntity(
                id = "1",
                taskId = "t1",
                imagePath = "/Pictures/QQ/1.jxl",
                status = "completed",
                category = "动漫",
                tagsJson = """["初音","插画"]""",
                confidence = 0.9f,
                nsfw = 0.1f,
                md5 = "dup1",
                organized = false,
                processedAt = "100"
            ),
            ImageResultEntity(
                id = "2",
                taskId = "t1",
                imagePath = "/Pictures/WeiXin/1_copy.jxl",
                status = "completed",
                category = "动漫",
                tagsJson = """["初音"]""",
                confidence = 0.9f,
                nsfw = 0.1f,
                md5 = "dup1",
                organized = true,
                processedAt = "200"
            )
        )
        val tasks = listOf(
            TaskEntity(
                id = "t1",
                status = "COMPLETED",
                total = 2,
                processed = 2,
                successful = 2,
                failed = 0,
                percentage = 1f,
                currentBatch = 1,
                totalBatches = 1,
                startTime = "2026-11-22 09:00:00",
                error = null,
                configJson = "{}"
            )
        )
        val md = DatabaseBackupService.buildMarkdownReport(images, tasks, "2026-11-22 09:30:00")
        assertTrue(md.contains("# AI 相册助手 · 全库分析报告"))
        assertTrue(md.contains("| 1 | 动漫 | 2 | 100.0% |"))
        assertTrue(md.contains("`#初音` (2)"))
        assertTrue(md.contains("重复图片分组"))
        assertTrue(md.contains("/Pictures/QQ"))
    }

    @Test
    fun `pruneOrphanOriginEntries removes entries missing from database`() {
        val origin = mapOf(
            "/a.jpg" to listOf("1girl"),
            "/deleted.jpg" to listOf("landscape"),
            "/b.jxl" to listOf("cat")
        )
        val (kept, removed) = StorageMaintenanceService.pruneOrphanOriginEntries(
            originMap = origin,
            existingPaths = setOf("/a.jpg", "/b.jxl")
        )
        assertEquals(1, removed)
        assertEquals(setOf("/a.jpg", "/b.jxl"), kept.keys)
    }

    @Test
    fun `mnn mmap policy keeps models in ram on 12gb flagships and uses mmap on tight ram`() {
        val model08B = 720L * 1024L * 1024L
        val model2B = 1_386_694_140L
        val model4B = 2_845_946_907L
        val ram6G = 6L * 1024L * 1024L * 1024L
        val ram8G = 8L * 1024L * 1024L * 1024L
        val ram12G = 12L * 1024L * 1024L * 1024L
        val avail6G = 6L * 1024L * 1024L * 1024L
        val avail2G = 2L * 1024L * 1024L * 1024L

        assertFalse(LocalMnnVlmService.shouldUseMmapFor(model08B, ram8G))
        assertFalse(LocalMnnVlmService.shouldUseMmapFor(model08B, ram12G))
        assertTrue(LocalMnnVlmService.shouldUseMmapFor(model08B, ram6G))
        assertTrue(LocalMnnVlmService.shouldUseMmapFor(model2B, ram8G))
        // 12GB+ 旗舰（如天玑 9500）可用内存充裕时，2B/4B 直接驻留 LPDDR5X 内存消除磁盘缺页
        assertFalse(LocalMnnVlmService.shouldUseMmapFor(model2B, ram12G, avail6G))
        assertFalse(LocalMnnVlmService.shouldUseMmapFor(model4B, ram12G, avail6G))
        // 剩余内存紧张时自动开启 mmap 防止 OOM
        assertTrue(LocalMnnVlmService.shouldUseMmapFor(model4B, ram12G, avail2G))
    }

    @Test
    fun `storage snapshot sums cache breakdown including mnn mmap and defaults to 256mb cap`() {
        assertEquals(256, StorageMaintenanceService.DEFAULT_COIL_CACHE_LIMIT_MB)
        val snap = StorageHealthSnapshot(
            imageDiskCacheBytes = 120L * 1024L * 1024L,
            tempPreviewCacheBytes = 15L * 1024L * 1024L,
            mnnMmapCacheBytes = 850L * 1024L * 1024L,
            modelPartialCacheBytes = 50L * 1024L * 1024L
        )
        assertEquals((120L + 15L + 850L) * 1024L * 1024L, snap.cacheBytes)
        assertEquals((120L + 15L + 850L + 50L) * 1024L * 1024L, snap.reclaimableCacheBytes)
    }

    @Test
    fun `markdown block parser handles headings tables code blocks lists quotes and dividers`() {
        val sample = """
            ### 相册体检报告
            
            | 分类 | 数量 | 占比 |
            | --- | --- | --- |
            | **动漫** | 120 | 60% |
            | 摄影 | 80 | 40% |
            
            > 提示：优先整理 `/DCIM/Camera_2026` 目录。
            
            - 第一条建议
              - 子条目 `tag_name`
            - 第二条建议
            
            1. 打开任务页
            2. 确认执行计划
            
            ---
            
            ```json
            {"ok": true}
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(sample)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(3, (blocks[0] as MarkdownBlock.Heading).level)
        assertEquals("相册体检报告", (blocks[0] as MarkdownBlock.Heading).text)

        val table = blocks[1] as MarkdownBlock.Table
        assertEquals(listOf("分类", "数量", "占比"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals("**动漫**", table.rows[0][0])

        val quote = blocks[2] as MarkdownBlock.Quote
        assertTrue(quote.text.contains("/DCIM/Camera_2026"))

        val bullets = blocks[3] as MarkdownBlock.BulletList
        assertEquals(3, bullets.items.size)
        assertEquals(1, bullets.items[1].indentLevel)

        val ordered = blocks[4] as MarkdownBlock.OrderedList
        assertEquals(2, ordered.items.size)
        assertEquals("1.", ordered.items[0].first)

        assertTrue(blocks[5] is MarkdownBlock.Divider)

        val code = blocks[6] as MarkdownBlock.CodeBlock
        assertEquals("json", code.language)
        assertEquals("""{"ok": true}""", code.code)
    }

    @Test
    fun `markdown inline parser styles bold italic code links and preserves underscores in paths`() {
        val spans = parseInlineMarkdown(
            "共命中 **12 张**，路径 /DCIM/photo_2026_01.jxl，标签 `blue_eyes`，*重点* 与 ~~旧词~~ 和 [帮助](https://example.com)"
        )
        assertTrue(spans.any { it == InlineSpan.Bold("12 张") })
        assertTrue(spans.any { it == InlineSpan.Code("blue_eyes") })
        assertTrue(spans.any { it == InlineSpan.Italic("重点") })
        assertTrue(spans.any { it == InlineSpan.Strike("旧词") })
        assertTrue(spans.any { it == InlineSpan.Link("帮助", "https://example.com") })
        // Underscore inside path must remain plain text (not mangled into italic)
        assertTrue(spans.any { it is InlineSpan.Plain && it.text.contains("/DCIM/photo_2026_01.jxl") })
    }

    @Test
    fun `chat session archive round trips v2 object and legacy v1 array safely`() {
        val gson = Gson()
        val session = AgentChatSession(
            id = "sess_1",
            title = "整理杂乱目录",
            updatedAt = 2000L,
            messages = listOf(
                AgentChatMessage(id = "m1", isUser = true, text = "帮我整理相册"),
                AgentChatMessage(
                    id = "m2",
                    isUser = false,
                    text = "### 建议\n- 先打标 **Camera**",
                    toolSteps = listOf(
                        AgentToolExecutionRecord(
                            toolName = "get_album_overview",
                            displayName = "相册概览",
                            summary = "共 42 张",
                            ok = true
                        )
                    ),
                    pendingPlan = PendingActionPlan(
                        id = "plan_1",
                        toolName = "start_batch_tagging",
                        title = "批量打标",
                        summary = "待打标 10 张",
                        riskLevel = AlbumToolRiskLevel.METADATA_WRITE,
                        state = PlanExecutionState.PENDING
                    )
                )
            )
        )

        val v2Json = AlbumChatSessionStore.serializeSessions(gson, listOf(session))
        assertTrue(v2Json.trim().startsWith("{"))
        val restoredV2 = AlbumChatSessionStore.deserializeSessions(gson, v2Json)
        assertEquals(1, restoredV2.size)
        assertEquals(2, restoredV2[0].messages.size)
        assertEquals(PlanExecutionState.PENDING, restoredV2[0].messages[1].pendingPlan?.state)
        assertEquals(AlbumToolRiskLevel.METADATA_WRITE, restoredV2[0].messages[1].pendingPlan?.riskLevel)

        // Legacy v1 array JSON + missing optional collections should also deserialize cleanly
        val legacyV1 = """[{"id":"old_1","title":"旧会话","updatedAt":1000,"messages":[{"id":"u1","isUser":true,"text":"你好"}]}]"""
        val restoredV1 = AlbumChatSessionStore.deserializeSessions(gson, legacyV1)
        assertEquals(1, restoredV1.size)
        assertEquals("old_1", restoredV1[0].id)
        assertTrue(restoredV1[0].messages[0].toolSteps.isEmpty())
    }

    @Test
    fun `onnx splitBatchedOutput slices multi-image tensor evenly and guards mismatched sizes`() {
        val flat = floatArrayOf(0.1f, 0.9f, 0.2f, 0.8f, 0.3f, 0.7f)
        val rows = LocalOnnxClassifierService.splitBatchedOutput(flat, batchCount = 3)
        assertEquals(3, rows.size)
        assertEquals(0.1f, rows[0][0], 1e-5f)
        assertEquals(0.8f, rows[1][1], 1e-5f)
        assertEquals(0.7f, rows[2][1], 1e-5f)

        // Mismatched flat size returns empty list to trigger safe single-image fallback
        assertTrue(LocalOnnxClassifierService.splitBatchedOutput(floatArrayOf(1f, 2f, 3f), batchCount = 2).isEmpty())
    }

    @Test
    fun `agent protocol codec extracts token usage and reasoning across all providers`() {
        val openaiBody = """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "reasoning_content": "先检查未打标目录再汇总。",
                  "content": "已为你扫描完成，共有 **12 张**待整理。"
                }
              }],
              "usage": {"prompt_tokens": 320, "completion_tokens": 85, "total_tokens": 405}
            }
        """.trimIndent()
        val oai = AgentProtocolCodec.parseOpenAiChatResponse(openaiBody)
        assertEquals("已为你扫描完成，共有 **12 张**待整理。", oai.assistantText)
        assertEquals("先检查未打标目录再汇总。", oai.reasoningText)
        assertEquals(320, oai.usage.promptTokens)
        assertEquals(85, oai.usage.completionTokens)
        assertEquals(405, oai.usage.effectiveTotal)

        val geminiBody = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    {"thought": true, "text": "分析相册统计中"},
                    {"text": "当前共 88 张图片。"}
                  ]
                }
              }],
              "usageMetadata": {"promptTokenCount": 210, "candidatesTokenCount": 40, "thoughtsTokenCount": 30, "totalTokenCount": 280}
            }
        """.trimIndent()
        val gem = AgentProtocolCodec.parseGeminiResponse(geminiBody)
        assertEquals("当前共 88 张图片。", gem.assistantText)
        assertEquals("分析相册统计中", gem.reasoningText)
        assertEquals(210, gem.usage.promptTokens)
        assertEquals(70, gem.usage.completionTokens)
        assertEquals(280, gem.usage.effectiveTotal)

        val anthropicBody = """
            {
              "content": [
                {"type": "thinking", "thinking": "先查重"},
                {"type": "text", "text": "发现 3 组重复图。"}
              ],
              "usage": {"input_tokens": 150, "output_tokens": 55}
            }
        """.trimIndent()
        val ant = AgentProtocolCodec.parseAnthropicResponse(anthropicBody)
        assertEquals("发现 3 组重复图。", ant.assistantText)
        assertEquals("先查重", ant.reasoningText)
        assertEquals(205, ant.usage.effectiveTotal)

        val mnnOut = AgentProtocolCodec.parseLocalMnnToolOutput(
            "<think>先看下用户意图</think>本地离线回复完成。",
            setOf("get_album_overview")
        )
        assertEquals("本地离线回复完成。", mnnOut.assistantText)
        assertEquals("先看下用户意图", mnnOut.reasoningText)
    }

    @Test
    fun `chat session preserves custom title and exports markdown with token stats`() {
        val initial = AgentChatSession(
            id = "s_custom",
            title = "我的专属整理记录",
            updatedAt = 1000L,
            messages = listOf(AgentChatMessage(id = "u1", isUser = true, text = "查重")),
            isCustomTitle = true
        )
        val appended = initial.copy(
            title = "新对话",
            isCustomTitle = false,
            updatedAt = 2000L,
            messages = initial.messages + AgentChatMessage(
                id = "a1",
                isUser = false,
                text = "共发现 2 组重复图。",
                reasoningText = "对比 MD5 哈希",
                promptTokens = 120,
                completionTokens = 45,
                totalTokens = 165,
                durationMs = 1500L,
                engineLabel = "OpenAI · gpt-4o"
            )
        )
        val merged = AlbumChatSessionStore.upsertSessions(listOf(initial), appended)
        assertEquals("我的专属整理记录", merged[0].title)
        assertTrue(merged[0].isCustomTitle)
        assertEquals(165, merged[0].totalTokens)

        val md = AlbumChatSessionStore.exportSessionToMarkdown(merged[0])
        assertTrue(md.contains("# 我的专属整理记录"))
        assertTrue(md.contains("累计 Token：165"))
        assertTrue(md.contains("思考过程"))
        assertTrue(md.contains("共发现 2 组重复图。"))
    }

    @Test
    fun `sentencepiece lite tokenizer decodes protobuf segments cjk and falls back to utf8 bytes`() {
        val tok = SentencePieceLiteTokenizer.fromVocabForTest(
            listOf(
                Triple("<pad>", 0f, 3),
                Triple("<eos>", 0f, 3),
                Triple("<bos>", 0f, 3),
                Triple("<unk>", 0f, 2),
                Triple("\u2581this", -1.0f, 1),
                Triple("\u2581is", -1.1f, 1),
                Triple("\u2581猫", -1.2f, 1),
                Triple("咪", -1.3f, 1),
                Triple("<0xE7>", -10f, 6),
                Triple("<0x8B>", -10f, 6),
                Triple("<0x97>", -10f, 6)
            )
        )
        assertEquals(0, tok.padId)
        assertEquals(1, tok.eosId)

        val encoded = tok.encodeToFixedLength("This is 猫咪 狗", maxLength = 12)
        assertEquals(12, encoded.size)
        assertEquals(4L, encoded[0]) // ▁this (lowercased!)
        assertEquals(5L, encoded[1]) // ▁is
        assertEquals(6L, encoded[2]) // ▁猫
        assertEquals(7L, encoded[3]) // 咪
        // Must end active sequence with <eos>=1 and pad remainder with <pad>=0
        assertTrue(encoded.contains(1L))
        assertEquals(0L, encoded.last())
    }

    @Test
    fun `siglip2 zero shot engine merges custom tags and scores multi-label with google constants`() {
        val rules = OnnxTagRulesConfig(
            sharedTagPool = listOf("赛博霓虹夜景"),
            blockedTags = listOf("建筑地标"),
            customAliases = mapOf("猫咪" to "喵星人")
        )
        val concepts = Siglip2ZeroShotEngine.buildActiveConcepts(rules)
        assertTrue(concepts.any { it.displayTag == "赛博霓虹夜景" && it.isCustom })

        val dim = 4
        val vectors = FloatArray(concepts.size * dim)
        val catIdx = concepts.indexOfFirst { it.displayTag == "猫咪" }
        val customIdx = concepts.indexOfFirst { it.displayTag == "赛博霓虹夜景" }
        val safeIdx = concepts.indexOfFirst { it.id == "nsfw_safe_anchor" }
        assertTrue(catIdx >= 0 && customIdx >= 0 && safeIdx >= 0)

        // All other concepts orthogonal [0, 0, 0, 1]
        for (i in concepts.indices) {
            vectors[i * dim + 3] = 1f
        }
        // Make "猫咪" and "赛博霓虹夜景" strongly aligned with test image embedding [1, 0, 0, 0]
        vectors[catIdx * dim + 0] = 0.20f
        vectors[catIdx * dim + 1] = 0.98f
        vectors[catIdx * dim + 3] = 0f
        vectors[customIdx * dim + 0] = 0.18f
        vectors[customIdx * dim + 2] = 0.98f
        vectors[customIdx * dim + 3] = 0f

        val cache = Siglip2ZeroShotEngine.CachedTextEmbeddings(
            concepts = concepts,
            embedDim = dim,
            vectors = vectors,
            fingerprint = "test_fp"
        )
        val pred = Siglip2ZeroShotEngine.scoreImageEmbedding(
            imageId = "img_cat_1",
            rawImageEmbedding = floatArrayOf(1f, 0f, 0f, 0f),
            textCache = cache,
            rules = rules
        )
        assertEquals("动物", pred.result.category)
        assertTrue("自定义译名应生效", "喵星人" in pred.result.tags)
        assertTrue("用户自定义零样本词应命中", "赛博霓虹夜景" in pred.result.tags)
        assertTrue("正常图片 NSFW 应保持低分", (pred.result.nsfw ?: 1f) < 0.25f)
    }

    @Test
    fun `mnn preset catalog includes gemma 4 and optimizes threads and opencl buffer bitmask`() {
        val presets = LocalMnnVlmService.BUILTIN_PRESETS
        assertTrue("应至少提供 14 款官方 MNN 视觉模型", presets.size >= 14)
        assertEquals(presets.size, presets.map { it.id }.distinct().size)
        assertTrue(presets.any { it.id == "gemma4_e2b_mnn" && it.modelScopeRepo == "MNN/gemma-4-E2B-it-MNN" })
        assertTrue(presets.any { it.id == "gemma4_e4b_mnn" && it.modelScopeRepo == "MNN/gemma-4-E4B-it-MNN" })
        assertTrue(presets.any { it.id == "fastvlm_05b_mnn" })

        // 天玑 9500 全大核 (8核全>=2.2GHz) -> 6 线程充分压榨算力；传统 4大+4小 -> 4 线程避开小核拖累
        val (d9500Llm, d9500Vis) = LocalMnnVlmService.computeOptimalCpuThreads(totalCores = 8, bigCoreCount = 8)
        assertEquals(6, d9500Llm)
        assertEquals(6, d9500Vis)
        val (midLlm, midVis) = LocalMnnVlmService.computeOptimalCpuThreads(totalCores = 8, bigCoreCount = 4)
        assertEquals(4, midLlm)
        assertEquals(4, midVis)

        // OpenCL 高性能位掩码必须为 68 (MNN_GPU_MEMORY_BUFFER | MNN_GPU_TUNING_FAST)
        assertEquals(68, LocalMnnVlmService.OPENCL_MODE_BUFFER_FAST)
    }

    @Test
    fun `siglip2 presets use android cpu compatible uint8 weights and bpe tokenizer preserves whole words`() {
        val siglipPresets = LocalOnnxClassifierService.BUILTIN_PRESETS.filter { it.isSiglip2 }
        assertEquals(2, siglipPresets.size)
        siglipPresets.forEach { preset ->
            assertTrue("${preset.id} 视觉塔必须使用 uint8 以兼容 Android ORT ConvInteger", preset.modelFile.endsWith("vision_model_uint8.onnx"))
            assertTrue("${preset.id} 文本塔必须使用 uint8", preset.textModelFile?.endsWith("text_model_uint8.onnx") == true)
        }

        // 模拟 Gemma / SigLIP 2 BPE 词表（score = -merge_rank，整词绝对值远大于单字母，Unigram 会误拆碎，BPE 必须正确合并）
        val bpeTok = SentencePieceLiteTokenizer.fromVocabForTest(
            pieces = listOf(
                Triple("<pad>", 0f, 3),
                Triple("<eos>", 0f, 3),
                Triple("<bos>", 0f, 3),
                Triple("<unk>", 0f, 2),
                Triple("\u2581", -5f, 1),
                Triple("p", -10f, 1),
                Triple("h", -11f, 1),
                Triple("o", -12f, 1),
                Triple("t", -13f, 1),
                Triple("\u2581p", -200f, 1),
                Triple("ph", -210f, 1),
                Triple("\u2581ph", -400f, 1),
                Triple("\u2581pho", -800f, 1),
                Triple("\u2581phot", -1500f, 1),
                Triple("\u2581photo", -2213f, 1),
                Triple("风", -230000f, 1),
                Triple("景", -231000f, 1),
                Triple("风景", -123091f, 1)
            ),
            modelType = SentencePieceLiteTokenizer.MODEL_TYPE_BPE
        )
        assertEquals(SentencePieceLiteTokenizer.MODEL_TYPE_BPE, bpeTok.modelType)
        val ids = bpeTok.encodeToFixedLength("photo 风景", maxLength = 8)
        assertEquals(14L, ids[0]) // ▁photo 必须完整合并为单 token (id=14)
        assertEquals(4L, ids[1])  // ▁
        assertEquals(17L, ids[2]) // 风景 必须合并为单 token (id=17)
        assertEquals(1L, ids[3])  // <eos>
        assertEquals(0L, ids[4])  // <pad>
    }

    @Test
    fun `mnn synthesizes legacy jinja chat template and protects fixed vision towers like fastvlm`() {
        val fastVlmCfg = """
            {
                "bos": "",
                "system_prompt_template": "<|im_start|>system\n%s<|im_end|>\n",
                "user_prompt_template": "<|im_start|>user\n%s<|im_end|>\n",
                "assistant_prompt_template": "<|im_start|>assistant\n%s<|im_end|>\n",
                "is_visual": true,
                "image_size": 1024,
                "vision_start": -200,
                "vision_end": -200,
                "image_pad": -200
            }
        """.trimIndent()
        val fastJinja = LocalMnnVlmService.synthesizeLegacyJinjaSpec(fastVlmCfg)
        assertNotNull("FastVLM 缺少 jinja 时必须自动合成标准 ChatML 模板", fastJinja)
        assertTrue(fastJinja!!.chatTemplate.contains("<|im_start|>assistant\n"))
        assertEquals("<|im_end|>", fastJinja.eos)
        val fastPolicy = LocalMnnVlmService.resolveVisionSizePolicy(fastVlmCfg)
        assertFalse("FastVLM 固定 1024 视觉塔绝不能用 <hw> 强行覆写尺寸", fastPolicy.supportsDynamicHw)
        assertEquals(1024, fastPolicy.nativeImageSize)

        val smolVlmCfg = """
            {
                "bos": "<|im_start|>",
                "system_prompt_template": "System: %s<end_of_utterance>\n",
                "user_prompt_template": "User:%s<end_of_utterance>\n",
                "assistant_prompt_template": "Assistant:%s<end_of_utterance>\n",
                "is_visual": true,
                "image_size": 512,
                "image_size_unit": 512,
                "vision_start": 49189
            }
        """.trimIndent()
        val smolJinja = LocalMnnVlmService.synthesizeLegacyJinjaSpec(smolVlmCfg)
        assertNotNull(smolJinja)
        assertEquals("<|im_start|>", smolJinja!!.bos)
        assertEquals("<end_of_utterance>", smolJinja.eos)
        assertTrue(smolJinja.chatTemplate.contains("Assistant:"))
        assertFalse(LocalMnnVlmService.resolveVisionSizePolicy(smolVlmCfg).supportsDynamicHw)

        val qwen35Cfg = """
            {
                "model_type": "qwen3_5",
                "is_mrope": true,
                "image_size": 420,
                "vision_start": 248053,
                "jinja": { "chat_template": "native_tpl_with_enable_thinking", "eos": "<|im_end|>" }
            }
        """.trimIndent()
        assertNull("已有原生 jinja 模板的模型不应被覆写", LocalMnnVlmService.synthesizeLegacyJinjaSpec(qwen35Cfg))
        assertTrue(LocalMnnVlmService.resolveVisionSizePolicy(qwen35Cfg).supportsDynamicHw)
        assertTrue(LocalMnnVlmService.supportsThinkingDisable(qwen35Cfg, false))
        assertFalse(LocalMnnVlmService.supportsThinkingDisable(fastVlmCfg, false))

        // Gemma 4 & SmolVLM 停用词清理测试
        val cleanedGemma = MnnVlmResponseParser.stripThinkingAndExtractJson("""{"category":"风景","tags":["日落"]}<turn|>""")
        assertEquals("""{"category":"风景","tags":["日落"]}""", cleanedGemma)
    }
}
