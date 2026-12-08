package io.github.samolego.canta.data.stickerfx

/**
 * 发送一颗「特效」表情之后那一下动效：素材放哪、哪颗表情对应哪一段。
 *
 * 素材**随包发**（`composeResources/files/fx/<id>.webp`，18 段共 5.5MB），是**带动画的 WebP**：
 * 每段都已经把黑底抠成透明，客户端只要交给 `AnimatedImageDrawable` 播一遍——不需要播放器、
 * 不需要 GL、也不会有一层黑框。
 *
 * 只有 [byEmotion] 里那 18 颗（表情面板「特效」页签）会播；普通表情发出去就是普通消息。
 */
object StickerFx {
    /** 包内放视频的目录（`composeResources/files/fx`）。 */
    const val FOLDER = "fx"

    /**
     * 哪颗表情播哪一段。键是 `Emotion.key`（`Emotions.kt` 里那张表的第一列）。
     *
     * 一视频一表情，一一对应：每段视频都配了一颗自己的表情（`Emotions.kt` 里 `fx_` 开头那 18 颗，
     * 图是从那段视频最亮的一帧抠出来的），发哪颗就播哪段。**不借用原来的表情**——原来的
     * 「喜羊羊」「戳一戳」跟这些光效没有关系，硬套只会让人发一颗糖画却看见别的东西。
     */
    private val byEmotion: Map<String, String> = mapOf(
        "fx_sayhi" to "sayhi",
        "fx_chuochuo" to "chuochuo",
        "fx_zaoshang" to "zaoshang",
        "fx_wanshang" to "wanshang",
        "fx_zaodian" to "zaodian",
        "fx_wanan" to "wanan",
        "fx_fire" to "fire",
        "fx_yuanxiao" to "yuanxiao",
        "fx_laodong" to "laodong",
        "fx_zhiyuan" to "zhiyuan",
        "fx_juedai" to "juedai",
        "fx_longzhou" to "longzhou",
        "fx_tanghua_xiyangyang" to "tanghua_xiyangyang",
        "fx_tanghua_xiaoma" to "tanghua_xiaoma",
        "fx_tanghua_shamate" to "tanghua_shamate",
        "fx_tanghua_huitailang" to "tanghua_huitailang",
        "fx_tanghua_xiongmao" to "tanghua_xiongmao",
        "fx_tanghua_long" to "tanghua_long",
    )

    /**
     * 每段有多长（毫秒）。转码时按原片时长记下来的。
     *
     * 为什么要自己记：`AnimatedImageDrawable` 没有公开的"总时长"接口，而"播完把自己收掉"
     * 需要一个时限——见 `StickerFxLayer` 里那段说明（用系统回调会崩）。
     */
    private val durationsMs: Map<String, Long> = mapOf(
        "sayhi" to 1451L,
        "chuochuo" to 1600L,
        "zaoshang" to 2500L,
        "wanshang" to 2000L,
        "zaodian" to 2500L,
        "wanan" to 3017L,
        "fire" to 2500L,
        "yuanxiao" to 3541L,
        "laodong" to 3008L,
        "zhiyuan" to 4416L,
        "juedai" to 4011L,
        "longzhou" to 3349L,
        "tanghua_xiyangyang" to 3349L,
        "tanghua_xiaoma" to 3349L,
        "tanghua_shamate" to 3349L,
        "tanghua_huitailang" to 3349L,
        "tanghua_xiongmao" to 3349L,
        "tanghua_long" to 3349L,
    )

    /** 这一段播多久；不认识的 id 给一个够长的兜底，别让窗口永远挂着。 */
    fun durationMsOf(id: String): Long = durationsMs[id] ?: 4000L

    /** 那 18 段，按名字排（对照转码脚本用）。 */
    val ALL: List<String> = listOf(
        "chuochuo",
        "fire",
        "juedai",
        "laodong",
        "longzhou",
        "sayhi",
        "tanghua_huitailang",
        "tanghua_long",
        "tanghua_shamate",
        "tanghua_xiaoma",
        "tanghua_xiongmao",
        "tanghua_xiyangyang",
        "wanan",
        "wanshang",
        "yuanxiao",
        "zaodian",
        "zaoshang",
        "zhiyuan",
    )


    /**
     * 名字里带这些字的表情，播对应那一段；排在精确映射之后。
     *
     * 为什么要有这一层：`fx_` 那 18 颗是"一一对应"的，但面板里还有四百多颗老表情——
     * 用户发一颗「月亮」「大火」「熊猫」却发现播的都是一样的默认段，看着就像"只有一个视频、
     * 别的没映射"。这里按名字里的关键字兜一层，让大多数表情都能落到一段**意思对得上**的动效上。
     */
    private val byKeyword: List<Pair<List<String>, String>> = listOf(
        listOf("晚安", "睡") to "wanan",
        listOf("早", "晨", "太阳", "日出") to "zaoshang",
        listOf("晚上", "夜里", "星") to "wanshang",
        listOf("困", "月亮", "夜") to "zaodian",
        listOf("元宵", "汤圆", "灯笼") to "yuanxiao",
        listOf("劳动", "干活", "加油", "奋斗") to "laodong",
        listOf("鸢", "风筝") to "zhiyuan",
        listOf("风华", "绝代") to "juedai",
        listOf("龙", "舟", "粽", "端午") to "longzhou",
        listOf("喜", "羊") to "tanghua_xiyangyang",
        listOf("杀马特", "酷", "帅") to "tanghua_shamate",
        listOf("灰太狼", "狼") to "tanghua_huitailang",
        listOf("熊猫", "熊") to "tanghua_xiongmao",
        listOf("马") to "tanghua_xiaoma",
        listOf("戳") to "chuochuo",
        listOf("嗨", "笑", "开心", "乐", "鼓掌", "庆祝") to "sayhi",
        listOf("火", "燃", "热", "爆", "激动") to "fire",
    )

    /**
     * 这颗表情发出去之后播哪一段；**null = 不播**。
     *
     * 只认 `fx_` 那 18 颗（表情面板里「特效」那一页）。普通表情发出去就是一条普通消息——
     * 用户明确要求「普通表情包发送没有这些特效」：动效要有，但不能哪句话都演一遍。
     */
    fun idFor(emotionKey: String): String? = byEmotion[emotionKey]

    /** 这一段在包内的路径（`Res.readBytes` 用；解包之后交给播放器）。 */
    fun assetPath(id: String): String = "files/$FOLDER/$id.webp"
}
