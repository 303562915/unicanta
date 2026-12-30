package io.github.samolego.canta.data.community

import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals

class PostReplyDraftStoreTest {

    @Test
    fun draftsAreIsolatedByOwnerPostAndReplyTarget() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, body = "回主楼")
        store.save("account-a", 42L, 9L, "回复九楼")
        store.save("account-a", 43L, body = "另一帖")
        store.save("account-b", 42L, body = "另一个账号")

        assertEquals("回主楼", store.load("account-a", 42L))
        assertEquals("回复九楼", store.load("account-a", 42L, 9L))
        assertEquals("另一帖", store.load("account-a", 43L))
        assertEquals("另一个账号", store.load("account-b", 42L))
        assertEquals("", store.load("account-b", 43L))
    }

    @Test
    fun blankSaveAndDeleteOnlyRemoveTheSelectedTarget() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, body = "主楼草稿")
        store.save("account-a", 42L, 9L, "回复草稿")

        store.save("account-a", 42L, body = "   ")
        assertEquals("", store.load("account-a", 42L))
        assertEquals("回复草稿", store.load("account-a", 42L, 9L))

        store.delete("account-a", 42L, 9L)
        assertEquals("", store.load("account-a", 42L, 9L))
    }

    @Test
    fun readsPreviouslyStoredDraftsAndRejectsInvalidKeys() {
        val json = """
            {"drafts":[
              {"owner":"account-a","postId":42,"replyToId":9,"body":"恢复的回复","updatedAt":100}
            ]}
        """.trimIndent()
        val store = PostReplyDraftStore(MemoryStorage(json.encodeToByteArray()))

        assertEquals("恢复的回复", store.load("account-a", 42L, 9L))
        assertEquals("", store.load("account-b", 42L, 9L))
        assertEquals("", store.load("account-a", 0L, 9L))
        assertEquals("", store.load("account-a", 42L, -1L))
    }

    @Test
    fun staleSuccessDoesNotDeleteDraftEditedAfterSubmission() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, 9L, "已发送的内容")
        val oldSuccess = store.clearOnSuccess("account-a", 42L, 9L)

        store.save("account-a", 42L, 9L, "发送期间的新编辑")
        oldSuccess()

        assertEquals("发送期间的新编辑", store.load("account-a", 42L, 9L))
    }

    @Test
    fun staleSuccessDoesNotDeleteRecreatedDraftWithSameText() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, 9L, "先发送这句")
        val oldSuccess = store.clearOnSuccess("account-a", 42L, 9L)

        store.delete("account-a", 42L, 9L)
        store.save("account-a", 42L, 9L, "先发送这句")
        oldSuccess()

        assertEquals("先发送这句", store.load("account-a", 42L, 9L))
    }

    @Test
    fun staleSuccessDoesNotDeleteDraftEditedBackToSubmittedText() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, 9L, "原来的句子")
        val oldSuccess = store.clearOnSuccess("account-a", 42L, 9L)

        store.save("account-a", 42L, 9L, "中途改过的句子")
        store.save("account-a", 42L, 9L, "原来的句子")
        oldSuccess()

        assertEquals("原来的句子", store.load("account-a", 42L, 9L))
    }

    @Test
    fun currentSuccessDeletesOnlyItsSubmittedTarget() {
        val store = PostReplyDraftStore(MemoryStorage())
        store.save("account-a", 42L, 9L, "已发送回复")
        store.save("account-a", 42L, 10L, "另一楼的草稿")
        val success = store.clearOnSuccess("account-a", 42L, 9L)

        success()

        assertEquals("", store.load("account-a", 42L, 9L))
        assertEquals("另一楼的草稿", store.load("account-a", 42L, 10L))
    }
}
