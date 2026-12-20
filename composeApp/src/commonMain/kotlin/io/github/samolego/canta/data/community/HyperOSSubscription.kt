package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable

/** ScreenCache key：邮箱 + 关注机型（本机持久化，也是发给服务端的同一份偏好）。 */
const val HYPEROS_SUBSCRIPTION_KEY = "hyperos.email_subscription"

/** 本机与 Worker 共用的更新提醒偏好。 */
@Serializable
data class HyperOSEmailSubscription(
    val email: String = "",
    val deviceCodenames: Set<String> = emptySet(),
    val enabled: Boolean = false,
    val weeklyProgress: Boolean = true,
    val romAnnouncements: Boolean = true,
    val hyperosGuides: Boolean = true,
)
