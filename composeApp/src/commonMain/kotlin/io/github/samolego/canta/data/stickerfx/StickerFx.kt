package io.github.samolego.canta.data.stickerfx

import io.github.samolego.canta.data.imagebed.ImageBed

/**
 * 发送一颗表情之后那一下动效：那 18 段视频放哪、哪颗表情对应哪一段。
 *
 * 素材**不进包**：18 段原片是 HEVC 2K、一共 14MB，打进 APK 每个人都要下、而绝大多数人只用得到
 * 其中一两段。所以按用户的要求放在图床上（`unicanta/fx/<id>.mp4`），发送之后才按需下载，
 * 下过的留在 cacheDir。读是公开免鉴权的直链，客户端只带 `Referer`。
 *
 * 播放是**直接播这段 mp4**（见 `StickerFxLayer`）：发送成功之后盖住整个聊天界面播一遍。
 */
object StickerFx {
    /** 图床上放视频的目录。 */
    const val FOLDER = "${ImageBed.ROOT}/fx"

    /** 播放帧率：抽帧和播放两处共用这一个数，改一处就要改两处。 */
    const val FPS = 10

    /**
     * 没有专属动效的表情播这一段：续火花。
     *
     * 选它当默认的理由：热闹、不指向某个具体表情；而且它在 18 段里属于偏小的一档（97KB），
     * 绝大多数人第一次点表情就要下它。
     */
    const val DEFAULT = "fire"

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

    /** 图床上那 18 段，按名字排。没被 [byEmotion] 用到的也在里面，方便以后接主题。 */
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

    /** 这颗表情发出去之后播哪一段。只认 key：名字会变（改名、繁简），key 是文件名。 */
    fun idFor(emotionKey: String): String = byEmotion[emotionKey] ?: DEFAULT

    /** 这一段在图床上的直链。 */
    fun videoUrl(id: String): String = ImageBed.fileUrl("$FOLDER/$id.mp4")
}
