package io.github.samolego.canta.data.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 聊天域只走 Cloudflare（`POST /api/v1/chat`，按 body 里的 `fn` 分发）。
 *
 * Supabase 数据面整体 402（`exceed_egress_quota`），聊天数据已经全部在 D1。客户端不再保留
 * 「边缘失败就回落 Supabase」：那条回落只会把一次边缘失败变成一次 402，还会把全局的
 * 「本月出口流量已用尽」提示点亮（该提示已一并移除）。边缘失败就按失败交给页面。
 */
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
    "group_set_send_locked",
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
            // 边缘侧不需要它，交给 token 定身份。
            if (key != "p_owner" && key != "owner") put(key, value)
        }
    }.toString()
}

/** 边缘 4xx/5xx 正文里的 `message`，与 `SocialRepository.call` 里那段取法一致。 */
fun chatEdgeMessage(body: String, fallback: String): String =
    runCatching {
        Json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
    }.getOrNull().orEmpty().ifBlank { fallback }
