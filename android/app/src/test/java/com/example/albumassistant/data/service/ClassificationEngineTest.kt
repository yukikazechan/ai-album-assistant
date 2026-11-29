package com.example.albumassistant.data.service

import org.junit.Assert.*
import org.junit.Test

class ClassificationEngineTest {

    @Test
    fun parsesWrappedItemsStripsThinkBlocksAndNormalizesTaxonomy() {
        val raw = """
            <think>Let me analyze this anime image carefully.</think>
            ```json
            {
              "items": [
                {
                  "id": "12345678_000",
                  "category": "Game",
                  "subcategory": "游戏/原神/胡桃/多余层",
                  "tags": ["#胡桃", "Hu Tao", "hu tao", "原神", ""],
                  "description": "一张胡桃的插图",
                  "nsfw": 0.18,
                  "confidence": 1.2
                }
              ]
            }
            ```
        """.trimIndent()

        val results = ClassificationEngine.parseStructuredResponse(
            content = raw,
            imageIds = listOf("12345678-aaaa-bbbb-cccc-000000000000"),
            existingCategories = listOf("游戏", "摄影"),
            subcategoryDepth = 3
        )

        assertEquals(1, results.size)
        val r = results.first()
        assertNull(r.error)
        assertEquals("12345678-aaaa-bbbb-cccc-000000000000", r.id)
        assertEquals("游戏", r.category)
        assertEquals("原神/胡桃", r.subcategory)
        assertEquals(listOf("胡桃", "Hu Tao", "原神"), r.tags)
        assertEquals(0.18f, r.nsfw!!, 0.001f)
        assertEquals(1.0f, r.confidence, 0.001f)
    }

    @Test
    fun urlResolversPreventDuplicateSuffixes() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ClassificationEngine.resolveOpenAiChatUrl("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/systemone",
            ClassificationEngine.resolveJevUrl("https://openrouter.ai/api/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/decisions",
            ClassificationEngine.resolveOpenAiDecisionsUrl("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            ClassificationEngine.resolveGeminiGenerateUrl("https://generativelanguage.googleapis.com", "models/gemini-2.5-flash")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ClassificationEngine.resolveAnthropicMessagesUrl("https://api.anthropic.com/v1")
        )
        assertEquals(
            "http://203.0.113.10:2048/v1beta/decisions",
            ClassificationEngine.resolveGeminiDecisionsUrl("http://203.0.113.10:2048/v1")
        )
        assertEquals(
            "http://203.0.113.10:2048/v1beta/decisions",
            ClassificationEngine.resolveGeminiDecisionsUrl("http://203.0.113.10:2048")
        )
    }

    @Test
    fun structuredSchemasContainRequiredFields() {
        val oai = ClassificationEngine.buildOpenAiChatResponseFormat()
        assertEquals("json_schema", oai.get("type").asString)
        assertTrue(oai.getAsJsonObject("json_schema").get("strict").asBoolean)

        val gemini = ClassificationEngine.buildGeminiResponseSchema()
        assertEquals("OBJECT", gemini.get("type").asString)
        assertTrue(gemini.getAsJsonObject("properties").has("items"))

        val claudeTool = ClassificationEngine.buildAnthropicToolDefinition()
        assertEquals("submit_classifications", claudeTool.get("name").asString)
    }
}
