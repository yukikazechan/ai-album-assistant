package com.example.albumassistant.data.service

/**
 * 本地 ONNX 按标签自动归类规则：
 * 当图片命中 [triggerTag]（支持填写英文原标签或规范中文名）时，自动归入指定主分类与可选子分类。
 */
data class OnnxCategoryRoute(
    val triggerTag: String = "",
    val targetCategory: String = "",
    val targetSubcategory: String? = null
)

/**
 * 本地 ONNX 标签中文化与规范化配置（纯数据类，可直接 JSON 持久化到 DataStore / ClassificationConfig）
 */
data class OnnxTagRulesConfig(
    val languageMode: String = LANG_ZH,
    val filterNoiseTags: Boolean = true,
    val generalThreshold: Float = 0.36f,
    val characterThreshold: Float = 0.65f,
    val maxTags: Int = 8,
    val customAliases: Map<String, String> = emptyMap(),
    val blockedTags: List<String> = emptyList(),
    val categoryRoutes: List<OnnxCategoryRoute> = emptyList(),
    // 统一解耦的共享词表（标签是标签，决策是决策：LLM / 决策模型 / 本地 ONNX 三端共用互通）
    val sharedCategories: List<String>? = null,
    val sharedTagPool: List<String>? = null,
    val decisionTagSource: String? = null // preset | onnx_common | custom
) {
    val safeLanguageMode: String
        get() = when (languageMode.lowercase()) {
            LANG_BILINGUAL -> LANG_BILINGUAL
            LANG_EN -> LANG_EN
            else -> LANG_ZH
        }

    val safeGeneralThreshold: Float
        get() = generalThreshold.coerceIn(0.15f, 0.85f)

    val safeCharacterThreshold: Float
        get() = characterThreshold.coerceIn(0.25f, 0.95f)

    val safeMaxTags: Int
        get() = maxTags.coerceIn(2, 16)

    val safeDecisionTagSource: String
        get() = when (decisionTagSource?.lowercase()) {
            DECISION_TAGS_ONNX_COMMON -> DECISION_TAGS_ONNX_COMMON
            DECISION_TAGS_CAMIE_COMMON -> DECISION_TAGS_CAMIE_COMMON
            DECISION_TAGS_CUSTOM -> DECISION_TAGS_CUSTOM
            else -> DECISION_TAGS_PRESET
        }

    fun effectiveCategories(): List<String> {
        val custom = sharedCategories.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (custom.isNotEmpty()) custom else DecisionModelCodec.DEFAULT_CATEGORIES
    }

    fun effectiveTagPool(): List<String> =
        sharedTagPool.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * 解析决策模型本次要评估的标签集合（空列表代表使用内置 16 项视觉标签）
     */
    fun effectiveDecisionTags(): List<String> = when (safeDecisionTagSource) {
        DECISION_TAGS_ONNX_COMMON -> ONNX_COMMON_DECISION_TAGS
        DECISION_TAGS_CAMIE_COMMON -> CAMIE_COMMON_DECISION_TAGS
        DECISION_TAGS_CUSTOM -> effectiveTagPool()
        else -> emptyList()
    }

    fun summaryForRunMode(
        aiRunMode: String,
        activeOnnxTagCount: Int = 0,
        localOfflineEngine: String = com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX
    ): String {
        val lang = when (safeLanguageMode) {
            LANG_BILINGUAL -> "双语输出"
            LANG_EN -> "英文输出"
            else -> "中文输出"
        }
        return when (aiRunMode) {
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> {
                if (localOfflineEngine == com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_MNN) {
                    val catCount = effectiveCategories().size
                    val poolCount = effectiveTagPool().size
                    if (poolCount > 0) "MNN 自由打标 · 参考 $catCount 主分类 / $poolCount 自定义词"
                    else "MNN 自由打标 · 参考 $catCount 个共享主分类"
                } else {
                    val countLabel = if (activeOnnxTagCount > 0) "${activeOnnxTagCount} 词全量表" else "模型自带全量表"
                    "用$countLabel · $lang"
                }
            }
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION,
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE -> {
                val poolCount = effectiveTagPool().size
                val decLabel = when (safeDecisionTagSource) {
                    DECISION_TAGS_ONNX_COMMON -> "生效中：WD14 高频 24 项"
                    DECISION_TAGS_CAMIE_COMMON -> "生效中：Camie 特色 24 项"
                    DECISION_TAGS_CUSTOM -> if (poolCount > 0) "生效中：我的自定义 ($poolCount/24)" else "自定义为空 · 回退内置 16 项"
                    else -> "生效中：内置通用 16 项"
                }
                decLabel
            }
            else -> {
                val catCount = effectiveCategories().size
                val poolCount = effectiveTagPool().size
                if (poolCount > 0) "自由打标 · 参考 $catCount 主分类 / $poolCount 自定义词"
                else "自由打标 · 参考 $catCount 个共享主分类"
            }
        }
    }

    val summaryLabel: String
        get() {
            val decLabel = when (safeDecisionTagSource) {
                DECISION_TAGS_ONNX_COMMON -> "决策用WD14精选24项"
                DECISION_TAGS_CAMIE_COMMON -> "决策用Camie精选24项"
                DECISION_TAGS_CUSTOM -> "决策用自定义(${effectiveTagPool().size})"
                else -> "决策用内置16项"
            }
            val lang = when (safeLanguageMode) {
                LANG_BILINGUAL -> "ONNX双语"
                LANG_EN -> "ONNX英文"
                else -> "ONNX中文"
            }
            val aliasNote = if (customAliases.isNotEmpty()) " · ${customAliases.size}条译名" else ""
            return "$decLabel · $lang$aliasNote"
        }

    companion object {
        const val LANG_ZH = "zh"
        const val LANG_BILINGUAL = "bilingual"
        const val LANG_EN = "en"

        const val DECISION_TAGS_PRESET = "preset"
        const val DECISION_TAGS_ONNX_COMMON = "onnx_common"
        const val DECISION_TAGS_CAMIE_COMMON = "camie_common"
        const val DECISION_TAGS_CUSTOM = "custom"

        /**
         * 供决策模型直接复用的 24 项 WD14 高频视觉标签（服饰/发色/二次元/场景）
         */
        val ONNX_COMMON_DECISION_TAGS: List<String> = listOf(
            "二次元", "插画", "漫画", "写实摄影", "Cosplay", "壁纸",
            "金发", "白发", "黑发", "双马尾", "兽耳", "翅膀",
            "黑丝", "白丝", "校服", "泳装", "和服", "旗袍",
            "赛博朋克", "风景", "夜景", "樱花", "美食", "猫咪"
        )

        /**
         * 供决策模型直接复用的 24 项 Camie v2 特色词表（涵盖 2024~2026 新番画风、媒介技法、构图氛围与高频题材，无需下载 Camie 模型即可启用）
         */
        val CAMIE_COMMON_DECISION_TAGS: List<String> = listOf(
            "厚涂插画", "水彩画", "像素画", "3D渲染", "Q版", "线稿",
            "异色瞳", "精灵耳", "女仆装", "哥特萝莉", "机甲", "奇幻魔法",
            "电影光效", "逆光", "霓虹灯光", "星空银河", "古风建筑", "校园日常",
            "表情包", "界面截图", "文字文档", "宠物动物", "高精壁纸", "游戏立绘"
        )

        val PRESET_ALBUM_ZH = OnnxTagRulesConfig(
            languageMode = LANG_ZH,
            filterNoiseTags = true,
            generalThreshold = 0.36f,
            characterThreshold = 0.65f,
            maxTags = 8
        )

        val PRESET_ANIME_DETAIL = OnnxTagRulesConfig(
            languageMode = LANG_ZH,
            filterNoiseTags = true,
            generalThreshold = 0.28f,
            characterThreshold = 0.58f,
            maxTags = 12
        )

        val PRESET_RAW_DANBOORU = OnnxTagRulesConfig(
            languageMode = LANG_EN,
            filterNoiseTags = false,
            generalThreshold = 0.36f,
            characterThreshold = 0.65f,
            maxTags = 14
        )
    }
}

data class OnnxTagPreviewResult(
    val category: String,
    val subcategory: String?,
    val tags: List<String>
)

/**
 * 本地 ONNX 开源视觉标签（WD14 / Camie v2 / PixAI）内置中文化词典、水标签过滤器与规则引擎。
 */
object OnnxTagLocalization {

    /**
     * 一键填入的高频自定义改名示例
     */
    val QUICK_ALIAS_SUGGESTIONS: List<Pair<String, String>> = listOf(
        "black thighhighs" to "黑丝",
        "white thighhighs" to "白丝",
        "cat ears" to "猫耳",
        "swimsuit" to "泳装",
        "maid" to "女仆装",
        "cyberpunk" to "赛博朋克"
    )

    /**
     * 一键添加的常见自动归类模板
     */
    val QUICK_ROUTE_SUGGESTIONS: List<OnnxCategoryRoute> = listOf(
        OnnxCategoryRoute("Cosplay", "人物", "Cosplay"),
        OnnxCategoryRoute("猫咪", "自然", "萌宠"),
        OnnxCategoryRoute("黑丝", "插画", "丝袜美图"),
        OnnxCategoryRoute("赛博朋克", "壁纸", "科幻"),
        OnnxCategoryRoute("和服", "插画", "古风服饰"),
        OnnxCategoryRoute("风景", "自然", "风景")
    )

    /**
     * Danbooru 构图/计数类低检索价值水标签（开启「过滤水标签」后自动隐藏，避免污染个人相册标签云）
     */
    val NOISE_DANBOORU_TAGS: Set<String> = setOf(
        "1girl", "2girls", "3girls", "4girls", "5girls", "6+girls", "multiple girls",
        "1boy", "2boys", "3boys", "multiple boys", "1other", "multiple others", "no humans", "solo", "solo focus",
        "looking at viewer", "looking back", "looking away", "looking to the side", "looking up", "looking down",
        "simple background", "white background", "grey background", "black background", "gradient background",
        "transparent background", "colored background", "blue background", "pink background",
        "upper body", "lower body", "cowboy shot", "portrait", "from behind", "from side", "from above", "from below",
        "open mouth", "closed mouth", "parted lips", "closed eyes", "one eye closed", "half-closed eyes",
        "bare shoulders", "collarbone", "cleavage", "navel", "midriff", "thighs", "zettai ryouiki",
        "breasts", "small breasts", "medium breasts", "large breasts", "huge breasts", "flat chest",
        "long sleeves", "short sleeves", "sleeveless", "wide sleeves", "detached sleeves", "puffy sleeves",
        "hair ornament", "hairclip", "hairband", "hair ribbon", "hair bow", "hair between eyes",
        "sidelocks", "blunt bangs", "swept bangs", "parted bangs", "floating hair", "very long hair",
        "multicolored hair", "two-tone hair", "gradient hair", "streaked hair",
        "jewelry", "earrings", "necklace", "bracelet", "ring", "brooch", "buttons", "frills", "lace", "bow",
        "highres", "absurdres", "incredibly absurdres", "lowres", "jpeg artifacts",
        "commentary request", "english commentary", "commentary", "bad id", "bad pixiv id",
        "artist request", "character request", "tagme", "check translation",
        "translated", "translation request", "checkered", "striped", "plaid", "polka dot",
        "holding", "hands up", "hand on hip", "arms up", "crossed legs", "kneeling", "leaning forward",
        "outstretched arm", "v", "peace sign", "pointing", "heart", "sparkle", "light particles", "petals",
        "blurry", "blurry background", "chromatic aberration", "vignetting", "letterboxed",
        "signature", "watermark", "artist name", "dated", "text focus", "english text", "japanese text",
        "chinese text", "speech bubble", "thought bubble", "border", "white border", "frame"
    )

    /**
     * 内置 240+ 高频 Danbooru / WD14 视觉标签 → 自然简体中文词典
     */
    val BUILTIN_ZH_TAG_MAP: Map<String, String> = mapOf(
        // 发色与发型
        "blonde hair" to "金发",
        "yellow hair" to "金发",
        "white hair" to "白发",
        "silver hair" to "银发",
        "grey hair" to "灰发",
        "black hair" to "黑发",
        "brown hair" to "棕发",
        "pink hair" to "粉发",
        "blue hair" to "蓝发",
        "light blue hair" to "浅蓝发",
        "dark blue hair" to "深蓝发",
        "red hair" to "红发",
        "orange hair" to "橘发",
        "purple hair" to "紫发",
        "light purple hair" to "浅紫发",
        "green hair" to "绿发",
        "aqua hair" to "水蓝发",
        "long hair" to "长发",
        "short hair" to "短发",
        "medium hair" to "中长发",
        "twintails" to "双马尾",
        "low twintails" to "低双马尾",
        "ponytail" to "马尾",
        "high ponytail" to "高马尾",
        "side ponytail" to "侧马尾",
        "braid" to "麻花辫",
        "twin braids" to "双麻花辫",
        "single braid" to "单麻花辫",
        "hair bun" to "丸子头",
        "double bun" to "双丸子头",
        "ahoge" to "呆毛",
        "bob cut" to "波波头",
        "hime cut" to "姬发式",
        "curly hair" to "卷发",
        "wavy hair" to "波浪发",
        "drill hair" to "螺旋双马尾",

        // 瞳色与特征
        "blue eyes" to "蓝瞳",
        "red eyes" to "红瞳",
        "green eyes" to "绿瞳",
        "yellow eyes" to "金瞳",
        "golden eyes" to "金瞳",
        "purple eyes" to "紫瞳",
        "pink eyes" to "粉瞳",
        "brown eyes" to "棕瞳",
        "black eyes" to "黑瞳",
        "grey eyes" to "灰瞳",
        "orange eyes" to "橙瞳",
        "heterochromia" to "异色瞳",
        "glowing eyes" to "发光瞳",
        "pointy ears" to "精灵耳",
        "elf" to "精灵",
        "cat ears" to "猫耳",
        "cat girl" to "猫娘",
        "fox ears" to "狐耳",
        "wolf ears" to "狼耳",
        "rabbit ears" to "兔耳",
        "bunny ears" to "兔耳",
        "dog ears" to "犬耳",
        "animal ears" to "兽耳",
        "tail" to "尾巴",
        "cat tail" to "猫尾",
        "fox tail" to "狐尾",
        "dragon tail" to "龙尾",
        "demon tail" to "恶魔尾",
        "horns" to "恶魔角",
        "demon horns" to "恶魔角",
        "dragon horns" to "龙角",
        "wings" to "翅膀",
        "angel wings" to "天使翼",
        "feathered wings" to "羽翼",
        "bat wings" to "蝙蝠翼",
        "halo" to "光环",
        "angel" to "天使",
        "demon" to "恶魔",
        "vampire" to "吸血鬼",
        "witch" to "魔女",
        "goddess" to "女神",

        // 服饰与丝袜配饰
        "black thighhighs" to "黑丝",
        "white thighhighs" to "白丝",
        "thighhighs" to "过膝袜",
        "black pantyhose" to "黑丝",
        "white pantyhose" to "白丝",
        "pantyhose" to "连裤袜",
        "stockings" to "丝袜",
        "black legwear" to "黑丝",
        "white legwear" to "白丝",
        "fishnets" to "渔网袜",
        "kneehighs" to "中筒袜",
        "socks" to "袜子",
        "garter straps" to "吊带袜",
        "torn pantyhose" to "破洞黑丝",
        "torn thighhighs" to "破洞过膝袜",
        "school uniform" to "校服",
        "sailor uniform" to "水手服",
        "serafuku" to "水手服",
        "blazer" to "西装校服",
        "maid" to "女仆装",
        "maid headdress" to "女仆头饰",
        "dress" to "连衣裙",
        "white dress" to "白裙",
        "black dress" to "黑裙",
        "red dress" to "红裙",
        "blue dress" to "蓝裙",
        "wedding dress" to "婚纱",
        "bride" to "新娘",
        "evening gown" to "礼服",
        "gothic lolita" to "哥特萝莉",
        "lolita fashion" to "洛丽塔",
        "skirt" to "短裙",
        "pleated skirt" to "百褶裙",
        "miniskirt" to "超短裙",
        "kimono" to "和服",
        "yukata" to "浴衣",
        "japanese clothes" to "和风服饰",
        "hanfu" to "汉服",
        "chinese clothes" to "古风汉服",
        "china dress" to "旗袍",
        "cheongsam" to "旗袍",
        "swimsuit" to "泳装",
        "one-piece swimsuit" to "连体泳衣",
        "school swimsuit" to "死库水",
        "bikini" to "比基尼",
        "lingerie" to "内衣",
        "underwear" to "内衣",
        "pajamas" to "睡衣",
        "playboy bunny" to "兔女郎",
        "bunny suit" to "兔女郎",
        "leotard" to "紧身衣",
        "bodysuit" to "紧身战斗服",
        "plugsuit" to "战斗服",
        "armor" to "铠甲",
        "knight" to "骑士",
        "military uniform" to "军装",
        "nurse" to "护士装",
        "miko" to "巫女服",
        "hoodie" to "卫衣",
        "sweater" to "毛衣",
        "cardigan" to "开衫",
        "jacket" to "夹克",
        "coat" to "大衣",
        "cape" to "披风",
        "cloak" to "斗篷",
        "shirt" to "衬衫",
        "white shirt" to "白衬衫",
        "suit" to "西装",
        "shorts" to "短裤",
        "jeans" to "牛仔裤",
        "glasses" to "眼镜",
        "sunglasses" to "墨镜",
        "hat" to "帽子",
        "beret" to "贝雷帽",
        "witch hat" to "魔女帽",
        "crown" to "皇冠",
        "tiara" to "头冠",
        "choker" to "项圈",
        "scarf" to "围巾",
        "necktie" to "领带",
        "gloves" to "手套",
        "black gloves" to "黑手套",
        "white gloves" to "白手套",
        "boots" to "长靴",
        "thigh boots" to "过膝靴",
        "high heels" to "高跟鞋",
        "barefoot" to "赤脚",
        "headphones" to "耳机",
        "umbrella" to "雨伞",
        "parasol" to "阳伞",

        // 表情与姿态
        "smile" to "微笑",
        "grin" to "灿笑",
        "blush" to "脸红",
        "shy" to "害羞",
        "wink" to "眨眼",
        "crying" to "哭泣",
        "tears" to "泪目",
        "angry" to "生气",
        "expressionless" to "面无表情",
        "smug" to "得意",
        "sitting" to "坐姿",
        "standing" to "站姿",
        "lying" to "躺姿",
        "on back" to "仰躺",
        "sleeping" to "睡颜",
        "stretching" to "伸懒腰",
        "dancing" to "舞蹈",
        "floating" to "悬浮",
        "flying" to "飞翔",
        "fighting" to "战斗",
        "hugging" to "拥抱",
        "holding hands" to "牵手",
        "kiss" to "亲吻",
        "yuri" to "百合",
        "couple" to "情侣",
        "full body" to "全身",
        "close-up" to "特写",

        // 道具与奇幻元素
        "sword" to "剑",
        "katana" to "武士刀",
        "weapon" to "武器",
        "gun" to "枪械",
        "rifle" to "步枪",
        "bow (weapon)" to "弓箭",
        "spear" to "长枪",
        "staff" to "法杖",
        "scythe" to "镰刀",
        "shield" to "盾牌",
        "magic" to "魔法",
        "magic circle" to "魔法阵",
        "fire" to "火焰",
        "blue fire" to "幽蓝火焰",
        "ice" to "冰雪",
        "lightning" to "雷电",
        "electricity" to "雷电",
        "glowing" to "发光特效",
        "energy" to "能量特效",
        "flower" to "花朵",
        "flowers" to "花海",
        "rose" to "玫瑰",
        "cherry blossoms" to "樱花",
        "sunflower" to "向日葵",
        "butterfly" to "蝴蝶",
        "feather" to "羽毛",
        "feathers" to "羽毛",
        "book" to "书籍",
        "guitar" to "吉他",
        "piano" to "钢琴",
        "violin" to "小提琴",
        "microphone" to "麦克风",
        "idol" to "偶像",
        "camera" to "相机",
        "phone" to "手机",
        "smartphone" to "手机",
        "laptop" to "电脑",
        "plush toy" to "毛绒玩偶",
        "stuffed toy" to "毛绒玩偶",

        // 场景与氛围
        "scenery" to "风景",
        "landscape" to "风景",
        "no humans" to "无人风景",
        "sky" to "天空",
        "blue sky" to "蓝天",
        "cloud" to "云朵",
        "clouds" to "云海",
        "sunset" to "日落",
        "sunrise" to "日出",
        "night" to "夜景",
        "night sky" to "夜空",
        "starry sky" to "星空",
        "moon" to "月亮",
        "full moon" to "满月",
        "sunlight" to "阳光",
        "sunbeam" to "丁达尔光",
        "rain" to "雨景",
        "snow" to "雪景",
        "snowing" to "落雪",
        "winter" to "冬日",
        "summer" to "夏日",
        "autumn" to "秋景",
        "spring" to "春日",
        "ocean" to "大海",
        "sea" to "海景",
        "beach" to "海滩",
        "water" to "水面",
        "underwater" to "水下",
        "mountain" to "山脉",
        "forest" to "森林",
        "tree" to "树木",
        "grass" to "草地",
        "field" to "原野",
        "city" to "城市",
        "cityscape" to "城市天际线",
        "street" to "街景",
        "alley" to "小巷",
        "building" to "建筑",
        "architecture" to "建筑",
        "castle" to "城堡",
        "ruins" to "遗迹",
        "shrine" to "神社",
        "torii" to "鸟居",
        "church" to "教堂",
        "bridge" to "桥梁",
        "train" to "列车",
        "car" to "汽车",
        "motorcycle" to "机车",
        "classroom" to "教室",
        "school" to "校园",
        "bedroom" to "卧室",
        "bed" to "床边",
        "window" to "窗边",
        "balcony" to "阳台",
        "cafe" to "咖啡馆",
        "library" to "图书馆",
        "hot spring" to "温泉",
        "onsen" to "温泉",
        "outdoors" to "户外",
        "indoors" to "室内",
        "space" to "宇宙太空",
        "galaxy" to "银河",

        // 动物与美食
        "cat" to "猫咪",
        "kitten" to "小猫",
        "dog" to "狗狗",
        "puppy" to "小狗",
        "fox" to "狐狸",
        "wolf" to "狼",
        "rabbit" to "兔子",
        "bird" to "鸟类",
        "dragon" to "巨龙",
        "fish" to "鱼",
        "food" to "美食",
        "drink" to "饮品",
        "dessert" to "甜品",
        "cake" to "蛋糕",
        "ice cream" to "冰淇淋",
        "ramen" to "拉面",
        "sushi" to "寿司",
        "coffee" to "咖啡",
        "tea" to "茶饮",
        "fruit" to "水果",
        "strawberry" to "草莓",

        // 艺术风格与媒介
        "wallpaper" to "壁纸",
        "cyberpunk" to "赛博朋克",
        "sci-fi" to "科幻",
        "science fiction" to "科幻",
        "fantasy" to "奇幻",
        "mecha" to "机甲",
        "robot" to "机器人",
        "chibi" to "Q版",
        "pixel art" to "像素画",
        "watercolor (medium)" to "水彩画",
        "oil painting (medium)" to "油画",
        "sketch" to "草图",
        "lineart" to "线稿",
        "monochrome" to "黑白",
        "greyscale" to "黑白",
        "comic" to "漫画",
        "manga" to "漫画",
        "4koma" to "四格漫画",
        "cosplay" to "Cosplay",
        "photorealistic" to "写实摄影",
        "realistic" to "写实风格",
        "photo (medium)" to "实拍照片",
        "3d" to "3D渲染",
        "backlighting" to "逆光",
        "lens flare" to "光晕",
        "depth of field" to "景深虚化",
        "reflection" to "倒影",
        "cinematic lighting" to "电影光效",
        "neon lights" to "霓虹灯光",
        "screenshot" to "截图",
        "interface" to "界面截图",
        "webpage" to "网页截图",
        "meme" to "梗图",
        "text" to "文字",
        "original" to "原创作品"
    )

    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * 预构建的轻量 ONNX 模型标签搜索索引项（供后台线程一次性生成，避免 10,000+ 词在主线程逐键重算）
     */
    data class IndexedOnnxLabel(
        val entry: OnnxTagParser.OnnxTagEntry,
        val readable: String,
        val readableLower: String,
        val rawLower: String,
        val zh: String,
        val zhLower: String,
        val hasZhTranslation: Boolean,
        val isNoise: Boolean
    )

    /**
     * 规范单条标签的匹配键（去下划线、折叠空格、转小写；复用静态编译正则，避免循环内分配）
     */
    fun normalizeKey(raw: String): String =
        raw.trim().replace('_', ' ').replace(WHITESPACE_REGEX, " ").lowercase()

    /**
     * 批量构建 ONNX 标签表的内存检索索引（O(N)，无循环内重复 Map/Set/Regex 重建，1 万词耗时 < 15ms）
     */
    fun buildSearchIndex(
        labels: List<OnnxTagParser.OnnxTagEntry>,
        rules: OnnxTagRulesConfig
    ): List<IndexedOnnxLabel> {
        if (labels.isEmpty()) return emptyList()
        val customAliasMap = rules.customAliases.entries.associate { (k, v) ->
            normalizeKey(k) to v.trim()
        }.filterValues { it.isNotEmpty() }
        val routeTriggerKeys = rules.categoryRoutes.map { normalizeKey(it.triggerTag) }.toSet()

        val result = ArrayList<IndexedOnnxLabel>(labels.size)
        for (entry in labels) {
            if (entry.category == OnnxTagParser.CAT_RATING) continue
            val rawName = entry.name
            val readable = if (rawName.indexOf('_') >= 0) rawName.replace('_', ' ').trim() else rawName.trim()
            if (readable.isEmpty()) continue
            val readableLower = readable.lowercase()
            val rawLower = rawName.lowercase()
            val zh = customAliasMap[readableLower]
                ?: BUILTIN_ZH_TAG_MAP[readableLower]
                ?: TaxonomyNormalizer.canonicalizeSegment(readable).takeIf { !it.equals(readable, ignoreCase = true) }
                ?: readable
            val hasZh = !zh.equals(readable, ignoreCase = true)
            val isNoise = readableLower in NOISE_DANBOORU_TAGS &&
                readableLower !in customAliasMap &&
                readableLower !in routeTriggerKeys
            result.add(
                IndexedOnnxLabel(
                    entry = entry,
                    readable = readable,
                    readableLower = readableLower,
                    rawLower = rawLower,
                    zh = zh,
                    zhLower = zh.lowercase(),
                    hasZhTranslation = hasZh,
                    isNoise = isNoise
                )
            )
        }
        return result
    }

    /**
     * 判断是否为需要隐藏的水标签
     */
    fun isNoiseTag(rawTag: String, rules: OnnxTagRulesConfig): Boolean {
        if (!rules.filterNoiseTags) return false
        val key = normalizeKey(rawTag)
        // 用户显式在自定义映射里写了的标签，绝不被当成水标签过滤
        if (rules.customAliases.keys.any { normalizeKey(it) == key }) return false
        if (rules.categoryRoutes.any { normalizeKey(it.triggerTag) == key }) return false
        return key in NOISE_DANBOORU_TAGS
    }

    /**
     * 将单条英文 ONNX 标签按当前规则翻译/规范为 0..2 条输出标签（支持屏蔽黑名单与双语）
     */
    fun localizeTag(rawTag: String, rules: OnnxTagRulesConfig): List<String> {
        val readable = rawTag.trim().replace('_', ' ').replace(WHITESPACE_REGEX, " ").trim()
        if (readable.isEmpty()) return emptyList()
        val key = readable.lowercase()

        val blockedKeys = rules.blockedTags.map { normalizeKey(it) }.toSet()
        if (key in blockedKeys) return emptyList()

        // 1. 优先命中用户自定义映射
        val customMapped = rules.customAliases.entries
            .firstOrNull { normalizeKey(it.key) == key }
            ?.value?.trim()?.takeIf { it.isNotEmpty() }

        // 2. 其次命中内置高频词典或作品/角色双语表
        val builtinMapped = customMapped
            ?: BUILTIN_ZH_TAG_MAP[key]
            ?: TaxonomyNormalizer.canonicalizeSegment(readable).takeIf { !it.equals(readable, ignoreCase = true) }

        if (builtinMapped != null && normalizeKey(builtinMapped) in blockedKeys) {
            return emptyList()
        }

        return when (rules.safeLanguageMode) {
            OnnxTagRulesConfig.LANG_EN -> listOf(customMapped ?: readable)
            OnnxTagRulesConfig.LANG_BILINGUAL -> {
                if (builtinMapped != null && !builtinMapped.equals(readable, ignoreCase = true)) {
                    listOf(builtinMapped, readable)
                } else {
                    listOf(readable)
                }
            }
            else -> { // LANG_ZH 中文优先
                listOf(builtinMapped ?: readable)
            }
        }
    }

    /**
     * 检查是否命中用户自定义「按标签自动归类」规则（支持按原英文标签或翻译后中文标签匹配）
     */
    fun matchCategoryRoute(
        rawTags: Collection<String>,
        localizedTags: Collection<String>,
        rules: OnnxTagRulesConfig
    ): OnnxCategoryRoute? {
        if (rules.categoryRoutes.isEmpty()) return null
        val candidates = (rawTags + localizedTags).map { normalizeKey(it) }.toSet()
        return rules.categoryRoutes.firstOrNull { route ->
            val trig = normalizeKey(route.triggerTag)
            trig.isNotEmpty() && route.targetCategory.isNotBlank() && trig in candidates
        }
    }

    /**
     * 设置弹窗里的实时预览：用一条典型二次元/相册样本演示当前规则会生成怎样的分类与标签
     */
    fun previewSample(rules: OnnxTagRulesConfig): OnnxTagPreviewResult {
        val sampleEntries = listOf(
            OnnxTagParser.OnnxTagEntry(0, "general", OnnxTagParser.CAT_RATING),
            OnnxTagParser.OnnxTagEntry(1, "1girl", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(2, "solo", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(3, "looking_at_viewer", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(4, "simple_background", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(5, "blonde_hair", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(6, "long_hair", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(7, "black_thighhighs", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(8, "dress", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(9, "wings", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(10, "smile", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(11, "backlighting", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(12, "cat_ears", OnnxTagParser.CAT_GENERAL),
            OnnxTagParser.OnnxTagEntry(13, "wuthering_waves", OnnxTagParser.CAT_COPYRIGHT)
        )
        val sampleScores = floatArrayOf(
            0.94f, // general
            0.98f, // 1girl
            0.95f, // solo
            0.89f, // looking_at_viewer
            0.82f, // simple_background
            0.91f, // blonde_hair
            0.87f, // long_hair
            0.85f, // black_thighhighs
            0.78f, // dress
            0.66f, // wings
            0.44f, // smile
            0.33f, // backlighting (shows threshold difference!)
            0.30f, // cat_ears (shows threshold difference!)
            0.80f  // wuthering_waves
        )
        val parsed = OnnxTagParser.postProcessScores(
            imageId = "preview_sample",
            rawScores = sampleScores,
            labels = sampleEntries,
            rules = rules
        )
        return OnnxTagPreviewResult(
            category = parsed.result.category ?: "插画",
            subcategory = parsed.result.subcategory,
            tags = parsed.result.tags
        )
    }
}
