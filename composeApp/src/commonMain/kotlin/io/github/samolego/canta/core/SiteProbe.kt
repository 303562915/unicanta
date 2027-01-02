package io.github.samolego.canta.core

/** 实测站点可达性与延迟（跟随系统当前网络，走不走 VPN/代理由系统决定）。 */
data class SiteProbeResult(
    val reachable: Boolean = false,
    val latencyMs: Long = 0L,
    val httpStatus: Int = 0,
    val reason: SiteProbeReason = SiteProbeReason.UNKNOWN,
)

/** 测速失败的原因：用来在页面上区分「本机没网 / 直连不通 / 已开 VPN 仍不通 / 站点返回错误」。 */
enum class SiteProbeReason {
    OK,
    INVALID_URL,
    DNS,
    TIMEOUT,
    CONNECT,
    TLS,
    NETWORK,
    HTTP_ERROR,
    UNSUPPORTED,
    UNKNOWN,
}
