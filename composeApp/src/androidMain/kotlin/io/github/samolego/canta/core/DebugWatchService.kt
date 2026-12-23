package io.github.samolego.canta.core

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 工具页「调试开关」的状态与读写（照 debugger-kit 的 SystemAccess / DebugController / AppRules 精简而来）。
 *
 * 核心思路和 debugger-kit 一样：先用 Shizuku 一次性 `pm grant` 拿到 `WRITE_SECURE_SETTINGS`，
 * 之后直接写 Global 设置（`adb_enabled` / `adb_wifi_enabled`），不经过设置页那个倒计时确认框。
 * 按应用规则由前台服务 [DebugWatchService] 盯着前台包名，进了名单就关、离开就恢复。
 */
object DebugSwitchManager {
    const val PREFS = "debug_switch"
    const val KEY_RULES = "rules"
    const val KEY_ENABLED = "enabled"
    const val KEY_HOLD_PKG = "hold_pkg"
    const val KEY_HOLD_USB = "hold_usb"
    const val KEY_HOLD_WIFI = "hold_wifi"
    const val KEY_HOLD_DEV = "hold_dev"
    const val KEY_RESTORE_DELAY_MS = "restore_delay_ms"
    const val KEY_DEV_OFF = "dev_off"
    const val KEY_KEEP_OFF = "keep_off"
    const val KEY_LAST_POLL = "last_poll"
    const val KEY_LAST_FG = "last_fg"
    const val KEY_LAST_ACTION = "last_action"
    const val KEY_LAST_ERROR = "last_error"

    const val DEFAULT_RESTORE_DELAY_MS = 10_000L
    const val MIN_RESTORE_DELAY_MS = 1_000L
    const val MAX_RESTORE_DELAY_MS = 120_000L

    /** 只碰这几个 key，别的系统设置不读不写。 */
    const val KEY_ADB_ENABLED = Settings.Global.ADB_ENABLED
    const val KEY_ADB_WIFI_ENABLED = "adb_wifi_enabled"
    const val KEY_DEV_SETTINGS = Settings.Global.DEVELOPMENT_SETTINGS_ENABLED
    /** MIUI / HyperOS：「USB 安装」。 */
    const val KEY_USB_INSTALL = "usb_install_enabled"
    /** 小米的安全中心属性：「USB 安装」「USB 调试（安全设置）」。 */
    const val PROP_ADBINSTALL = "persist.security.adbinstall"
    const val PROP_ADBINPUT = "persist.security.adbinput"

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasWrite(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** 设备策略（MDM）禁止调试时为 true，任何入口都不越过它。 */
    fun debuggingBlocked(context: Context): Boolean {
        val um = context.getSystemService(android.os.UserManager::class.java) ?: return false
        return um.hasUserRestriction(android.os.UserManager.DISALLOW_DEBUGGING_FEATURES)
    }

    fun globalInt(context: Context, key: String): Int =
        runCatching { Settings.Global.getInt(context.contentResolver, key, 0) }.getOrDefault(0)

    fun putGlobalInt(context: Context, key: String, value: Int): Boolean =
        runCatching { Settings.Global.putInt(context.contentResolver, key, value) }.isSuccess

    /** 读一个系统属性（getprop）；读不到返回空串。 */
    fun systemProperty(name: String): String = runCatching {
        val p = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }.trim()
        p.waitFor()
        out
    }.getOrDefault("")

    /** 有没有「使用情况访问」：appops 放行，或者直接持有 PACKAGE_USAGE_STATS。 */
    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED ||
            (mode == AppOpsManager.MODE_DEFAULT &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED)
    }

    fun state(context: Context): DebugSwitchState {
        val p = prefs(context)
        val enabled = p.getBoolean(KEY_ENABLED, false)
        val lastPoll = p.getLong(KEY_LAST_POLL, 0L)
        val now = System.currentTimeMillis()
        return DebugSwitchState(
            usb = globalInt(context, KEY_ADB_ENABLED) == 1,
            wireless = globalInt(context, KEY_ADB_WIFI_ENABLED) == 1,
            canWrite = hasWrite(context),
            blocked = debuggingBlocked(context),
            usageAccess = hasUsageAccess(context),
            rulesEnabled = enabled,
            rules = p.getStringSet(KEY_RULES, emptySet()).orEmpty().sorted(),
            watching = enabled && lastPoll > 0L && now - lastPoll < 5_000L,
            lastForeground = p.getString(KEY_LAST_FG, "").orEmpty(),
            lastAction = p.getString(KEY_LAST_ACTION, "").orEmpty(),
            lastError = p.getString(KEY_LAST_ERROR, "").orEmpty(),
            restoreDelayMs = restoreDelayMs(context),
            devOffEnabled = devOffEnabled(context),
            keepOff = keepOff(context),
            held = p.getString(KEY_HOLD_PKG, "").orEmpty().isNotEmpty(),
            heldPkg = p.getString(KEY_HOLD_PKG, "").orEmpty(),
            usbInstall = globalInt(context, KEY_USB_INSTALL) == 1 ||
                systemProperty(PROP_ADBINSTALL) == "1",
            secureAdb = systemProperty(PROP_ADBINPUT) == "1",
        )
    }

    /** 切 MIUI 的「USB 安装」开关（Global usb_install_enabled）；成功返回 null。 */
    fun setUsbInstall(context: Context, on: Boolean): String? {
        if (debuggingBlocked(context)) return "设备策略禁止调试（由管理员管理）"
        if (!hasWrite(context)) return "还没授权写入系统设置，先点「用 Shizuku 授权」"
        val target = if (on) 1 else 0
        putGlobalInt(context, KEY_USB_INSTALL, target)
        if (globalInt(context, KEY_USB_INSTALL) != target) {
            return "USB 安装没有切换成功，系统拒绝了写入"
        }
        return null
    }

    /** 离开名单应用后是不是保持关闭、等用户手动恢复（默认关）。 */
    fun keepOff(context: Context): Boolean = prefs(context).getBoolean(KEY_KEEP_OFF, false)

    /** 离开名单应用后等多久再恢复调试（毫秒，限制在 1–120 秒）。 */
    fun restoreDelayMs(context: Context): Long =
        prefs(context).getLong(KEY_RESTORE_DELAY_MS, DEFAULT_RESTORE_DELAY_MS)
            .coerceIn(MIN_RESTORE_DELAY_MS, MAX_RESTORE_DELAY_MS)

    /** 进名单应用时要不要连「开发者选项」总开关一起关掉（默认开，银行类应用常查它）。 */
    fun devOffEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_DEV_OFF, true)

    /** 保存按应用规则的选项；传 null 表示这一项不改。 */
    fun setOptions(
        context: Context,
        restoreDelayMs: Long?,
        devOffEnabled: Boolean?,
        keepOff: Boolean?,
    ): String? {
        val e = prefs(context).edit()
        if (restoreDelayMs != null) {
            e.putLong(KEY_RESTORE_DELAY_MS, restoreDelayMs.coerceIn(MIN_RESTORE_DELAY_MS, MAX_RESTORE_DELAY_MS))
        }
        if (devOffEnabled != null) e.putBoolean(KEY_DEV_OFF, devOffEnabled)
        if (keepOff != null) e.putBoolean(KEY_KEEP_OFF, keepOff)
        e.apply()
        return null
    }

    /** 手动恢复：把「保持关闭」/延时期间压着的调试立刻放回去。 */
    fun restoreNow(context: Context) {
        restoreHeld(context)
        noteAction(context, "restore")
    }

    /** 记一笔监听服务最近一次动作，页面直接显示，方便判断规则到底有没有跑。 */
    fun noteAction(context: Context, action: String) {
        prefs(context).edit().putString(KEY_LAST_ACTION, action).apply()
    }

    /** 记下这一轮轮询出错的原因（截断，免得把整段堆栈塞进 prefs）。 */
    fun noteError(context: Context, message: String) {
        prefs(context).edit().putString(KEY_LAST_ERROR, message.take(200)).apply()
    }

    /** 切 USB / 无线调试；成功返回 null。 */
    fun setSwitch(context: Context, usb: Boolean?, wireless: Boolean?): String? {
        if (debuggingBlocked(context)) return "设备策略禁止调试（由管理员管理）"
        if (!hasWrite(context)) return "还没授权写入系统设置，先点「用 Shizuku 授权」"
        if (usb == null && wireless == null) return null
        // 打开任何一项调试前，先把「开发者选项」总开关拨上（和设置 app 的行为一致）。
        if ((usb == true || wireless == true) && globalInt(context, KEY_DEV_SETTINGS) != 1) {
            putGlobalInt(context, KEY_DEV_SETTINGS, 1)
        }
        if (usb != null) {
            putGlobalInt(context, KEY_ADB_ENABLED, if (usb) 1 else 0)
            if (globalInt(context, KEY_ADB_ENABLED) != (if (usb) 1 else 0)) {
                return "USB 调试没有切换成功，系统拒绝了写入"
            }
        }
        if (wireless != null) {
            putGlobalInt(context, KEY_ADB_WIFI_ENABLED, if (wireless) 1 else 0)
            if (globalInt(context, KEY_ADB_WIFI_ENABLED) != (if (wireless) 1 else 0)) {
                return "无线调试没有切换成功，系统拒绝了写入"
            }
        }
        return null
    }

    /** 保存名单与开关；开的时候起前台服务，关的时候立刻把调试恢复并停掉服务。 */
    fun setWatch(context: Context, rules: List<String>, enabled: Boolean): String? {
        val clean = rules.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        when {
            enabled && clean.isEmpty() -> return "先加入至少一个应用"
            enabled && debuggingBlocked(context) -> return "设备策略禁止调试（由管理员管理）"
            enabled && !hasWrite(context) -> return "还没授权写入系统设置，先点「用 Shizuku 授权」"
            enabled && !hasUsageAccess(context) -> return "还没拿到「使用情况访问」权限，先授权"
        }
        prefs(context).edit()
            .putStringSet(KEY_RULES, clean.toSet())
            .putBoolean(KEY_ENABLED, enabled)
            // 换了名单 / 重新打开：清掉上一轮的心跳与动作，页面从「未在监听」开始等新服务报到。
            .putLong(KEY_LAST_POLL, 0L)
            .putString(KEY_LAST_FG, "")
            .putString(KEY_LAST_ACTION, "")
            .putString(KEY_LAST_ERROR, "")
            .apply()
        if (enabled) {
            DebugWatchService.start(context)
        } else {
            restoreHeld(context)
            context.stopService(Intent(context, DebugWatchService::class.java))
        }
        return null
    }

    /**
     * 把规则关掉的调试恢复回来：只恢复当时被我们关掉的那几项。
     * 由服务在退出名单应用 3 秒后调用，也在总开关关闭 / 服务销毁时兜底调用。
     */
    @Synchronized
    fun restoreHeld(context: Context) {
        val p = prefs(context)
        val pkg = p.getString(KEY_HOLD_PKG, "").orEmpty()
        if (pkg.isEmpty()) return
        val usb = p.getBoolean(KEY_HOLD_USB, false)
        val wifi = p.getBoolean(KEY_HOLD_WIFI, false)
        val dev = p.getBoolean(KEY_HOLD_DEV, false)
        // 开发者选项先开回来，再开 USB / 无线，顺序和系统设置页一致。
        if (dev) putGlobalInt(context, KEY_DEV_SETTINGS, 1)
        if (usb) putGlobalInt(context, KEY_ADB_ENABLED, 1)
        if (wifi) putGlobalInt(context, KEY_ADB_WIFI_ENABLED, 1)
        p.edit()
            .remove(KEY_HOLD_PKG)
            .putBoolean(KEY_HOLD_USB, false)
            .putBoolean(KEY_HOLD_WIFI, false)
            .putBoolean(KEY_HOLD_DEV, false)
            .apply()
    }

    /** 进了名单应用：关掉当前开着的调试，并记住哪些是我们关的。 */
    @Synchronized
    fun holdOff(context: Context, pkg: String) {
        val p = prefs(context)
        val usbOn = globalInt(context, KEY_ADB_ENABLED) == 1
        val wifiOn = globalInt(context, KEY_ADB_WIFI_ENABLED) == 1
        val devOn = globalInt(context, KEY_DEV_SETTINGS) == 1
        val devOff = devOffEnabled(context) && devOn
        val heldUsb = p.getBoolean(KEY_HOLD_USB, false) || usbOn
        val heldWifi = p.getBoolean(KEY_HOLD_WIFI, false) || wifiOn
        val heldDev = p.getBoolean(KEY_HOLD_DEV, false) || devOff
        if (devOff) putGlobalInt(context, KEY_DEV_SETTINGS, 0)
        if (usbOn) putGlobalInt(context, KEY_ADB_ENABLED, 0)
        if (wifiOn) putGlobalInt(context, KEY_ADB_WIFI_ENABLED, 0)
        if (heldUsb || heldWifi || heldDev) {
            p.edit()
                .putString(KEY_HOLD_PKG, pkg)
                .putBoolean(KEY_HOLD_USB, heldUsb)
                .putBoolean(KEY_HOLD_WIFI, heldWifi)
                .putBoolean(KEY_HOLD_DEV, heldDev)
                .apply()
        }
    }

    /**
     * 先关调试再启动名单应用。
     *
     * 银行类应用在启动的头几帧（Flutter 引擎初始化）就查调试状态，轮询最多晚几百毫秒，抢不过它。
     * 这里在 startActivity 之前先把调试关掉并记下 hold，退出后仍由服务按时恢复。
     * 成功返回 null，失败返回原因。
     */
    @Synchronized
    fun launchWithDebugOff(context: Context, pkg: String): String? {
        if (debuggingBlocked(context)) return "设备策略禁止调试（由管理员管理）"
        if (!hasWrite(context)) return "还没授权写入系统设置，先点「用 Shizuku 授权」"
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return "这个应用没有可启动的入口"
        val p = prefs(context)
        val usbOn = globalInt(context, KEY_ADB_ENABLED) == 1
        val wifiOn = globalInt(context, KEY_ADB_WIFI_ENABLED) == 1
        val devOn = globalInt(context, KEY_DEV_SETTINGS) == 1
        val devOff = devOffEnabled(context) && devOn
        val heldUsb = p.getBoolean(KEY_HOLD_USB, false) || usbOn
        val heldWifi = p.getBoolean(KEY_HOLD_WIFI, false) || wifiOn
        val heldDev = p.getBoolean(KEY_HOLD_DEV, false) || devOff
        if (devOff) putGlobalInt(context, KEY_DEV_SETTINGS, 0)
        if (usbOn) putGlobalInt(context, KEY_ADB_ENABLED, 0)
        if (wifiOn) putGlobalInt(context, KEY_ADB_WIFI_ENABLED, 0)
        if (heldUsb || heldWifi || heldDev) {
            p.edit()
                .putString(KEY_HOLD_PKG, pkg)
                .putBoolean(KEY_HOLD_USB, heldUsb)
                .putBoolean(KEY_HOLD_WIFI, heldWifi)
                .putBoolean(KEY_HOLD_DEV, heldDev)
                .apply()
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            null
        }.getOrElse { "启动失败：${it.message ?: it.javaClass.simpleName}" }
    }
}

/**
 * 「按应用自动关调试」的前台服务：每 400 ms 用 [UsageEvents] 读一次前台应用，
 * 进了名单就把 USB / 无线调试真的关掉（不是伪装），离开后按设置的延时（默认 10 秒）恢复。
 *
 * 短延时是刻意的：从名单应用切到短信 / 验证码应用再切回来，不该来回拨开关。
 */
class DebugWatchService : Service() {

    companion object {
        const val TAG = "DebugWatch"
        const val CHANNEL_ID = "debug-watch"
        const val NOTIFICATION_ID = 0xCA48
        const val CHANNEL_NAME = "按应用自动关调试"
        const val POLL_MS = 400L
        const val USAGE_RECHECK_MS = 15_000L
        const val LOOKBACK_MS = 10 * 60_000L

        /** 会短暂盖在名单应用上的系统界面，不算离开。 */
        val TRANSIENT = setOf(
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )

        fun start(context: Context) {
            val intent = Intent(context, DebugWatchService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private var foreground: String? = null
    private var lastEventTs = 0L
    private var restoreAt = 0L
    private var usageOk = false
    private var usageCheckedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForegroundCompat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (job == null) {
            job = scope.launch {
                while (isActive) {
                    val p = DebugSwitchManager.prefs(this@DebugWatchService)
                    val enabled = p.getBoolean(DebugSwitchManager.KEY_ENABLED, false)
                    val rules = p.getStringSet(DebugSwitchManager.KEY_RULES, emptySet()).orEmpty()
                    if (!enabled || rules.isEmpty()) {
                        DebugSwitchManager.restoreHeld(this@DebugWatchService)
                        stopSelf()
                        break
                    }
                    val result = runCatching { pollOnce(rules) }
                    result.exceptionOrNull()?.let { err ->
                        LogUtils.e(TAG, "poll failed: ${err.message}", err)
                        DebugSwitchManager.noteError(
                            this@DebugWatchService,
                            err.message ?: err.javaClass.simpleName,
                        )
                    }
                    // 心跳：页面靠它判断服务是不是还活着（被系统杀掉会停在这里）。
                    p.edit().putLong(DebugSwitchManager.KEY_LAST_POLL, System.currentTimeMillis()).apply()
                    delay(POLL_MS)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        stopForegroundCompat()
        super.onDestroy()
    }

    @Synchronized
    private fun pollOnce(rules: Set<String>) {
        if (!DebugSwitchManager.hasWrite(this)) return
        val power = getSystemService(PowerManager::class.java)
        // 熄屏时不可能有应用切到前台，省掉 binder 调用。
        if (power?.isInteractive == false) return
        val now = System.currentTimeMillis()
        if (now - usageCheckedAt > USAGE_RECHECK_MS) {
            usageOk = DebugSwitchManager.hasUsageAccess(this)
            usageCheckedAt = now
        }
        if (!usageOk) return
        val fg = readForeground(now) ?: foreground
        if (fg != foreground) {
            foreground = fg
            DebugSwitchManager.prefs(this).edit()
                .putString(DebugSwitchManager.KEY_LAST_FG, fg ?: "")
                .apply()
            if (fg != null && fg in rules) {
                restoreAt = 0
                DebugSwitchManager.holdOff(this, fg)
                DebugSwitchManager.noteAction(this, "off:$fg")
                LogUtils.i(TAG, "listed app in foreground, debug off: $fg")
            }
        }
        val inListed = fg != null && fg in rules
        val held = DebugSwitchManager.prefs(this)
            .getString(DebugSwitchManager.KEY_HOLD_PKG, "").orEmpty().isNotEmpty()
        when {
            inListed || !held -> restoreAt = 0
            // 保持关闭：退出名单应用也不恢复，等用户手动点「恢复调试」。
            DebugSwitchManager.keepOff(this) -> restoreAt = 0
            // 离开名单应用后先按设置的延时等一会儿，短时间跳到短信 / 验证码再回来不会来回拨。
            restoreAt == 0L -> restoreAt = now + DebugSwitchManager.restoreDelayMs(this)
            now >= restoreAt -> {
                restoreAt = 0
                DebugSwitchManager.restoreHeld(this)
                DebugSwitchManager.noteAction(this, "restore")
                LogUtils.i(TAG, "left listed app, debug restored")
            }
        }
    }

    private fun readForeground(now: Long): String? {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return null
        val first = lastEventTs == 0L
        val from = if (first) now - LOOKBACK_MS else lastEventTs
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return null
        val e = UsageEvents.Event()
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.packageName !in TRANSIENT) {
                latest = e.packageName
            }
            if (e.timeStamp > lastEventTs) lastEventTs = e.timeStamp
        }
        // 刚起服务时有些 ROM 的 queryEvents 给不出最近那一条（应用早就在前台），
        // 退回按 lastTimeUsed 找最近用过的那个，避免「一开规则就不生效」。
        if (latest == null && first) return latestByStats(usm, now)
        return latest
    }

    /** 兜底：按 lastTimeUsed 找最近用过的包。 */
    private fun latestByStats(usm: UsageStatsManager, now: Long): String? {
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
        }.getOrNull() ?: return null
        return stats.filter { it.packageName !in TRANSIENT && it.lastTimeUsed > 0L }
            .maxByOrNull { it.lastTimeUsed }?.packageName
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_MIN),
        )
    }

    private fun startForegroundCompat() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(CHANNEL_NAME)
            .setContentText("打开名单里的应用时会自动关闭 USB 调试和无线调试")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}
