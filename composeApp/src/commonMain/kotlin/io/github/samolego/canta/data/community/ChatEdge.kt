package io.github.samolego.canta.data.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 聊天域走不走 Cloudflare（`POST /api/v1/chat`，按 body 里的 `fn` 分发）。
 *
 * 默认**开**，但边缘那一侧还有一道服务端闸（`CHAT_ENABLED`）：闸没开时 `/api/v1/chat` 回 503，
 * 这里就落回 Supabase —— 于是「客户端发版」与「真正切流」是两件事，切流只要在 Cloudflare 改一个
 * 环境变量，不用再发一版。
 *
 * 切流之所以要服务端闸而不是客户端常量：聊天是**两边都能写**的域。旧客户端还在往 Supabase 写，
 * 新客户端一上来就往 D1 写，同一个群会在两边各长一半，谁都看不全。先把所有在线的客户端都换成
 * 带这段路由的版本，再翻那道闸，才不会出现半截会话。
 */
const val CHAT_EDGE_ENABLED: Boolean = true

/** 边缘 `/api/v1/chat` 上实现的全部聊天函数（读 8 + 写 16 + 群 14）。 */
private val CHAT_EDGE_FUNCTIONS: Set<String> = setOf(
    // 读
    "conversations_for", "conversation_detail", "conversation_live",
    "messages_for", "messages_before", "messages_after", "messages_pinned", "messages_search",
    // 写
    "message_send", "message_send_image", "message_send_share", "message_send_card",
    "message_forward", "message_delete", "message_hide", "message_pin", "message_read",
    "conversations_mark_all_read",
    "conversation_typing", "conversation_pin", "conversation_mute", "conversation_fold",
    "conversation_set_nickname", "conversation_clear_history", "ai_poll",
    // 群管理
    "dm_open", "group_create", "group_add_members", "group_kick_member", "group_rename",
    "group_set_announcement", "group_set_intro", "group_set_avatar", "group_set_allow_image",
    "conversation_leave", "conversation_hide", "group_invite_create", "group_invite_join",
    "chat_purge_images",
)

fun isChatEdgeFunction(name: String): Boolean = name in CHAT_EDGE_FUNCTIONS

/**
 * 把 Supabase 那套 `{"p_conversation":12,...}` 的正文加上 `fn`，变成边缘那一条的入参。
 *
 * 不删 `p_` 前缀：边缘入口会把 `p_xxx` 拆一份短名出来（`chat-route.js` 的 `normalizePayload`），
 * 两种写法都认。这里只负责「加一个字段」，原样保留调用方给的东西，少一层解释就少一处走岔。
 */
fun chatEdgeBody(name: String, body: String): String {
    val fields = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
    return buildJsonObject {
        put("fn", name)
        fields?.forEach { (key, value) ->
            // 边缘的身份只认 Bearer token；`p_owner` 是旧接口里的自报身份，缓存里可能是
            // 旧影子号/迁移前的号，跟 token 解析出的号不一致会被 403 identity_mismatch。
            // 边缘侧不需要它，交给 token 定身份；万一边缘不通回落 Supabase 时仍用原 body。
            if (key != "p_owner" && key != "owner") put(key, value)
        }
    }.toString()
}

/** 边缘 4xx 正文里的 `message`，与 `SocialRepository.call` 里那段取法一致。 */
fun chatEdgeMessage(body: String, fallback: String): String =
    runCatching {
        Json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
    }.getOrNull().orEmpty().ifBlank { fallback }
