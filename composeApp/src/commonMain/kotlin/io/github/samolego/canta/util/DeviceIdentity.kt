package io.github.samolego.canta.util

import io.github.samolego.canta.data.CantaSettings
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.first
import kotlin.random.Random

/**
 * Who this install is, without an account.
 *
 * The phone keeps a random token in its settings and asks the backend which row that token owns;
 * the backend answers with a number that starts at [FIRST_USER_ID] and only ever goes up. That
 * number is the identity from then on — the owner of the plans (so they can be deleted again), the
 * voter (one vote per phone) and the comment author — and it is stored locally, so opening the
 * page again is a read, not a login.
 *
 * The number is not a secret (it is shown on screen); the token is, and deleting a plan needs
 * both: the number says which identity, the token proves it.
 */
object DeviceIdentity {

    /** First number the backend hands out; the sequence lives in the database. */
    const val FIRST_USER_ID: Long = 10_000L

    /** Length of [newToken]; 32 hex characters, i.e. 128 random bits. */
    const val TOKEN_LENGTH: Int = 32

    /**
     * 恢复码最短多少位。
     *
     * 恢复码是唯一一条「不靠本机文件也能找回身份」的路（见 `identity_code_set`），猜中就等于
     * 接管别人的号，所以不允许太短；后端同样卡 8 位。
     */
    const val RECOVERY_CODE_MIN: Int = 8

    /** Enough of the token to be recognisable, not enough to be the whole key. */
    private const val CODE_CHARS: Int = 10

    /** A fresh random token; injectable random so the format can be tested. */
    fun newToken(random: Random = Random.Default): String =
        buildString(TOKEN_LENGTH) {
            while (length < TOKEN_LENGTH) {
                append(random.nextInt().toUInt().toString(16).padStart(8, '0'))
            }
        }

    /** "A1B2C-3D4E5": the token's readable head, used before a number is known. */
    fun codeOf(token: String): String {
        val clean = token.filter { it.isLetterOrDigit() }.uppercase()
        if (clean.isEmpty()) return "—"
        return clean.take(CODE_CHARS).padEnd(CODE_CHARS, '0').chunked(5).joinToString("-")
    }

    /** "10000": what a plan stores as its owner. */
    fun ownerOf(userId: Long): String = if (userId > 0) userId.toString() else ""

    /** "#10000": what the user sees. */
    fun codeOfUser(userId: Long): String = if (userId > 0) "#$userId" else "—"

    /** Stored token if there is one, a freshly generated and stored one otherwise. */
    suspend fun ensure(settings: CantaSettings): String {
        val stored = settings.identityTokenFlow.first()
        if (stored.isNotEmpty()) return stored
        val token = newToken()
        settings.setIdentityToken(token)
        return token
    }

    /**
     * 上一次读到的身份，进程内记着。
     *
     * 读它本身是 `suspend`（设置是异步读出来的），但界面上有一批页面**第一帧**就要知道「这是谁」：
     * 商城、消息、我的方案都按身份查上一份快照，`current()` 还没跑完的那一帧只能画一圈加载。
     * 启动时预热一次（见 `CantaApp` 开头），之后这些页面第一帧就能同步拿到。
     */
    @Volatile
    private var lastIdentity: Identity? = null

    /** 上一次 [current] 读到的身份；本进程还没读过时为 null。 */
    fun remembered(): Identity? = lastIdentity

    /** Token plus the number it owns, read from the settings (0 while not signed in). */
    suspend fun current(settings: CantaSettings): Identity {
        val token = ensure(settings)
        val identity = Identity(token, settings.identityUserIdFlow.first())
        lastIdentity = identity
        return identity
    }

    /**
     * What a review or a comment is signed with: the name the user picked in Settings, or the
     * install code when they have not picked one. The avatar next to it is its first character.
     */
    suspend fun displayName(settings: CantaSettings): String {
        val name = settings.userNameFlow.first().trim()
        return name.ifEmpty { current(settings).code }
    }
}

/** This install: the secret token, and the number the backend gave it. */
data class Identity(val token: String, val userId: Long = 0L) {

    /** True once the backend has assigned a number. */
    val known: Boolean get() = userId > 0

    /** What a plan stores as its owner; empty while unknown. */
    val owner: String get() = if (userId > 0) userId.toString() else ""

    /** "#10000", or the token's head while the number is not known yet. */
    val code: String get() = if (userId > 0) "#$userId" else DeviceIdentity.codeOf(token)
}
