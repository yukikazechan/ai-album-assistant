package com.example.albumassistant.data.service

import com.example.albumassistant.data.model.ApiProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MnnVlmResponseParserTest {

    @Test
    fun parseModelScopeFiles_filtersDocsAndSortsSmallFirst() {
        val raw = """
            {
              "Code": 200,
              "Data": {
                "Files": [
                  {"Name": "README.md", "Path": "README.md", "Type": "blob", "Size": 2048},
                  {"Name": ".gitattributes", "Path": ".gitattributes", "Type": "blob", "Size": 1500},
                  {"Name": "llm.mnn.weight", "Path": "llm.mnn.weight", "Type": "blob", "Size": 950000000},
                  {"Name": "visual.mnn", "Path": "visual.mnn", "Type": "blob", "Size": 3200000},
                  {"Name": "config.json", "Path": "config.json", "Type": "blob", "Size": 820},
                  {"Name": "preview.png", "Path": "preview.png", "Type": "blob", "Size": 50000},
                  {"Name": "subdir", "Path": "subdir", "Type": "tree", "Size": 0}
                ]
              }
            }
        """.trimIndent()

        val files = MnnVlmResponseParser.parseModelScopeFilesJson(raw)
        assertEquals(listOf("config.json", "visual.mnn", "llm.mnn.weight"), files.map { it.path })
        assertEquals(820L, files.first().size)
    }

    @Test
    fun parseHuggingFaceFiles_usesLfsSizeAndFiltersDocs() {
        val raw = """
            [
              {"type": "file", "path": "README.md", "size": 1000},
              {"type": "file", "path": "llm.mnn.weight", "size": 134, "lfs": {"size": 1200000000}},
              {"type": "file", "path": "config.json", "size": 900},
              {"type": "file", "path": "tokenizer.txt", "size": 2500000}
            ]
        """.trimIndent()

        val files = MnnVlmResponseParser.parseHuggingFaceFilesJson(raw)
        assertEquals(listOf("config.json", "tokenizer.txt", "llm.mnn.weight"), files.map { it.path })
        assertEquals(1200000000L, files.last().size)
    }

    @Test
    fun parseClassificationResult_stripsThinkBlockAndCodeFences() {
        val raw = """
            <think>
            先观察画面，这是一张动漫风格的少女插画，背景是蓝色天空。
            </think>
            ```json
            {
              "category": "动漫插画",
              "subcategory": "原神/芙宁娜",
              "tags": ["少女", "蓝发", "二次元"],
              "description": "蓝发动漫少女站在晴朗的天空下微笑。",
              "nsfw": 0.04
            }
            ```
            <eop>
        """.trimIndent()

        val res = MnnVlmResponseParser.parseClassificationResult(
            imageId = "img_1",
            rawText = raw,
            subcategoryDepth = 2
        )
        assertNull(res.error)
        assertEquals("动漫插画", res.category)
        assertEquals("原神/芙宁娜", res.subcategory)
        assertEquals(listOf("少女", "蓝发", "二次元"), res.tags)
        assertEquals("蓝发动漫少女站在晴朗的天空下微笑。", res.description)
        assertEquals(0.04f, res.nsfw ?: -1f, 0.001f)
    }

    @Test
    fun parseClassificationResult_handlesTruncatedJsonAndStringTags() {
        val raw = """{"category":"截图文档","subcategory":"聊天记录","tags":"微信, 快递单号, 二维码","description":"手机快递取件码截图","nsfw":"5%""""
        val res = MnnVlmResponseParser.parseClassificationResult("img_2", raw, subcategoryDepth = 1)
        assertNull(res.error)
        assertEquals("截图文档", res.category)
        assertEquals("聊天记录", res.subcategory)
        assertEquals(listOf("微信", "快递单号", "二维码"), res.tags)
        assertEquals(0.05f, res.nsfw ?: -1f, 0.001f)
    }

    @Test
    fun parseClassificationResult_fallsBackGracefullyOnPlainText() {
        val raw = "主分类: 美食\n这是一碗热气腾腾的日式拉面。"
        val res = MnnVlmResponseParser.parseClassificationResult("img_3", raw)
        assertNull(res.error)
        assertEquals("美食", res.category)
        assertTrue(res.description!!.contains("拉面"))
    }

    @Test
    fun parseClassificationResult_repairsGemma4TruncatedExposureAndSingularTag() {
        val truncatedJson = """
            ```json
            {
              "category": "插画",
              "subcategory": "动漫/角色设计",
              "tag": ["二次元", "Cosplay", "少女", "可爱的", "服装"],
              "description": "画面展示了一个穿着可爱服饰的女性形象，搭配桌面的部分场景。",
              "exposure":
        """.trimIndent()

        val res = MnnVlmResponseParser.parseClassificationResult("img_gemma_json", truncatedJson, subcategoryDepth = 2)
        assertNull(res.error)
        assertEquals("插画", res.category)
        assertEquals("动漫/角色设计", res.subcategory)
        assertEquals(listOf("二次元", "Cosplay", "少女", "可爱的", "服装"), res.tags)
        assertEquals("画面展示了一个穿着可爱服饰的女性形象，搭配桌面的部分场景。", res.description)
        assertFalse(res.description!!.contains("category"))
    }

    @Test
    fun parseClassificationResult_parsesGemma4LooseFullWidthInlineKeyValues() {
        val raw = "json category ： 插画 ， subcategory ： 动漫/角色设计 ， tag ： 二次元 ， Cosplay ， 少女 ， 可爱的 ， 服装 ， description ： 画面展示了一个穿着可爱服饰的女性形象，搭配桌面的部分场景。 ， exposure ："
        val res = MnnVlmResponseParser.parseClassificationResult("img_gemma_inline", raw, subcategoryDepth = 2)
        assertNull(res.error)
        assertEquals("插画", res.category)
        assertEquals("动漫/角色设计", res.subcategory)
        assertTrue(res.tags!!.contains("二次元"))
        assertTrue(res.tags!!.contains("Cosplay"))
        assertTrue(res.tags!!.contains("少女"))
        assertEquals("画面展示了一个穿着可爱服饰的女性形象，搭配桌面的部分场景。", res.description)
        assertFalse(res.description!!.contains("category"))
        assertFalse(res.description!!.contains("exposure"))
    }

    @Test
    fun parseNativeResponseJson_extractsTimingsAndErrors() {
        val okJson = """{"ok":true,"cancelled":false,"text":"{\"category\":\"风景\"}","vision_ms":340,"prefill_ms":510,"decode_ms":1000,"prompt_tokens":312,"gen_tokens":32}"""
        val ok = MnnVlmBridge.parseNativeResponseJson(okJson)
        assertTrue(ok.ok)
        assertEquals(340L, ok.visionMs)
        assertEquals(1850L, ok.totalMs)
        assertEquals(32.0, ok.decodeTokensPerSec, 0.1)

        val err = MnnVlmBridge.parseNativeResponseJson("""{"ok":false,"error":"out of memory"}""")
        assertFalse(err.ok)
        assertEquals("out of memory", err.error)
    }

    @Test
    fun apiProfile_mnnProviderSemantics() {
        assertTrue(ApiProfile.isLocalMnnProvider(ApiProfile.PROVIDER_LOCAL_MNN))
        assertTrue(ApiProfile.isLocalOfflineProvider(ApiProfile.PROVIDER_LOCAL_MNN))
        assertTrue(ApiProfile.isLocalOfflineProvider(ApiProfile.PROVIDER_LOCAL_ONNX))
        assertFalse(ApiProfile.isLocalOnnxProvider(ApiProfile.PROVIDER_LOCAL_MNN))
        // MNN VLM 生成完整中文描述，不应归类为无描述轻量协议
        assertFalse(ApiProfile.isLightweightNoDescriptionProvider(ApiProfile.PROVIDER_LOCAL_MNN))
    }
}
