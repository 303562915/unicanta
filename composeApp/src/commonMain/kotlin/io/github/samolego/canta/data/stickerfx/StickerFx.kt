package io.github.samolego.canta.data.stickerfx

import io.github.samolego.canta.data.imagebed.ImageBed

/**
 * 发送表情之后那一下动效：图床上的 mp4 放在哪、哪颗表情对应哪一段。
 *
 * 视频**不进包**：18 段原素材一共 14MB（HEVC、2K），压成 720×720 的 H.264 之后还有 3.1MB，
 * 打进 APK 就是每个装的人都要下、而且大多数一辈子只看得到其中一两段。所以统一放在图床上，
 * 发送之后那一段才按需下载（见 `StickerEffectOverlay` 的 actual），下过的留在 cacheDir 里。
 *
 * 目录用 ASCII（`unicanta/fx`）而不是中文：文件名本身就是拼出来的 URL 的一部分，中文目录要
 * [ImageBed.fileUrl] 那套百分号编码，多一层没必要的转换。
 *
 * 素材来自 2026-12-06 那份「表情包交付」：18 段都是方图、无音轨、1.5–4.4 秒，转码参数写在
 * `tools/sticker-fx/README.md` 里（同一份参数重跑就能得到同样的文件）。
 */
object StickerFx {
    /** 图床上放这段动效的目录。 */
    const val FOLDER = "${ImageBed.ROOT}/fx"

    /**
     * 没有专属动效的表情播这一段：续火花（2.5 秒、97KB）。
     *
     * 选它当默认的理由：它是「热闹但不对应某个具体表情」的那种效果，任何一颗表情发出去
     * 播一下都不突兀；而且它在 18 段里属于偏小的一档，绝大多数人第一次点表情就要下它。
     */
    const val DEFAULT = "fire"

    /**
     * 哪颗表情播哪一段。键是表情的 [io.github.samolego.canta.ui.component.Emotion.key]
     * （`Emotions.kt` 里那张表的第一列）。
     *
     * 只收**名字也对得上**的：交付里 18 段只有 5 段的主题能和表情名一一对上（戳一戳、嗨起来、
     * 灰太狼、喜羊羊、杀马特），另外太阳/月亮两张顺手对上早晚问候。其余 11 段的主题是节日
     * （元宵/劳动/端午/纸鸢/绝代风华）与糖画系列，现有表情里没有对应的名字——硬套只会让人
     * 发出「玫瑰」却看见一条龙。它们留在 [ALL] 里，以后要按分类接上时只改这张表。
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

    /**
     * 这颗表情发出去之后播哪一段。
     *
     * 只认 key：名字会变（改名、繁简），key 是文件名，跟着资源走。
     */
    fun idFor(emotionKey: String): String = byEmotion[emotionKey] ?: DEFAULT

    /** 这一段在图床上的直链。读是公开的，带 referer 只是给图床那边将来按来源挡外链铺路。 */
    fun urlOf(fxId: String): String = ImageBed.fileUrl("$FOLDER/$fxId.mp4")
}
