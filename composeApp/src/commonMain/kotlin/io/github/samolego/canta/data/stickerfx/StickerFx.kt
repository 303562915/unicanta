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
     * 只收**名字也对得上**的：18 段里能对上表情名的只有 5 段（戳一戳、嗨起来、灰太狼、喜羊羊、
     * 杀马特），另外太阳/月亮两颗对上早晚问候。其余 11 段是节日与糖画主题，现有表情里没有
     * 对应的名字——硬套只会让人发出「玫瑰」却看见一条龙。它们留在 [ALL] 里，以后要按分类接上
     * 时只改这张表。
     */
    private val byEmotion: Map<String, String> = mapOf(
        "chuoyichuo" to "chuochuo",
        "haiqilai" to "sayhi",
        "xiyangyang" to "tanghua_xiyangyang",
        "huitailang" to "tanghua_huitailang",
        "shamate" to "tanghua_shamate",
        // 太阳 / 月亮：这两颗在表情表里就是"早安""晚安"的意思，和 sun / moon 两段对得上。
        "taiyang" to "zaoshang",
        "yueliang" to "wanan",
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
