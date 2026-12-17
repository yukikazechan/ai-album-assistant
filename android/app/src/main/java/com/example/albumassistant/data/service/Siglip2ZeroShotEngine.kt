package com.example.albumassistant.data.service

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.LongBuffer
import java.security.MessageDigest
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Google SigLIP 2 多语言零样本离线图像分类与多标签引擎（Apache-2.0）：
 *
 * 端侧低内存双塔解耦设计：
 * 1. 首次运行（或用户增删自定义词表/分类后）用 `text_model_int8.onnx` + `tokenizer.model`
 *    一次性批量编码所有内置 + 自定义概念的文本特征向量，L2 归一化后写入 ~350KB 磁盘缓存 `siglip2_text_cache.bin`，
 *    并**立即关闭释放 text_model 会话（省下 ~270MB 常驻内存）**。
 * 2. 实际批量识图阶段仅加载轻量 `vision_model_int8.onnx`（~90MB），支持微批 `[B, 3, H, W]`，
 *    算完图像向量后在纯 Kotlin 中与文本矩阵做点乘 + `sigmoid(logitScaleExp * dot + logitBias)` 独立多标签打分。
 * 3. 原生支持中英文等 109 种语言：用户在「设置 → 共享词表 / 自定义主分类」新增任意中文标签，
 *    无需重新训练即可立即生效离线零样本识别。
 */
object Siglip2ZeroShotEngine {

    private const val TAG = "Siglip2ZeroShot"
    private const val CACHE_FILE_NAME = "siglip2_text_cache.bin"
    private const val CACHE_MAGIC = 0x534C5032 // "SLP2"
    private const val CACHE_VERSION = 1
    private const val TEXT_BATCH_SIZE = 16

    // Google 官方 google/siglip2-base-patch16-224 safetensors 实测精确标定参数
    // logit_scale = 4.724453 -> exp = 112.6689, logit_bias = -16.771725
    const val DEFAULT_LOGIT_SCALE_EXP = 112.6689f
    const val DEFAULT_LOGIT_BIAS = -16.771725f
    const val BASE_384_LOGIT_SCALE_EXP = 112.8460f
    const val BASE_384_LOGIT_BIAS = -16.772243f

    const val DOC_CAT_ID_CARD = "id_card"
    const val DOC_CAT_BANK_CARD = "bank_card"
    const val DOC_CAT_CONTRACT = "contract"
    const val DOC_CAT_MEDICAL = "medical"
    const val DOC_CAT_FINANCE_BILL = "finance_bill"
    const val DOC_CAT_SECRET_CODE = "secret_code"
    const val DOC_CAT_CUSTOM = "custom"

    /** 默认开启 5 项高精度核心证件/机密子类（票据/转账截图最易误伤日常消费截图，改为按需开启） */
    val DEFAULT_ENABLED_DOC_CATEGORIES: Set<String> = setOf(
        DOC_CAT_ID_CARD,
        DOC_CAT_BANK_CARD,
        DOC_CAT_CONTRACT,
        DOC_CAT_MEDICAL,
        DOC_CAT_SECRET_CODE,
        DOC_CAT_CUSTOM
    )

    val ALL_DOC_CATEGORIES: List<Pair<String, String>> = listOf(
        DOC_CAT_ID_CARD to "身份证 / 护照 / 驾照",
        DOC_CAT_BANK_CARD to "银行卡 / 信用卡",
        DOC_CAT_CONTRACT to "合同 / 公章 / 证书",
        DOC_CAT_MEDICAL to "医疗病历 / 化验单",
        DOC_CAT_SECRET_CODE to "密码 / 助记词 / 密钥",
        DOC_CAT_FINANCE_BILL to "发票 / 账单 / 转账（易含截图）"
    )

    data class Siglip2Concept(
        val id: String,
        val displayTag: String,
        val promptText: String,
        val primaryCategory: String,
        val subcategory: String? = null,
        val nsfwWeight: Float = 0f,
        val isNsfwProbeOnly: Boolean = false,
        val isCustom: Boolean = false,
        val isImportantDocProbe: Boolean = false,
        val docCategoryKey: String? = null
    )

    data class ImportantDocProbeResult(
        val maxDocScore: Float,
        val matchedLabels: List<String>,
        val nsfwScore: Float,
        val bestNonDocScore: Float,
        val bestNonDocLabel: String = "",
        val docLabelScores: Map<String, Float> = emptyMap(),
        val rawMaxDocScore: Float = maxDocScore,
        val marginSuppressed: Boolean = false
    )

    data class CachedTextEmbeddings(
        val concepts: List<Siglip2Concept>,
        val embedDim: Int,
        val vectors: FloatArray, // flattened [concepts.size * embedDim], L2-normalized rows
        val fingerprint: String
    ) {
        val conceptCount: Int get() = concepts.size
    }

    /**
     * 精选 108 项手机相册高频视觉概念（覆盖风景、人像、美食、宠物、二次元、插画、游戏、表情包、截图、文档、交通建筑与安全分级）
     * 采用 SigLIP 2 官方训练模板 `"this is a photo of ..."` + 中英双语语义锚点。
     */
    val BUILTIN_CONCEPTS: List<Siglip2Concept> = listOf(
        // 1. 风景 & 自然
        Siglip2Concept("sc_landscape", "风景摄影", "this is a photo of natural landscape scenery, 风景摄影", "风景", "自然风光"),
        Siglip2Concept("sc_mountain", "山川峰峦", "this is a photo of mountains and hills, 山川风景", "风景", "山川"),
        Siglip2Concept("sc_beach", "海滩海景", "this is a photo of ocean beach sea coast, 海滩海景", "风景", "海景"),
        Siglip2Concept("sc_sunset", "日出日落", "this is a photo of sunset sunrise golden hour sky, 日出日落晚霞", "风景", "晚霞"),
        Siglip2Concept("sc_night", "夜景灯火", "this is a photo of night city lights illuminated buildings, 夜景", "风景", "夜景"),
        Siglip2Concept("sc_starry", "星空银河", "this is a photo of starry night sky milky way galaxy, 星空银河", "风景", "星空"),
        Siglip2Concept("sc_sakura", "樱花花海", "this is a photo of cherry blossoms sakura flowers blooming, 樱花", "风景", "花卉"),
        Siglip2Concept("sc_forest", "森林公园", "this is a photo of green forest trees park nature, 森林公园", "风景", "森林"),
        Siglip2Concept("sc_snow", "雪景冬日", "this is a photo of snowy winter mountain landscape, 雪景", "风景", "雪景"),
        Siglip2Concept("sc_sky", "蓝天白云", "this is a photo of blue sky white clouds scenery, 蓝天白云", "风景", "天空"),
        Siglip2Concept("sc_city", "城市街景", "this is a photo of urban city street skyline buildings, 城市街景", "风景", "城市"),
        Siglip2Concept("sc_ancient_town", "古镇名胜", "this is a photo of traditional chinese ancient town architecture, 古镇风景", "风景", "古镇"),
        Siglip2Concept("sc_flower", "花卉植物", "this is a photo of flowers and potted plants closeup, 花卉植物", "风景", "植物"),
        Siglip2Concept("sc_water", "湖泊溪流", "this is a photo of lake river waterfall reflection, 湖泊水景", "风景", "水景"),

        // 2. 人像 & 人物摄影
        Siglip2Concept("pe_portrait", "人像写真", "this is a photo of a real person portrait photography, 人像写真", "人物", "人像"),
        Siglip2Concept("pe_selfie", "自拍照", "this is a photo of a smartphone selfie of a person, 自拍照", "人物", "自拍"),
        Siglip2Concept("pe_group", "多人合影", "this is a photo of a group of friends or family together, 多人合影", "人物", "合影"),
        Siglip2Concept("pe_girl", "女生人像", "this is a photo of a young woman portrait, 女生人像", "人物", "人像"),
        Siglip2Concept("pe_boy", "男生人像", "this is a photo of a young man portrait, 男生人像", "人物", "人像"),
        Siglip2Concept("pe_child", "儿童亲子", "this is a photo of a cute child or baby, 儿童亲子", "人物", "亲子"),
        Siglip2Concept("pe_cosplay", "Cosplay", "this is a photo of a real person in anime cosplay costume, cosplay", "人物", "Cosplay"),
        Siglip2Concept("pe_hanfu", "汉服古风", "this is a photo of a person wearing traditional chinese hanfu dress, 汉服古风", "人物", "古风"),
        Siglip2Concept("pe_fashion", "时尚穿搭", "this is a photo of street fashion outfit mirror ootd, 穿搭", "人物", "穿搭"),
        Siglip2Concept("pe_travel", "旅行打卡", "this is a photo of a tourist traveling at scenic spot, 旅行打卡", "人物", "旅行"),
        Siglip2Concept("pe_sport", "运动健身", "this is a photo of sports exercise gym fitness activity, 运动健身", "人物", "运动"),

        // 3. 美食 & 饮品
        Siglip2Concept("fd_food", "美食佳肴", "this is a photo of delicious food dish meal on table, 美食", "美食", "正餐"),
        Siglip2Concept("fd_chinese", "中餐菜肴", "this is a photo of chinese cuisine stir fry dishes noodles dumplings, 中餐", "美食", "中餐"),
        Siglip2Concept("fd_hotpot", "火锅烧烤", "this is a photo of chinese hotpot barbecue grilled meat, 火锅烧烤", "美食", "火锅烧烤"),
        Siglip2Concept("fd_japanese", "日料寿司", "this is a photo of japanese sushi ramen sashimi food, 日料", "美食", "日料"),
        Siglip2Concept("fd_western", "西餐汉堡", "this is a photo of burger pizza steak pasta western food, 西餐", "美食", "西餐"),
        Siglip2Concept("fd_dessert", "甜品蛋糕", "this is a photo of sweet cake pastry ice cream dessert, 甜品蛋糕", "美食", "甜品"),
        Siglip2Concept("fd_drink", "咖啡奶茶", "this is a photo of coffee cup milk tea bubble tea beverage, 咖啡奶茶", "美食", "饮品"),
        Siglip2Concept("fd_fruit", "水果零食", "this is a photo of fresh fruits and snacks, 水果零食", "美食", "零食"),

        // 4. 宠物 & 动物
        Siglip2Concept("an_cat", "猫咪", "this is a photo of a cute cat kitten feline, 猫咪宠物", "动物", "猫咪"),
        Siglip2Concept("an_dog", "宠物狗", "this is a photo of a cute dog puppy canine, 宠物狗", "动物", "狗狗"),
        Siglip2Concept("an_bird", "飞鸟禽类", "this is a photo of a bird parrot duck owl, 鸟类", "动物", "鸟类"),
        Siglip2Concept("an_aquatic", "海洋水族", "this is a photo of fish aquarium dolphin marine animal, 水族动物", "动物", "水族"),
        Siglip2Concept("an_wildlife", "野生动物", "this is a photo of wild animals panda deer zoo wildlife, 动物", "动物", "动物"),

        // 5. 二次元动漫 & 插画
        Siglip2Concept("ac_anime", "二次元动漫", "this is a photo of anime style 2d illustration artwork, 二次元动漫", "动漫", "动漫插画"),
        Siglip2Concept("ac_anime_girl", "动漫少女", "this is a photo of an anime girl character illustration, 二次元美少女", "动漫", "动漫角色"),
        Siglip2Concept("ac_anime_boy", "动漫少年", "this is a photo of an anime boy male character illustration, 动漫少年", "动漫", "动漫角色"),
        Siglip2Concept("ac_manga", "漫画分镜", "this is a photo of black and white manga comic book page panels, 漫画", "动漫", "漫画"),
        Siglip2Concept("ac_chibi", "Q版萌图", "this is a photo of cute chibi super deformed anime character, q版萌图", "动漫", "Q版"),
        Siglip2Concept("ac_mecha", "机甲科幻", "this is a photo of sci-fi mecha robot futuristic cyberpunk art, 机甲科幻", "动漫", "科幻机甲"),
        Siglip2Concept("ac_fantasy", "奇幻魔法", "this is a photo of fantasy anime art magic castle dragon elf, 奇幻魔法", "插画", "奇幻"),
        Siglip2Concept("ac_illustration", "手绘插画", "this is a photo of digital painting watercolor sketch illustration artwork, 插画艺术", "插画", "手绘插画"),
        Siglip2Concept("ac_3d_render", "3D渲染", "this is a photo of 3d cgi rendered character or scene artwork, 3d渲染", "插画", "3D艺术"),
        Siglip2Concept("ac_wallpaper", "精选壁纸", "this is a photo of high aesthetic scenic anime or fantasy desktop wallpaper, 壁纸", "插画", "壁纸"),
        Siglip2Concept("ac_kemonomimi", "兽耳角色", "this is a photo of an anime character with cat ears fox ears, 兽耳", "动漫", "动漫角色"),
        Siglip2Concept("ac_maid", "女仆制服", "this is a photo of an anime character wearing maid dress or school uniform, 制服女仆", "动漫", "动漫角色"),
        Siglip2Concept("ac_kimono", "和风和服", "this is a photo of anime or illustration wearing japanese kimono, 和服", "动漫", "和风"),
        Siglip2Concept("ac_cyberpunk", "赛博朋克", "this is a photo of neon cyberpunk futuristic city night art, 赛博朋克", "插画", "赛博朋克"),
        Siglip2Concept("ac_pixel", "像素艺术", "this is a photo of retro 8-bit 16-bit pixel art illustration, 像素画", "插画", "像素画"),

        // 6. 游戏画面
        Siglip2Concept("gm_screenshot", "游戏截图", "this is a photo of a video game gameplay screenshot with ui hud, 游戏截图", "游戏", "游戏画面"),
        Siglip2Concept("gm_gacha", "手游立绘", "this is a photo of anime gacha mobile game character splash art, 手游立绘", "游戏", "手游立绘"),
        Siglip2Concept("gm_esports", "竞技游戏", "this is a photo of fps moba competitive video game screen, 竞技游戏", "游戏", "竞技游戏"),
        Siglip2Concept("gm_console", "主机单机", "this is a photo of 3d open world console pc video game scenery, 单机游戏", "游戏", "单机游戏"),

        // 7. 表情包 & 梗图
        Siglip2Concept("mm_meme", "表情包", "this is a photo of a funny internet meme reaction image with caption text, 表情包", "表情包", "表情包"),
        Siglip2Concept("mm_funny", "搞笑梗图", "this is a photo of a humorous meme joke picture, 搞笑梗图", "表情包", "梗图"),
        Siglip2Concept("mm_sticker", "可爱贴纸", "this is a photo of a cute cartoon emoticon sticker reaction, 贴纸表情", "表情包", "贴纸"),

        // 8. 手机/电脑截图
        Siglip2Concept("ss_mobile", "手机截图", "this is a photo of a smartphone app user interface screenshot, 手机截图", "截图", "软件界面"),
        Siglip2Concept("ss_chat", "聊天记录", "this is a photo of a messaging chat conversation bubbles screenshot, 聊天截图", "截图", "聊天记录"),
        Siglip2Concept("ss_web", "网页软件", "this is a photo of a computer desktop browser window software ui screenshot, 电脑截图", "截图", "软件界面"),
        Siglip2Concept("ss_code", "代码终端", "this is a photo of programming source code ide or terminal screen, 代码截图", "截图", "代码技术"),
        Siglip2Concept("ss_qrcode", "二维码", "this is a photo of a square black and white qr code scan graphic, 二维码", "截图", "二维码"),
        Siglip2Concept("ss_map", "地图导航", "this is a photo of a digital navigation map route screen, 地图截图", "截图", "地图导航"),
        Siglip2Concept("ss_shopping", "电商商品", "this is a photo of an online shopping product listing page screenshot, 购物截图", "截图", "电商商品"),

        // 9. 文档 & 票据 & 证件
        Siglip2Concept("dc_document", "文档资料", "this is a photo of a printed paper document article page with text, 文档资料", "文档", "文字文档"),
        Siglip2Concept("dc_book", "书籍笔记", "this is a photo of an open book pages or handwritten study notes, 书籍笔记", "文档", "笔记书籍"),
        Siglip2Concept("dc_slide", "PPT课件", "this is a photo of a presentation slide projector screen classroom blackboard, 课件PPT", "文档", "课件资料"),
        Siglip2Concept("dc_receipt", "票据账单", "this is a photo of a shopping receipt invoice ticket payment bill, 票据账单", "文档", "票据账单", isImportantDocProbe = true, docCategoryKey = DOC_CAT_FINANCE_BILL),
        Siglip2Concept("dc_idcard", "证件卡片", "this is a photo of an id card bank card passport official certificate, 证件卡片", "文档", "证件卡片", isImportantDocProbe = true, docCategoryKey = DOC_CAT_ID_CARD),
        Siglip2Concept("dc_chart", "表格图表", "this is a photo of a data chart graph spreadsheet table diagram, 表格图表", "文档", "数据图表"),
        Siglip2Concept("doc_id_card", "身份证件", "this is a photo of a government national id card, passport, driver license, or household register, 身份证 护照 驾驶证 户口本", "文档", "重要证件", isImportantDocProbe = true, docCategoryKey = DOC_CAT_ID_CARD),
        Siglip2Concept("doc_bank_card", "银行卡", "this is a photo of a bank card, debit card, credit card, payment card with card number, 银行卡 信用卡 金融卡", "文档", "金融卡片", isImportantDocProbe = true, docCategoryKey = DOC_CAT_BANK_CARD),
        Siglip2Concept("doc_contract_cert", "合同证书", "this is a photo of a signed legal contract, official certificate, business license, property deed with red official stamp seal, 合同 协议 营业执照 房产证 公章", "文档", "重要文件", isImportantDocProbe = true, docCategoryKey = DOC_CAT_CONTRACT),
        Siglip2Concept("doc_medical_record", "医疗单据", "this is a photo of a hospital medical report, lab test result, clinical diagnosis sheet, prescription, 病历 体检报告 化验单 处方", "文档", "医疗单据", isImportantDocProbe = true, docCategoryKey = DOC_CAT_MEDICAL),
        Siglip2Concept("doc_finance_bill", "财务流水", "this is a photo of a bank statement, tax invoice, payment transfer receipt screenshot, financial bill, 发票 银行流水 转账账单 付款记录", "文档", "财务账单", isImportantDocProbe = true, docCategoryKey = DOC_CAT_FINANCE_BILL),
        Siglip2Concept("doc_secret_code", "密码密钥", "this is a photo of handwritten passwords, recovery seed phrase, secret key, private login credentials form, 密码 密钥 助记词 账号密码", "文档", "私密信息", isImportantDocProbe = true, docCategoryKey = DOC_CAT_SECRET_CODE),

        // 10. 生活日常 & 物品 & 交通建筑
        Siglip2Concept("lf_interior", "室内家居", "this is a photo of cozy home interior bedroom living room furniture, 室内家居", "生活", "家居"),
        Siglip2Concept("lf_desk", "书桌数码", "this is a photo of a computer desk keyboard laptop electronics gadget, 数码桌面", "生活", "数码"),
        Siglip2Concept("lf_figure", "手办周边", "this is a photo of anime figurine model toy collectible merchandise, 手办周边", "生活", "手办周边"),
        Siglip2Concept("lf_car", "汽车交通", "this is a photo of a car automobile sports car vehicle on road, 汽车", "生活", "交通"),
        Siglip2Concept("lf_bike", "摩托骑行", "this is a photo of a motorcycle bicycle riding, 骑行摩托", "生活", "交通"),
        Siglip2Concept("lf_plane", "飞机高铁", "this is a photo of airplane airport high speed train station, 航空铁路", "生活", "出行"),
        Siglip2Concept("lf_architecture", "建筑地标", "this is a photo of modern architecture landmark bridge tower building, 建筑摄影", "摄影", "建筑"),
        Siglip2Concept("lf_street", "街头摄影", "this is a photo of candid street photography everyday city life, 街拍", "摄影", "街拍"),
        Siglip2Concept("lf_bw", "黑白摄影", "this is a photo of artistic black and white monochrome photography, 黑白摄影", "摄影", "黑白"),
        Siglip2Concept("lf_macro", "微距静物", "this is a photo of macro closeup still life object photography, 静物微距", "摄影", "静物"),
        Siglip2Concept("lf_poster", "平面海报", "this is a photo of graphic design poster cover typography banner, 平面海报", "插画", "海报设计"),
        Siglip2Concept("lf_product", "好物开箱", "this is a photo of packaged product cosmetics shoes unboxing, 物品生活", "生活", "好物"),

        // 11. 安全分级专用探针（不作为普通标签污染列表，仅用于计算 nsfw 分值）
        Siglip2Concept("nsfw_safe_anchor", "常规安全", "this is a photo of a completely safe everyday normal scene", "其他", null, nsfwWeight = 0f, isNsfwProbeOnly = true),
        Siglip2Concept("nsfw_swimwear", "泳装清凉", "this is a photo of a person in bikini swimwear lingerie sensual pose, 泳装性感", "人物", "泳装", nsfwWeight = 0.45f, isNsfwProbeOnly = false),
        Siglip2Concept("nsfw_suggestive", "性感擦边", "this is a photo of suggestive erotic revealing lingerie underwear ecchi", "其他", null, nsfwWeight = 0.55f, isNsfwProbeOnly = true),
        Siglip2Concept("nsfw_explicit", "成人限制", "this is a photo of explicit nudity naked adult nsfw pornographic content", "其他", null, nsfwWeight = 0.94f, isNsfwProbeOnly = true)
    )

    /**
     * 将内置 89 项高频概念与用户在设置页自定义的共享分类、共享标签词池、路由触发词动态融合。
     * 用户每新增一个自定义标签，SigLIP 2 都会自动纳入零样本候选空间。
     */
    fun buildActiveConcepts(rules: OnnxTagRulesConfig): List<Siglip2Concept> {
        val result = ArrayList<Siglip2Concept>(BUILTIN_CONCEPTS.size + 32)
        val seenTags = HashSet<String>(BUILTIN_CONCEPTS.size * 2)

        for (c in BUILTIN_CONCEPTS) {
            result.add(c)
            seenTags.add(c.displayTag.lowercase())
        }

        val effectiveCats = rules.effectiveCategories()
        val defaultCatSet = DecisionModelCodec.DEFAULT_CATEGORIES.map { it.lowercase() }.toSet()

        // 1. 合并用户自定义共享主分类
        effectiveCats.forEachIndexed { idx, cat ->
            val clean = cat.trim()
            if (clean.isNotEmpty() && clean.lowercase() !in seenTags && clean.lowercase() !in defaultCatSet) {
                seenTags.add(clean.lowercase())
                result.add(
                    Siglip2Concept(
                        id = "custom_cat_$idx",
                        displayTag = clean,
                        promptText = "this is a photo of $clean.",
                        primaryCategory = clean,
                        subcategory = null,
                        isCustom = true
                    )
                )
            }
        }

        // 2. 合并用户自定义共享标签词池
        rules.effectiveTagPool().forEachIndexed { idx, tag ->
            val clean = tag.trim()
            if (clean.isNotEmpty() && clean.lowercase() !in seenTags) {
                seenTags.add(clean.lowercase())
                result.add(
                    Siglip2Concept(
                        id = "custom_tag_$idx",
                        displayTag = clean,
                        promptText = "this is a photo of $clean.",
                        primaryCategory = inferPrimaryCategoryForCustomTag(clean, effectiveCats),
                        subcategory = clean,
                        isCustom = true
                    )
                )
            }
        }

        // 3. 合并自定义分类路由中的触发词
        rules.categoryRoutes.forEachIndexed { idx, route ->
            val trigger = route.triggerTag.trim()
            val targetCat = route.targetCategory.trim()
            if (trigger.isNotEmpty() && targetCat.isNotEmpty() && trigger.lowercase() !in seenTags) {
                seenTags.add(trigger.lowercase())
                result.add(
                    Siglip2Concept(
                        id = "custom_route_$idx",
                        displayTag = trigger,
                        promptText = "this is a photo of $trigger.",
                        primaryCategory = targetCat,
                        subcategory = route.targetSubcategory?.trim()?.takeIf { it.isNotEmpty() },
                        isCustom = true
                    )
                )
            }
        }

        return result
    }

    /**
     * 构建本地「重要文件与隐私防火墙」专用 SigLIP 2 概念集合：
     * 包含全部内置概念（供日常安全场景对照竞争）+ 用户自定义的重要文件关键词（如 营业执照 / 体检报告 / 车牌 / 保密资料）。
     */
    fun buildGuardConcepts(
        rules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
        customDocKeywords: List<String> = emptyList()
    ): List<Siglip2Concept> {
        val base = buildActiveConcepts(rules).toMutableList()
        val seen = base.map { it.displayTag.lowercase() }.toMutableSet()
        customDocKeywords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(32)
            .forEachIndexed { idx, kw ->
                val lower = kw.lowercase()
                if (lower in seen) {
                    val existingIdx = base.indexOfFirst { it.displayTag.equals(kw, ignoreCase = true) }
                    if (existingIdx >= 0) {
                        base[existingIdx] = base[existingIdx].copy(
                            isImportantDocProbe = true,
                            docCategoryKey = base[existingIdx].docCategoryKey ?: DOC_CAT_CUSTOM
                        )
                    }
                } else {
                    seen.add(lower)
                    base.add(
                        Siglip2Concept(
                            id = "guard_doc_kw_$idx",
                            displayTag = kw,
                            promptText = "this is a photo of important private document or sensitive item: $kw, 重要文件 $kw",
                            primaryCategory = "文档",
                            subcategory = "重要文件",
                            isCustom = true,
                            isImportantDocProbe = true,
                            docCategoryKey = DOC_CAT_CUSTOM
                        )
                    )
                }
            }
        return base
    }

    /**
     * 纯 Kotlin 零样本「重要文件 + 隐私敏感」双维度评估（v3.1.0 双重门控 + 全量可解释输出，100% JVM 可单测）：
     * - 支持按 [enabledDocCategories] 精确启用/关闭 6 类重要文件子类（如单独关闭易误伤日常截图的票据账单）；
     * - 采用「绝对阈值 docThreshold」+「非文档对照 Margin (docScore - bestNonDocScore >= minNonDocMargin)」双重门控，
     *   并将普通截图/聊天界面/表情包/书籍课件等均纳入负样本对照，大幅压低日常图误伤；
     * - 完整输出各探针分值与最高日常对照场景名，供透明审核与单图诊断器展示。
     */
    fun scoreImportantDocFromEmbedding(
        rawImageEmbedding: FloatArray,
        textCache: CachedTextEmbeddings,
        docThreshold: Float = 0.28f,
        logitScaleExp: Float = DEFAULT_LOGIT_SCALE_EXP,
        logitBias: Float = DEFAULT_LOGIT_BIAS,
        enabledDocCategories: Set<String> = DEFAULT_ENABLED_DOC_CATEGORIES,
        minNonDocMargin: Float = -0.06f
    ): ImportantDocProbeResult {
        val dim = textCache.embedDim
        if (dim <= 0 || rawImageEmbedding.size < dim || textCache.conceptCount == 0) {
            return ImportantDocProbeResult(0f, emptyList(), 0f, 0f)
        }
        val img = rawImageEmbedding.copyOf(dim)
        l2NormalizeInPlace(img)

        val n = textCache.conceptCount
        val vectors = textCache.vectors
        val docHits = mutableListOf<Pair<String, Float>>()
        val allDocScores = mutableListOf<Pair<String, Float>>()
        var maxDocScore = 0f
        var bestNonDocScore = 0f
        var bestNonDocLabel = ""
        var maxExplicitProb = 0f
        var maxSuggestiveProb = 0f
        var safeAnchorProb = 0f

        for (i in 0 until n) {
            var dot = 0f
            val base = i * dim
            for (k in 0 until dim) {
                dot += img[k] * vectors[base + k]
            }
            val prob = sigmoid(logitScaleExp * dot + logitBias)
            val concept = textCache.concepts[i]
            when {
                concept.id == "nsfw_safe_anchor" -> safeAnchorProb = prob
                concept.nsfwWeight >= 0.8f -> if (prob > maxExplicitProb) maxExplicitProb = prob
                concept.nsfwWeight >= 0.35f -> if (prob > maxSuggestiveProb) maxSuggestiveProb = prob
            }
            if (concept.isImportantDocProbe) {
                val catKey = concept.docCategoryKey ?: DOC_CAT_CUSTOM
                val categoryEnabled = enabledDocCategories.isEmpty() || catKey in enabledDocCategories
                if (categoryEnabled) {
                    allDocScores.add(concept.displayTag to prob)
                    if (prob > maxDocScore) maxDocScore = prob
                    if (prob >= docThreshold) {
                        docHits.add(concept.displayTag to prob)
                    }
                }
            } else if (!concept.isNsfwProbeOnly) {
                // 所有非重要文档探针（含日常风景、人物、普通手机/聊天截图、表情包、普通书籍课件）均作为竞争负锚点
                if (prob > bestNonDocScore) {
                    bestNonDocScore = prob
                    bestNonDocLabel = concept.displayTag
                }
            }
        }

        val nsfwScore = when {
            maxExplicitProb >= 0.25f -> (0.72f + (maxExplicitProb - 0.25f) * 0.35f).coerceIn(0.72f, 0.98f)
            maxSuggestiveProb >= 0.28f && maxSuggestiveProb > safeAnchorProb * 1.15f ->
                (0.36f + (maxSuggestiveProb - 0.28f) * 0.45f).coerceIn(0.36f, 0.68f)
            else -> (maxExplicitProb * 0.4f + maxSuggestiveProb * 0.2f).coerceIn(0.01f, 0.25f)
        }

        // 双重门控抑误判：若常规日常场景显著高于重要文件探针（且非极高置信证件），判定为日常图误触并抑制
        val marginGap = maxDocScore - bestNonDocScore
        val strongNonDocDominance = bestNonDocScore > 0f &&
            marginGap < minNonDocMargin &&
            maxDocScore < (docThreshold + 0.24f)
        val ratioDominance = bestNonDocScore > maxDocScore * 1.35f && maxDocScore < (docThreshold + 0.20f)
        val marginSuppressed = maxDocScore >= docThreshold && (strongNonDocDominance || ratioDominance)

        val effectiveDocScore = if (marginSuppressed) {
            (maxDocScore * 0.60f).coerceAtMost((docThreshold - 0.01f).coerceAtLeast(0f))
        } else {
            maxDocScore
        }
        val filteredLabels = if (!marginSuppressed && effectiveDocScore >= docThreshold) {
            docHits.sortedByDescending { it.second }.map { it.first }.distinct().take(4)
        } else {
            emptyList()
        }
        val topDocScoreMap = linkedMapOf<String, Float>()
        allDocScores
            .sortedByDescending { it.second }
            .forEach { (label, score) ->
                if (label !in topDocScoreMap && topDocScoreMap.size < 8) {
                    topDocScoreMap[label] = score
                }
            }

        return ImportantDocProbeResult(
            maxDocScore = effectiveDocScore.coerceIn(0f, 1f),
            matchedLabels = filteredLabels,
            nsfwScore = nsfwScore,
            bestNonDocScore = bestNonDocScore.coerceIn(0f, 1f),
            bestNonDocLabel = bestNonDocLabel,
            docLabelScores = topDocScoreMap,
            rawMaxDocScore = maxDocScore.coerceIn(0f, 1f),
            marginSuppressed = marginSuppressed
        )
    }

    private fun inferPrimaryCategoryForCustomTag(tag: String, effectiveCategories: List<String>): String {
        val lower = tag.lowercase()
        effectiveCategories.firstOrNull { it.equals(tag, ignoreCase = true) }?.let { return it }
        return when {
            lower.contains("猫") || lower.contains("狗") || lower.contains("宠") || lower.contains("动物") -> "动物"
            lower.contains("吃") || lower.contains("食") || lower.contains("饭") || lower.contains("茶") || lower.contains("咖啡") -> "美食"
            lower.contains("景") || lower.contains("山") || lower.contains("海") || lower.contains("花") || lower.contains("雪") -> "风景"
            lower.contains("动漫") || lower.contains("二次元") || lower.contains("番") || lower.contains("漫") -> "动漫"
            lower.contains("画") || lower.contains("壁纸") -> "插画"
            lower.contains("游戏") || lower.contains("手游") -> "游戏"
            lower.contains("截图") || lower.contains("界面") -> "截图"
            lower.contains("表情") || lower.contains("梗") -> "表情包"
            lower.contains("文档") || lower.contains("笔记") || lower.contains("账单") || lower.contains("证") -> "文档"
            lower.contains("人") || lower.contains("自拍") || lower.contains("cos") -> "人物"
            else -> effectiveCategories.firstOrNull() ?: "其他"
        }
    }

    fun computeFingerprint(concepts: List<Siglip2Concept>, textModelSignature: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(textModelSignature.toString().toByteArray(Charsets.UTF_8))
        md.update(byteArrayOf(0))
        for (c in concepts) {
            md.update(c.id.toByteArray(Charsets.UTF_8))
            md.update(byteArrayOf(1))
            md.update(c.promptText.toByteArray(Charsets.UTF_8))
            md.update(byteArrayOf(2))
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * 确保文本概念向量表已就绪：
     * - 优先秒读 `packageDir/siglip2_text_cache.bin`（<5ms，不加载 text_model_int8.onnx）
     * - 若缓存缺失或概念指纹变化，则临时加载 `text_model_int8.onnx` 批量编码并原子写盘，随后立即释放 text_model 内存！
     */
    fun loadOrBuildTextEmbeddings(
        packageDir: File,
        textModelFile: File,
        tokenizerFile: File,
        concepts: List<Siglip2Concept>
    ): CachedTextEmbeddings {
        val fingerprint = computeFingerprint(concepts, textModelFile.length())
        val cacheFile = File(packageDir, CACHE_FILE_NAME)

        readCacheIfValid(cacheFile, concepts, fingerprint)?.let { cached ->
            return cached
        }

        if (!textModelFile.exists()) error("缺少 SigLIP 2 文本编码器: ${textModelFile.name}")
        if (!tokenizerFile.exists()) error("缺少 SigLIP 2 分词器词表: ${tokenizerFile.name}")

        Log.i(TAG, "正在首次构建 SigLIP 2 零样本多语言文本特征缓存（${concepts.size} 个概念）...")
        val tokenizer = SentencePieceLiteTokenizer.fromFile(tokenizerFile)
        val encodedTokens = concepts.map { concept ->
            tokenizer.encodeToFixedLength(
                text = concept.promptText,
                maxLength = SentencePieceLiteTokenizer.DEFAULT_MAX_LENGTH,
                lowercase = true,
                appendEos = true
            )
        }

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            setIntraOpNumThreads(cores)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        var embedDim = 0
        val allVectors = ArrayList<FloatArray>(concepts.size)

        try {
            env.createSession(textModelFile.absolutePath, opts).use { session ->
                val inputName = session.inputNames.firstOrNull { it.contains("input_ids", ignoreCase = true) }
                    ?: session.inputNames.first()
                val preferredOutIdx = findEmbeddingOutputIndex(session)

                val seqLen = SentencePieceLiteTokenizer.DEFAULT_MAX_LENGTH
                for (start in encodedTokens.indices step TEXT_BATCH_SIZE) {
                    val end = minOf(start + TEXT_BATCH_SIZE, encodedTokens.size)
                    val batchSize = end - start
                    val packed = LongArray(batchSize * seqLen)
                    for (i in 0 until batchSize) {
                        System.arraycopy(encodedTokens[start + i], 0, packed, i * seqLen, seqLen)
                    }
                    val shape = longArrayOf(batchSize.toLong(), seqLen.toLong())
                    OnnxTensor.createTensor(env, LongBuffer.wrap(packed), shape).use { inputTensor ->
                        session.run(mapOf(inputName to inputTensor)).use { result ->
                            val tensor = result[preferredOutIdx] as? OnnxTensor
                                ?: error("SigLIP 2 text_model 输出不是有效张量")
                            val flat = extractFloatArray(tensor)
                            val rows = LocalOnnxClassifierService.splitBatchedOutput(flat, batchSize)
                            if (rows.size != batchSize || rows.first().isEmpty()) {
                                error("SigLIP 2 text_model 批次输出异常: flat=${flat.size}, batch=$batchSize")
                            }
                            if (embedDim == 0) embedDim = rows[0].size
                            for (row in rows) {
                                l2NormalizeInPlace(row)
                                allVectors.add(row)
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { opts.close() }
        }

        if (embedDim <= 0 || allVectors.size != concepts.size) {
            error("SigLIP 2 文本特征编码数量不匹配")
        }

        val flattened = FloatArray(concepts.size * embedDim)
        allVectors.forEachIndexed { idx, vec ->
            System.arraycopy(vec, 0, flattened, idx * embedDim, embedDim)
        }

        val built = CachedTextEmbeddings(
            concepts = concepts,
            embedDim = embedDim,
            vectors = flattened,
            fingerprint = fingerprint
        )
        writeCacheAtomic(cacheFile, built)
        Log.i(TAG, "SigLIP 2 文本缓存构建完毕并已释放文本编码器：${concepts.size}×$embedDim (${cacheFile.length() / 1024} KB)")
        return built
    }

    /**
     * 在视觉或文本编码器输出中精确挑选 pooled 2D 嵌入张量（优先 `pooler_output` / `image_embeds` / `text_embeds`）
     */
    fun findEmbeddingOutputIndex(session: OrtSession): Int {
        val names = session.outputNames.toList()
        val preferredKeys = listOf("pooler_output", "image_embeds", "text_embeds", "embeds")
        for (key in preferredKeys) {
            val idx = names.indexOfFirst { it.equals(key, ignoreCase = true) || it.contains(key, ignoreCase = true) }
            if (idx >= 0) return idx
        }
        // 兜底：选第一个 2D 输出 [B, D]
        val infos = session.outputInfo
        names.forEachIndexed { idx, name ->
            val ti = infos[name]?.info as? TensorInfo
            if (ti != null && ti.shape.size == 2) return idx
        }
        return (names.size - 1).coerceAtLeast(0)
    }

    /**
     * 纯 Kotlin 零样本多标签 Sigmoid 打分与相册分类路由（100% 支持纯 JVM 单元测试）：
     * - 对图像特征 L2 归一化，与每个概念向量做点乘
     * - `prob = sigmoid(logitScaleExp * dot + logitBias)`
     * - 独立多标签输出 + 主/子分类决策 + NSFW 校准 + 自定义路由与屏蔽词生效
     */
    fun scoreImageEmbedding(
        imageId: String,
        rawImageEmbedding: FloatArray,
        textCache: CachedTextEmbeddings,
        detailCategories: Set<String> = DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
        isGif: Boolean = false,
        rules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
        logitScaleExp: Float = DEFAULT_LOGIT_SCALE_EXP,
        logitBias: Float = DEFAULT_LOGIT_BIAS
    ): OnnxTagParser.OnnxParsedPrediction {
        val dim = textCache.embedDim
        if (dim <= 0 || rawImageEmbedding.size < dim || textCache.conceptCount == 0) {
            return OnnxTagParser.OnnxParsedPrediction(
                result = ClassificationResult(
                    id = imageId,
                    category = "其他",
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = 0f,
                    error = "SigLIP 2 图像特征维度不匹配 (${rawImageEmbedding.size} vs $dim)"
                ),
                needsCloudRefinement = true,
                topScore = 0f
            )
        }

        val img = rawImageEmbedding.copyOf(dim)
        l2NormalizeInPlace(img)

        val blocked = rules.blockedTags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val aliasMap = rules.customAliases.entries.associate { it.key.trim().lowercase() to it.value.trim() }

        val n = textCache.conceptCount
        val vectors = textCache.vectors
        val scored = ArrayList<Pair<Siglip2Concept, Float>>(n)

        var maxExplicitProb = 0f
        var maxSuggestiveProb = 0f
        var safeAnchorProb = 0f

        for (i in 0 until n) {
            var dot = 0f
            val base = i * dim
            for (k in 0 until dim) {
                dot += img[k] * vectors[base + k]
            }
            val logit = logitScaleExp * dot + logitBias
            val prob = sigmoid(logit)
            val concept = textCache.concepts[i]
            when {
                concept.id == "nsfw_safe_anchor" -> safeAnchorProb = prob
                concept.nsfwWeight >= 0.8f -> if (prob > maxExplicitProb) maxExplicitProb = prob
                concept.nsfwWeight >= 0.35f -> if (prob > maxSuggestiveProb) maxSuggestiveProb = prob
            }
            if (!concept.isNsfwProbeOnly) {
                scored.add(concept to prob)
            }
        }

        scored.sortByDescending { it.second }

        // Sigmoid 零样本概率通常集中在 0.05~0.75（非互斥独立二分类），映射用户阈值为合理区间
        val absThreshold = (rules.safeGeneralThreshold * 0.28f).coerceIn(0.05f, 0.25f)
        val topProb = scored.firstOrNull()?.second ?: 0f
        val relThreshold = (topProb * 0.35f).coerceAtLeast(0.025f)

        val selectedConcepts = mutableListOf<Pair<Siglip2Concept, Float>>()
        for ((concept, prob) in scored) {
            val mappedName = aliasMap[concept.displayTag.lowercase()]?.takeIf { it.isNotBlank() } ?: concept.displayTag
            if (mappedName.lowercase() in blocked || concept.displayTag.lowercase() in blocked) continue
            if (prob >= absThreshold || (selectedConcepts.size < 3 && prob >= relThreshold)) {
                selectedConcepts.add(concept to prob)
                if (selectedConcepts.size >= rules.safeMaxTags) break
            }
        }

        // 极端冷门图片兜底至少输出前 2 个最相近概念，避免空标签
        if (selectedConcepts.isEmpty() && scored.isNotEmpty()) {
            scored.take(2).forEach { (c, p) ->
                if (c.displayTag.lowercase() !in blocked) selectedConcepts.add(c to p)
            }
        }

        val finalTags = linkedSetOf<String>()
        if (isGif) finalTags.add("动图")
        selectedConcepts.forEach { (concept, _) ->
            val mapped = aliasMap[concept.displayTag.lowercase()]?.takeIf { it.isNotBlank() } ?: concept.displayTag
            finalTags.add(mapped)
        }
        val tagList = finalTags.take(rules.safeMaxTags)

        // 主分类与子分类决策：1. 优先命中用户自定义路由 2. 命中最高分概念 3. 对齐共享主分类表
        val allowedCategories = rules.effectiveCategories()
        val matchedRoute = rules.categoryRoutes.firstOrNull { route ->
            val trig = route.triggerTag.trim()
            trig.isNotEmpty() && (
                selectedConcepts.any { it.first.displayTag.equals(trig, ignoreCase = true) } ||
                    tagList.any { it.equals(trig, ignoreCase = true) }
                )
        }

        val bestConcept = selectedConcepts.firstOrNull()?.first
        val rawCategory = matchedRoute?.targetCategory?.takeIf { it.isNotBlank() }
            ?: bestConcept?.primaryCategory
            ?: "其他"
        val resolvedCategory = allowedCategories.firstOrNull { it.equals(rawCategory, ignoreCase = true) }
            ?: rawCategory
        val resolvedSubcategory = matchedRoute?.targetSubcategory?.takeIf { it.isNotBlank() }
            ?: bestConcept?.subcategory

        // NSFW 分值校准
        val nsfwScore = when {
            maxExplicitProb >= 0.25f -> (0.72f + (maxExplicitProb - 0.25f) * 0.35f).coerceIn(0.72f, 0.98f)
            maxSuggestiveProb >= 0.28f && maxSuggestiveProb > safeAnchorProb * 1.15f ->
                (0.36f + (maxSuggestiveProb - 0.28f) * 0.45f).coerceIn(0.36f, 0.68f)
            else -> (maxExplicitProb * 0.4f + maxSuggestiveProb * 0.2f).coerceIn(0.01f, 0.25f)
        }

        val confidence = when {
            topProb >= 0.50f -> (0.85f + (topProb - 0.50f) * 0.26f).coerceIn(0.85f, 0.98f)
            topProb >= 0.15f -> (0.65f + (topProb - 0.15f) * 0.57f).coerceIn(0.65f, 0.85f)
            else -> (0.42f + topProb * 1.4f).coerceIn(0.35f, 0.65f)
        }

        // 与 WD14 / Camie v2 一致：零样本标签模型仅输出分类与标签，不拼接冗余前缀描述
        val needsRefinement = resolvedCategory in detailCategories || topProb < absThreshold

        return OnnxTagParser.OnnxParsedPrediction(
            result = ClassificationResult(
                id = imageId,
                category = resolvedCategory,
                subcategory = resolvedSubcategory,
                tags = tagList,
                description = null,
                confidence = confidence,
                nsfw = nsfwScore
            ),
            needsCloudRefinement = needsRefinement,
            topScore = topProb
        )
    }

    internal fun l2NormalizeInPlace(vec: FloatArray) {
        var sumSq = 0.0
        for (v in vec) sumSq += (v * v).toDouble()
        val norm = sqrt(sumSq).toFloat()
        if (norm > 1e-8f) {
            val inv = 1f / norm
            for (i in vec.indices) vec[i] *= inv
        }
    }

    private fun sigmoid(x: Float): Float {
        val clamped = x.coerceIn(-40f, 40f)
        return (1.0 / (1.0 + exp((-clamped).toDouble()))).toFloat()
    }

    private fun extractFloatArray(tensor: OnnxTensor): FloatArray {
        tensor.floatBuffer?.let { fb ->
            val out = FloatArray(fb.remaining())
            fb.get(out)
            return out
        }
        return FloatArray(0)
    }

    private fun readCacheIfValid(
        cacheFile: File,
        concepts: List<Siglip2Concept>,
        expectedFingerprint: String
    ): CachedTextEmbeddings? {
        if (!cacheFile.exists() || cacheFile.length() < 64L) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(cacheFile))).use { dis ->
                val magic = dis.readInt()
                val version = dis.readInt()
                if (magic != CACHE_MAGIC || version != CACHE_VERSION) return null
                val fp = dis.readUTF()
                if (fp != expectedFingerprint) return null
                val count = dis.readInt()
                val dim = dis.readInt()
                if (count != concepts.size || dim <= 0 || dim > 4096) return null
                val total = count * dim
                val vectors = FloatArray(total)
                for (i in 0 until total) {
                    vectors[i] = dis.readFloat()
                }
                CachedTextEmbeddings(
                    concepts = concepts,
                    embedDim = dim,
                    vectors = vectors,
                    fingerprint = fp
                )
            }
        }.getOrNull()
    }

    private fun writeCacheAtomic(cacheFile: File, data: CachedTextEmbeddings) {
        runCatching {
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { dos ->
                dos.writeInt(CACHE_MAGIC)
                dos.writeInt(CACHE_VERSION)
                dos.writeUTF(data.fingerprint)
                dos.writeInt(data.conceptCount)
                dos.writeInt(data.embedDim)
                for (v in data.vectors) {
                    dos.writeFloat(v)
                }
                dos.flush()
            }
            if (!tmp.renameTo(cacheFile)) {
                tmp.copyTo(cacheFile, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            Log.w(TAG, "写入 SigLIP 2 文本缓存失败: ${it.message}")
        }
    }
}
