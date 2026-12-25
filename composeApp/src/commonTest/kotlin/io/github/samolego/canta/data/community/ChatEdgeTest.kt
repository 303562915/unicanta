package io.github.samolego.canta.data.community

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 聊天走边缘那一步的**参数拼装**：Supabase 那套 `p_*` 正文要原样保留，只多一个 `fn`。
 *
 * 这里只测不碰网络的纯函数（`chatEdgeBody` / `isChatEdgeFunction` / `chatEdgeMessage`）：
 * 真正的路由在 `SocialRepository.call` 里，靠 CI 编译与集成自检兜。
 */
class ChatEdgeTest {

    @Test
    fun bodyKeepsSupabaseFieldsAndAddsFn() {
        val body = chatEdgeBody(
            "message_send",
            """{"p_owner":"10001","p_conversation":12,"p_body":"你好","p_mentions":["10002"]}""",
        )
        assertTrue(body.contains(""""fn":"message_send""""), body)
        assertTrue(body.contains(""""p_conversation":12"""), body)
        assertTrue(body.contains(""""p_body":"你好""""), body)
        assertTrue(body.contains(""""p_mentions":["10002"]"""), body)
        // 边缘身份只认 token；缓存里的 p_owner 可能是旧影子号，不能再带到边缘去触发
        // `identity_mismatch`。回落 Supabase 时 SocialRepository 仍用原 body。
        assertFalse(body.contains(""""p_owner""""), body)
    }

    @Test
    fun bodyStillCarriesFnWhenInputIsNotJson() {
        // 调用方给了一段坏正文时，至少让 `fn` 还在 —— 边缘会按参数校验回 400，而不是 404/500。
        val body = chatEdgeBody("messages_for", "not-json")
        assertEquals("""{"fn":"messages_for"}""", body)
    }

    @Test
    fun knownChatFunctionsAreRouted() {
        assertTrue(isChatEdgeFunction("messages_for"))
        assertTrue(isChatEdgeFunction("message_send"))
        assertTrue(isChatEdgeFunction("group_invite_join"))
        assertTrue(isChatEdgeFunction("conversations_mark_all_read"), "mark-all-read must reach the D1 chat endpoint")
        assertFalse(isChatEdgeFunction("followers_of"))
        assertFalse(isChatEdgeFunction(""))
    }

    @Test
    fun messageFallsBackToHttpStatus() {
        assertEquals("你不在这个会话里", chatEdgeMessage("""{"error":"invalid_body","message":"你不在这个会话里"}""", "HTTP 400"))
        assertEquals("HTTP 400", chatEdgeMessage("""{"error":"invalid_body"}""", "HTTP 400"))
        assertEquals("HTTP 400", chatEdgeMessage("not json", "HTTP 400"))
    }
}
