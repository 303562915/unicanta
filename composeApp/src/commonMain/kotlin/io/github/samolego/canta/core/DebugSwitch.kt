package io.github.samolego.canta.core

/**
 * 工具页「调试开关」要显示的整份状态。
 *
 * @param usb USB 调试（Global `adb_enabled`）是否开着。
 * @param wireless 无线调试（Global `adb_wifi_enabled`）是否开着。
 * @param canWrite 本应用是否已拿到 `WRITE_SECURE_SETTINGS`（用 Shizuku 一次性 pm grant）。
 * @param blocked 设备策略是否禁止调试（由管理员管理，不做任何绕过）。
 * @param usageAccess 是否已拿到「使用情况访问」（按应用规则看前台应用要用）。
 * @param rulesEnabled 按应用自动关调试的总开关。
 * @param rules 打开时要关闭调试的应用包名名单。
 */
data class DebugSwitchState(
    val usb: Boolean = false,
    val wireless: Boolean = false,
    val canWrite: Boolean = false,
    val blocked: Boolean = false,
    val usageAccess: Boolean = false,
    val rulesEnabled: Boolean = false,
    val rules: List<String> = emptyList(),
)
