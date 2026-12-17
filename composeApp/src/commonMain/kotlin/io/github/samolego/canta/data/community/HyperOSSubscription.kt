package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable

/** Local notification preferences; this build does not register or email them to a server. */
@Serializable
data class HyperOSEmailSubscription(
    val email: String = "",
    val deviceCodenames: Set<String> = emptySet(),
    val enabled: Boolean = false,
)
