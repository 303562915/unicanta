package io.github.samolego.canta.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 解封要找的地方。
 *
 * 写死在客户端里，不随后端那一条答案走：封禁页是**离线**画的——被禁的那台机器连不上后端时
 * 也要能看出"该找谁"。群号与关于页那行「作者的群」是同一个（`AboutScreen.QQ_GROUP`）。
 */
const val BAN_APPEAL_CONTACT: String = "QQ 群 913795959"

/**
 * 本机记下的封号档案：被封的是谁、为什么、什么时候。
 *
 * 它存在的唯一目的：**不联网也能拦人**。后端 `private.canta_bans` 拦的是写入，但"打不开"这件事
 * 只能靠本机记着——启动时拿这台机器的 token / 设备指纹跟这份档案对一下，命中就直接停在封禁页，
 * 一个请求都不必发。
 *
 * 存的不是"整张黑名单"：那既没必要（别人的封号与我无关）也不安全（等于把封禁名单发给了所有人）。
 * 只存**命中本机**的那一条。
 */
data class BanRecord(
    /** 被封的那个 token；空串 = 这条记录是按设备指纹记的。 */
    val token: String = "",
    /** 被封的那台设备的指纹（`CantaPlatform.deviceKey`）；空串 = 只按 token 记的。 */
    val deviceKey: String = "",
    /** 被封的身份号（后端的 `canta_users.id`），只用于显示"封的是哪个号"。 */
    val userId: String = "",
    /** 封号时那个号用的名字；空串 = 不知道。 */
    val name: String = "",
    /** 运营填的理由；空串 = 后端没给。 */
    val reason: String = "",
    /** 后端记下这条封禁的时间（UTC 文本）；空串 = 不知道。 */
    val at: String = "",
) {

    /**
     * 这台机器是不是被禁的那一台：token 或设备指纹任一命中就算。
     *
     * 为什么两个都认：后端封人时可能只填了 token（销号前记下的），也可能只填了设备指纹（换号
     * 重装的人）。少认一个，那一种封法在本机就完全失效。
     */
    fun matches(token: String, deviceKey: String): Boolean {
        val nowToken = token.trim()
        val nowDevice = deviceKey.trim()
        if (nowToken.isNotEmpty() && this.token.isNotEmpty() && nowToken == this.token) return true
        if (nowDevice.isNotEmpty() && this.deviceKey.isNotEmpty() && nowDevice == this.deviceKey) return true
        return false
    }

    /** 封禁页正文：理由（后端没给就写一句通用的），空着不如不写。 */
    val reasonText: String
        get() = reason.trim().ifEmpty { "违反社区规范" }
}

private val banJson = Json { ignoreUnknownKeys = true }

/**
 * 解 [CantaSettings.banRecordFlow] 里那段 JSON；空串或坏数据给 null。
 *
 * 坏数据当"没被封"而不是当"被封"：这段文本在用户自己的存储里，可能被手改过、也可能来自一个
 * 字段不同的旧构建——为了一段读不懂的 JSON 把人锁在门外，比放过一个该拦的人更糟。
 */
fun decodeBan(raw: String): BanRecord? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return runCatching {
        val row = banJson.parseToJsonElement(text).jsonObject
        val record = BanRecord(
            token = row["t"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            deviceKey = row["d"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            userId = row["u"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            name = row["n"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            reason = row["r"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            at = row["a"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        // 一个既没有 token 又没有设备指纹的记录匹配不上任何机器：那等于没有记录。
        if (record.token.isEmpty() && record.deviceKey.isEmpty()) null else record
    }.getOrNull()
}

/** [decodeBan] 的反向；全空的档案存成空串，和这个字段的出厂值一致。 */
fun encodeBan(record: BanRecord): String {
    if (record.token.isEmpty() && record.deviceKey.isEmpty()) return ""
    return buildJsonObject {
        put("t", record.token)
        put("d", record.deviceKey)
        put("u", record.userId)
        put("n", record.name)
        put("r", record.reason)
        put("a", record.at)
    }.toString()
}
