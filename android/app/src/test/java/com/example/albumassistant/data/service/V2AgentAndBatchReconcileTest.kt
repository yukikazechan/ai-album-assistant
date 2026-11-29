package com.example.albumassistant.data.service

import com.example.albumassistant.data.model.ApiProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2AgentAndBatchReconcileTest {

    @Test
    fun resolveEffectiveBatchSize_clampsToTotalFilesAndMnnRules() {
        val cloudCfg = ClassificationConfig(provider = ApiProfile.PROVIDER_OPENAI, batchSize = 64)
        assertEquals(12, TaskManagerService.resolveEffectiveBatchSize(cloudCfg, totalFiles = 12))
        assertEquals(64, TaskManagerService.resolveEffectiveBatchSize(cloudCfg, totalFiles = 120))

        val pureMnn = ClassificationConfig(provider = ApiProfile.PROVIDER_LOCAL_MNN, batchSize = 64)
        assertEquals(8, TaskManagerService.resolveEffectiveBatchSize(pureMnn, totalFiles = 12))
        assertEquals(4, TaskManagerService.resolveEffectiveBatchSize(pureMnn.copy(batchSize = 4), totalFiles = 12))

        val twoStageMnn = ClassificationConfig(
            provider = ApiProfile.PROVIDER_LOCAL_MNN,
            enableLocalOnnxPreScreen = true,
            batchSize = 64
        )
        assertEquals(12, TaskManagerService.resolveEffectiveBatchSize(twoStageMnn, totalFiles = 12))
        assertEquals(16, TaskManagerService.resolveEffectiveBatchSize(twoStageMnn, totalFiles = 40))
    }

    @Test
    fun reconcileBatchResults_guarantees1To1CountAndPrefersSuccessfulResult() {
        val expectedIds = (1..12).map { "img_$it" }
        // 模拟 2 张初筛直出 + 9 张精标 + 1 张遗漏 + 1 张重复（其中一条失败、一条成功）
        val raw = mutableListOf<ClassificationResult>()
        raw.add(ClassificationResult("img_1", "截图", null, listOf("截图"), null, 0.9f, 0.01f))
        raw.add(ClassificationResult("img_2", "美食", null, listOf("美食"), null, 0.92f, 0.01f))
        raw.add(ClassificationResult("img_3", null, null, emptyList(), null, 0f, null, error = "Stage1 err"))
        raw.add(ClassificationResult("img_3", "动漫", "原神", listOf("芙宁娜"), "蓝发少女", 0.95f, 0.02f))
        for (i in 4..11) {
            raw.add(ClassificationResult("img_$i", "插画", null, listOf("插画"), "描述$i", 0.88f, 0.02f))
        }
        // 故意缺少 img_12

        val reconciled = TaskManagerService.reconcileBatchResults(expectedIds, raw)
        assertEquals(12, reconciled.size)
        assertEquals("img_3", reconciled[2].id)
        assertNull(reconciled[2].error)
        assertEquals("动漫", reconciled[2].category)
        // 缺失的 img_12 被明确补齐为可重试失败项，而不是悄悄丢弃导致 11/12
        assertEquals("img_12", reconciled[11].id)
        assertTrue(reconciled[11].error != null)
    }

    @Test
    fun parseOpenAiChatResponse_extractsToolCalls() {
        val body = """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": "",
                  "tool_calls": [{
                    "id": "call_abc",
                    "type": "function",
                    "function": {
                      "name": "search_album_images",
                      "arguments": "{\"category\":\"动漫\",\"limit\":10}"
                    }
                  }]
                }
              }]
            }
        """.trimIndent()
        val out = AgentProtocolCodec.parseOpenAiChatResponse(body)
        assertEquals(1, out.toolCalls.size)
        assertEquals("call_abc", out.toolCalls[0].id)
        assertEquals("search_album_images", out.toolCalls[0].name)
        assertTrue(out.toolCalls[0].argumentsJson.contains("动漫"))
    }

    @Test
    fun parseOpenAiResponsesOutput_extractsFunctionCall() {
        val body = """
            {
              "output": [
                {"type": "function_call", "call_id": "fc_1", "name": "get_album_overview", "arguments": "{}"}
              ]
            }
        """.trimIndent()
        val out = AgentProtocolCodec.parseOpenAiResponsesOutput(body)
        assertEquals(1, out.toolCalls.size)
        assertEquals("fc_1", out.toolCalls[0].id)
        assertEquals("get_album_overview", out.toolCalls[0].name)
    }

    @Test
    fun parseGeminiResponse_extractsFunctionCallAndSkipsThought() {
        val body = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    {"thought": true, "text": "内部思考"},
                    {"functionCall": {"name": "find_duplicate_images", "args": {"limit_groups": 5}}}
                  ]
                }
              }]
            }
        """.trimIndent()
        val out = AgentProtocolCodec.parseGeminiResponse(body)
        assertEquals("", out.assistantText)
        assertEquals(1, out.toolCalls.size)
        assertEquals("find_duplicate_images", out.toolCalls[0].name)
    }

    @Test
    fun parseAnthropicResponse_extractsToolUse() {
        val body = """
            {
              "content": [
                {"type": "text", "text": "我先帮你统计相册概览。"},
                {"type": "tool_use", "id": "toolu_01", "name": "get_album_overview", "input": {}}
              ]
            }
        """.trimIndent()
        val out = AgentProtocolCodec.parseAnthropicResponse(body)
        assertEquals("我先帮你统计相册概览。", out.assistantText)
        assertEquals(1, out.toolCalls.size)
        assertEquals("toolu_01", out.toolCalls[0].id)
        assertEquals("get_album_overview", out.toolCalls[0].name)
    }

    @Test
    fun parseLocalMnnToolOutput_handlesThinkFenceAndFallback() {
        val allowed = AlbumToolRegistry.ALL_TOOLS.map { it.name }.toSet()
        val rawCall = """
            <think>用户想查重复图，调用 find_duplicate_images</think>
            ```json
            {"tool":"find_duplicate_images","arguments":{"limit_groups":8}}
            ```
        """.trimIndent()
        val parsedCall = AgentProtocolCodec.parseLocalMnnToolOutput(rawCall, allowed)
        assertEquals(1, parsedCall.toolCalls.size)
        assertEquals("find_duplicate_images", parsedCall.toolCalls[0].name)

        val unknownTool = """{"tool":"rm_rf_everything","arguments":{}}"""
        val rejected = AgentProtocolCodec.parseLocalMnnToolOutput(unknownTool, allowed)
        assertTrue(rejected.toolCalls.isEmpty())

        val plainReply = "你的相册一共有 320 张图片，其中动漫插画最多。"
        val reply = AgentProtocolCodec.parseLocalMnnToolOutput(plainReply, allowed)
        assertTrue(reply.toolCalls.isEmpty())
        assertEquals(plainReply, reply.assistantText)
    }

    @Test
    fun `openai chat parser safely handles JsonNull tool_calls content array and extra_content`() {
        val nullToolCallsResp = """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": "你的相册很整洁。",
                  "tool_calls": null
                }
              }]
            }
        """.trimIndent()
        val r1 = AgentProtocolCodec.parseOpenAiChatResponse(nullToolCallsResp)
        assertTrue(r1.toolCalls.isEmpty())
        assertEquals("你的相册很整洁。", r1.assistantText)

        val contentArrayAndExtraResp = """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": [{"type":"text","text":"正在检查目录"}],
                  "tool_calls": [{
                    "id": "call_gem_1",
                    "type": "function",
                    "function": {"name": "list_photo_folders", "arguments": null},
                    "extra_content": {"google": {"thought_signature": "sig_abc"}}
                  }]
                }
              }]
            }
        """.trimIndent()
        val r2 = AgentProtocolCodec.parseOpenAiChatResponse(contentArrayAndExtraResp)
        assertEquals("正在检查目录", r2.assistantText)
        assertEquals(1, r2.toolCalls.size)
        assertEquals("list_photo_folders", r2.toolCalls[0].name)
        assertEquals("{}", r2.toolCalls[0].argumentsJson)
        assertTrue(r2.rawAssistantPartsJson.orEmpty().contains("thought_signature"))
    }

    @Test
    fun `chat session store derives clean titles and upserts sorted history`() {
        val m1 = listOf(
            AgentChatMessage(isUser = true, text = "运行技能 · 杂乱目录一键体检整理"),
            AgentChatMessage(isUser = false, text = "共发现 3 个待标目录")
        )
        assertEquals("杂乱目录一键体检整理", AlbumChatSessionStore.deriveSessionTitle(m1))

        val s1 = AgentChatSession(id = "s1", updatedAt = 1000L, messages = m1)
        val s2 = AgentChatSession(
            id = "s2",
            updatedAt = 2000L,
            messages = listOf(AgentChatMessage(isUser = true, text = "找出重复图片"))
        )
        val list1 = AlbumChatSessionStore.upsertSessions(emptyList(), s1)
        val list2 = AlbumChatSessionStore.upsertSessions(list1, s2)
        assertEquals(listOf("s2", "s1"), list2.map { it.id })
        assertEquals("找出重复图片", list2[0].title)
    }
}
