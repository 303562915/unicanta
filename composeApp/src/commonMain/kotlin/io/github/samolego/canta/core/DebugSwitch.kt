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
 * @param watching 监听服务最近 5 秒内有没有心跳（用来判断它是不是被系统杀了）。
 * @param lastForeground 监听服务最近一次看到的前台包名。
 * @param lastAction 监听服务最近一次动作：`off:<包名>` 或 `restore`，空串表示还没做过。
 * @param lastError 监听服务最近一次轮询的异常原文，空串表示没出错。
 * @param restoreDelayMs 离开名单应用后等多久再恢复调试（毫秒）。
 * @param devOffEnabled 进名单应用时是否连「开发者选项」总开关一起关掉（银行类应用常查它）。
 * @param keepOff 离开名单应用后保持关闭，直到手动点「恢复调试」。
 * @param held 现在是不是有一份「我们关掉、还没恢复」的调试（[heldPkg] 是当时进的那个应用）。
 * @param heldPkg 触发这次关闭的应用包名。
 */
data class DebugSwitchState(
    val usb: Boolean = false,
    val wireless: Boolean = false,
    val canWrite: Boolean = false,
    val blocked: Boolean = false,
    val usageAccess: Boolean = false,
    val rulesEnabled: Boolean = false,
    val rules: List<String> = emptyList(),
    val watching: Boolean = false,
    val lastForeground: String = "",
    val lastAction: String = "",
    val lastError: String = "",
    val restoreDelayMs: Long = 10_000L,
    val devOffEnabled: Boolean = true,
    val keepOff: Boolean = false,
    val held: Boolean = false,
    val heldPkg: String = "",
    /** MIUI / HyperOS 的「USB 安装」（Global `usb_install_enabled` 或属性 persist.security.adbinstall）。 */
    val usbInstall: Boolean = false,
    /** MIUI / HyperOS 的「USB 调试（安全设置）」（属性 persist.security.adbinput）。 */
    val secureAdb: Boolean = false,
)
