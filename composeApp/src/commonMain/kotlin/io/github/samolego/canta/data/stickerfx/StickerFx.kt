package io.github.samolego.canta.data.stickerfx

import io.github.samolego.canta.data.imagebed.ImageBed

/**
 * 发送一颗表情之后那一下动效：图床上的素材放在哪、哪颗表情对应哪一套帧。
 *
 * 素材**不进包**：18 段原视频是 HEVC 2K、一共 14MB，打完包每个人都要下、而绝大多数人只用得到
 * 其中一两段。所以离线把它们转成**带透明通道的 PNG 帧**（160×160、10fps），放图床
 * `unicanta/fx/<id>/`，发送之后才按需下载，下过的留在 cacheDir。
 *
 * 为什么是帧而不是 mp4：原素材是**黑底光效**（yuv420p、没有 alpha），在手机上播只有两种结局
 * ——铺黑底（整页变黑，用户实测就是"发个表情屏幕全黑"）或者带 alpha 的解码器（各家支持参差）。
 * 转成 PNG 帧之后黑底在转码时就抠成了透明，客户端只是把一串图按 10fps 贴在消息上，
 * 不需要播放器、不需要混合模式，任何平台都一样。
 */
object StickerFx {
    /** 图床上放素材的目录。 */
    const val FOLDER = "${ImageBed.ROOT}/fx"

    /** 帧率：和转码时那条 `fps=10` 对齐，改一处就要改两处。 */
    const val FPS = 10

    /**
     * 没有专属动效的表情播这一套：续火花。
     *
     * 选它当默认的理由：热闹、不指向某个具体表情；而且它只有 25 帧（298KB），是 18 套里偏小的
     * 一档，绝大多数人第一次点表情就要下它。
     */
    const val DEFAULT = "fire"

    /**
     * 哪颗表情播哪一套。键是 `Emotion.key`（`Emotions.kt` 里那张表的第一列）。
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
        // 太阳 / 月亮：这两颗在表情表里就是"早安""晚安"的意思，和 sun / moon 两套对得上。
        "taiyang" to "zaoshang",
        "yueliang" to "wanan",
    )

    /** 图床上那 18 套，按名字排。没被 [byEmotion] 用到的也在里面，方便以后接主题。 */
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

    /** 这颗表情发出去之后播哪一套。只认 key：名字会变（改名、繁简），key 是文件名。 */
    fun idFor(emotionKey: String): String = byEmotion[emotionKey] ?: DEFAULT

    /** 这一套的清单（`{"fps":10,"frames":25}`）。先读它才知道要下几帧。 */
    fun manifestUrl(id: String): String = ImageBed.fileUrl("$FOLDER/$id/manifest.json")

    /** 第 [index] 帧（从 0 开始）。文件名和离线转码时那条 `f%03d.png` 对齐。 */
    fun frameUrl(id: String, index: Int): String =
        ImageBed.fileUrl("$FOLDER/$id/f" + index.toString().padStart(3, '0') + ".png")
}
