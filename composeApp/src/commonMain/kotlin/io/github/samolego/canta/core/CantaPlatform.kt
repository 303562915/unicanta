package io.github.samolego.canta.core

import io.github.samolego.canta.data.community.ResearchApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * What the privileged installer is doing, so a screen can say more than "正在安装".
 *
 * `pm install` itself announces nothing while it runs, so the only honest progress is naming the
 * stage: a reader stuck on "正在安装" for a minute cannot tell a slow push from a dead Shizuku.
 */
enum class InstallStage {
    /** Reading the APK, checking it is this app's own package. */
    PREPARING,

    /** Copying the APK into the public downloads folder so the shell can read it. */
    STAGING,

    /** Pushing the APK into `/data/local/tmp` in base64 chunks — the one stage with a real percentage. */
    PUSHING,

    /** `pm install` is running over Shizuku. */
    INSTALLING,

    /** Every shell route was refused for an access reason, so the same APK is tried as root. */
    ROOT,
}

/** The [InstallStage] percentage that means "this stage has no measurable length". */
const val INSTALL_PROGRESS_UNKNOWN = -1

/**
 * 一次自更新安装的结果。
 *
 * [failure] 为 null 就是装上了，否则是一句人话的原因。真正要看的是 [retryable]：它说的是
 * 「这次失败怪环境，不怪这个包」——特权运行时没起来、shell 没答上来、Shizuku 的用户服务这次
 * 没绑上，这些等一会儿再试就可能好了。调用方据此分开处理：
 *
 *  - `retryable = true`：别把这个版本钉成「装不上」，也别把包甩给系统安装器；等一会儿自己再试。
 *  - `retryable = false`：`pm` 真的拒绝了这个包（签名不符、降级、包名不符…），重试只会得到同一句
 *    话，这时候交给系统安装器、并且不再自动重试这一版才是对的。
 *
 * 分开的理由是实测的形状：绝大多数失败都是「下载完了、Shizuku 那一刻没就绪」，而旧逻辑把这种
 * 也会当成「这个包装不上」，于是永久停掉自动安装，用户只能看到「下载了却不自动装」。
 */
data class InstallAttempt(
    val failure: String? = null,
    val retryable: Boolean = false,
    /**
     * 已经把包交给本机的**第三方安装器**（InstallerX / InstallerX-Revived 这类），安装由它完成。
     *
     * 单独一位而不是复用 [succeeded]：[succeeded] 说"装上了"，这里既没有装上的证据，也不该
     * 当成"装不上"——**不弹错误、不重试、不钉死这一版**，包原样留在磁盘上由那一边读完安装。
     * 调用方（推荐详情页）据此画一句中性的「已交给 X」，而不是一行红字。
     */
    val handedOff: Boolean = false,
    /** The cached file is gone. Offer another download without counting an installer refusal. */
    val apkMissing: Boolean = false,
) {
    /** 装上了。 */
    val succeeded: Boolean get() = failure == null

    // USER_RESTRICTED alone can also mean a ROM policy refusal, not a user decision.
    internal val cancelledByUser: Boolean
        get() = !handedOff && failure != null && (
            failure.contains("Install canceled by user", ignoreCase = true) ||
                failure.contains("Install cancelled by user", ignoreCase = true) ||
                failure.contains("User rejected permissions", ignoreCase = true)
            )

    companion object {
        /** The APK replaced this app. */
        val Success = InstallAttempt()

        /** `pm` refused this package; asking again answers the same. */
        fun refused(failure: String) = InstallAttempt(failure)

        /** Nothing about the package was wrong — the runtime simply was not ready. */
        fun notReady(failure: String) = InstallAttempt(failure, retryable = true)

        /** 已经交给 [installer]（包名，仅用于显示一句"交给谁了"）。 */
        fun handedTo(installer: String) = InstallAttempt(installer, handedOff = true)
    }
}

/**
 * 一个 APK 文件里写的身份；读不出来（不是 APK / 文件不在）为 null。
 *
 * 社区推荐详情页要在装之前读它：按本机 ABI 选资产、判断"这台手机装的是哪个版本"都靠这几个
 * 字段。读的理由是时序——[CantaPlatform.installApk] 装成功之后会把本地那个 APK 删掉，装完
 * 再读就什么都读不到了。
 */
data class ApkFileInfo(val packageName: String, val versionName: String, val versionCode: Long)

/** 系统里装着的一份应用。 */
data class InstalledApp(val packageName: String, val versionName: String, val versionCode: Long)

/**
 * Result of a root-only system-app conversion.
 *
 * [detail] is shown only when the operation failed; it may be the shell's own diagnostic.
 */
data class SystemizeOutcome(
    val success: Boolean,
    val detail: String = "",
)

/** 上次从「推荐详情页」装的那一份：包名、版本名、release tag。 */
data class RememberedApk(val packageName: String, val versionName: String, val tag: String)

/** A recent local photo with an opaque ID and encoded thumbnail bytes. */
data class RecentChatPhoto(val id: String, val thumbnail: ByteArray)

/**
 * Abstraction over small, UI-facing platform capabilities so the shared UI
 * can remain target-agnostic. Each platform provides its own implementation.
 */
interface CantaPlatform {
    /**
     * Show a transient short message. Android shows a Toast; platforms without
     * one emit it on [messages] instead, which the app shows as a snackbar.
     */
    fun showMessage(message: String)

    /** Messages to show as snackbars; empty where [showMessage] shows them itself. */
    val messages: Flow<String>
        get() = emptyFlow()

    /** Open a URL in the platform's default browser. */
    fun openUrl(url: String)

    /**
     * 实测访问 [url] 的延迟/可达性，跟随系统当前网络与 VPN。
     *
     * 默认返回「当前平台不支持测速」；Android 用系统网络栈做一次真实连接，别在 UI 线程调用。
     */
    suspend fun probeUrl(url: String, timeoutMs: Long = 8_000L): SiteProbeResult =
        SiteProbeResult(reachable = false, reason = SiteProbeReason.UNSUPPORTED)

    /**
     * 用应用内置浏览器打开 [url]（Android 上是系统 WebView）。没有内置浏览器的平台返回
     * false，调用方回落到 [openUrl]。机场官网走这里：不跳外部浏览器，不会被别人的拦截页挡掉，
     * 登录态（Cookie / localStorage）也留在应用里。
     */
    fun openInAppBrowser(url: String): Boolean = false

    /**
     * Brings another app to the front by package name, false when this platform cannot or the app
     * is not there. The privilege managers keep their service in their own app, so "start the
     * service" or "allow Canta" is something only they can do: this is the door to them.
     */
    fun openApp(packageName: String): Boolean = false

    /** Opens the embedded TelemetryCleaner Android experience when this target supports it. */
    fun openTelemetryCleaner(): Boolean = false

    /** Opens the embedded TelemetryCleaner Dhizuku setup guide when this target supports it. */
    fun openTelemetryDhizukuGuide(): Boolean = false

    /**
     * True when F-Droid put this build in place. Every store re-signs what it ships, so an APK from
     * the GitHub release can never replace an F-Droid install (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`,
     * or a silent no-op after the user confirms): the updater has to send people back to the store
     * instead of downloading and installing on its own.
     */
    fun isInstalledFromFdroid(): Boolean = false

    /**
     * Whether [isVpnActive] can answer at all. The reminder that asks for a proxy runs only where
     * this is true: a desktop or web build has no VPN transport to inspect, and the constant `false`
     * of the default implementation would nag about something that platform cannot do anything
     * about.
     */
    fun supportsVpnDetection(): Boolean = false

    /**
     * Whether a VPN currently carries this device's traffic. The community backend is Supabase in
     * Tokyo, so on a phone without a proxy every community read looks like "the server is offline"
     * even though the network is fine; the onboarding asks this to say so instead of letting people
     * believe the app is broken.
     */
    fun isVpnActive(): Boolean = false

    /** Whether a VPN or system HTTP proxy is available when choosing an APK download route. */
    fun isDownloadProxyActive(): Boolean = isVpnActive()

    /**
     * Opens the place where the VPN is switched on: an installed proxy client when there is one
     * (its connect button is what actually matters), otherwise the system VPN screen. False where
     * the platform has neither.
     */
    fun openProxySettings(): Boolean = false

    /**
     * 打开系统的网络开关：Wi-Fi / 移动数据的那一块面板。
     *
     * 与 [openProxySettings] 分开，因为"连不上"有两种很不一样的解法：代理没开是前者，Wi-Fi
     * 自己不通（校园网要认证、酒店网要登录、家里路由器掉线）是后者。提示里给出两个入口，
     * 让人一眼选对，而不是把「换网络」也塞进 VPN 设置里。
     *
     * 默认 false：桌面、网页和测试没有这样一块面板，调用方据此自己收场。
     */
    fun openNetworkSettings(): Boolean = false

    /**
     * Open [appSchemes] in the app that claims them — the author's Coolapk page, a QQ group card —
     * and fall back to [web] when none of them is handled.
     *
     * The schemes are tried in order because the same app answers to more than one spelling of the
     * same deep link. Platforms without app deep links (the web build, the desktop build, tests)
     * just open [web]; that default is what keeps this an optional capability. An empty [web] means
     * there is no page worth opening, and the caller handles the "nothing opened" answer itself.
     *
     * Returns true when an app scheme was what got opened.
     */
    fun openLink(web: String, vararg appSchemes: String): Boolean {
        if (web.isNotEmpty()) openUrl(web)
        return false
    }

    /**
     * Whether [requireBiometric] is backed by a real local authentication prompt on this platform.
     * Desktop/web keep the no-op action-auth convention; privacy gates must fail closed there.
     */
    val supportsSecureBiometricAuthentication: Boolean get() = false

    /**
     * Request biometric/device-credential authentication before an action.
     * [title] and [subtitle] are shown by the system prompt; platforms
     * without biometrics should invoke [onSuccess] immediately.
     */
    fun requireBiometric(title: String, subtitle: String, onSuccess: () -> Unit)

    fun copyToClipboard(text: String)
    fun readClipboard(): String?

    /** 把应用图标钉到桌面（Android 的「添加到主屏幕」）；非 Android 平台空实现。 */
    fun addPinShortcut(packageName: String, label: String) {}

    /** 把某个应用的 APK 导出到用户选的位置（Android 走 SAF）；非 Android 平台空实现。 */
    fun extractApk(packageName: String) {}

    /**
     * 当前平台是否提供「用 Root 把第三方应用转为系统应用」。
     *
     * 这个能力依赖 Android 的 Root 挂载模块，不是普通文件操作；桌面、网页与测试不显示入口。
     */
    val supportsRootSystemize: Boolean get() = false

    /**
     * 用 Root 把一个已安装的第三方应用写入系统挂载模块，重启后以系统应用方式挂载。
     *
     * 应用本身不卸载、不重装，原应用数据与已授权限保留；不会新增权限，也不是把 APK 直接写进
     * 只读的 `/system`。需要 Magisk、KernelSU 或 APatch 一类提供 `/data/adb/modules` 的 Root 管理器。
     */
    suspend fun systemizeApp(packageName: String): SystemizeOutcome =
        SystemizeOutcome(false, "当前平台不支持用 Root 转为系统应用")

    /** 本机是否记录过由 UniCanta 创建的系统化模块；桌面、网页默认 false。 */
    fun isSystemizedByCanta(packageName: String): Boolean = false

    /** 移除 UniCanta 为 [packageName] 创建的 Root 系统挂载模块；重启后恢复为普通应用。 */
    suspend fun revertSystemize(packageName: String): SystemizeOutcome =
        SystemizeOutcome(false, "当前平台不支持撤销系统化")

    /** 系统化模块写入或移除后安排重启；成功返回表示重启命令已经发出。 */
    suspend fun rebootForSystemize(): SystemizeOutcome =
        SystemizeOutcome(false, "当前平台不支持重启")

    /**
     * 剪贴板当前内容的时间戳（毫秒），每次有人复制都会变；拿不到的平台回答 0。
     *
     * 为什么要它：分享码识别靠「这份内容处理过没有」去重，而判断"是同一份"和"是同一段文字"不是
     * 一回事——同一段文字被重新复制一次，人期待它再打开一遍，只有时间戳能区分。Android 覆盖这个
     * 方法（见 `AndroidCantaPlatform.clipboardStamp`）；桌面、网页与测试沿用 0，判据退回逐字比较。
     */
    fun clipboardStamp(): Long = 0L

    /**
     * Writes [content] to a file the user can pull off the device without the app: on Android
     * `Download/Canta/[fileName]`, on the desktop the user's Downloads folder. Returns where the
     * file landed, or null where there is no such place (the web build).
     */
    fun exportLog(fileName: String, content: String): String? = null

    /**
     * 把一份文本当成文件交给系统的分享面板，让用户自己选去处——发到电脑（微信文件传输助手、
     * QQ、附近分享、邮件），或者存下来再用数据线拷走。
     *
     * 用在"这个手机马上要被救回来"这种文件上：恢复脚本要在电脑上双击运行，手机自己跑不了，
     * 所以不能只写进下载目录等用户去找。Android 写成 `Download/Canta/[fileName]` 再分享那个
     * URI；没有分享面板的平台（桌面、网页、测试）沿用默认实现回答 false，调用方改成提示保存路径。
     */
    fun shareFile(fileName: String, content: String, mimeType: String = "text/plain"): Boolean = false

    /**
     * 锁屏后自动冻结「Google 服务」那一组。Android 起一个前台服务监听 `ACTION_SCREEN_OFF`；
     * 桌面、网页、测试没有这回事，默认什么都不做。
     */
    fun setGoogleAutoFreeze(enabled: Boolean) {}

    /**
     * 安排 [minutes] 分钟后把 [packageName] 冻结（Hail 的延迟冻结）。Android 用 AlarmManager
     * 发一条广播，接收器醒来后 suspend；桌面、网页没有这一套。
     *
     * @return 闹钟真的排上了才返回 true；平台不支持或系统拒绝时返回 false，调用方据此决定要不要
     * 提示"已安排"——不然用户会以为设好了，到点什么都没发生。
     */
    fun scheduleDeferredFreeze(packageName: String, minutes: Int): Boolean = false

    /** 撤销还没触发的延迟冻结（解冻、移出池子、卸载时调）。 */
    fun cancelDeferredFreeze(packageName: String) {}

    /**
     * 让用户从文件管理器里挑一个文本文件，返回它的内容（UTF-8）。取消、超时、打不开都回答 null。
     *
     * 用在「导入名单」这类回到设备上的文件：导出的 JSON 由用户自己保管、自己再挑回来。
     * 桌面端用 AWT 的文件对话框，网页与测试这些没有文件系统的目标沿用默认实现回答 null。
     */
    suspend fun pickTextFile(mimeTypes: List<String> = listOf("application/json", "text/plain")): String? = null

    /**
     * 让用户挑一个小米 bugreport 压缩包（`bugreport-*.zip`），平台层解开嵌套 zip 拿到里面的
     * `bugreport-*.txt`，逐行回调给 [onLine]（Android 上在 IO 线程）。全程流式读，不把整份日志
     * 塞进内存。
     *
     * @return true = 读到了并全部交给 [onLine]；false = 取消、超时、打不开或者平台没有这个能力。
     */
    suspend fun readBugreportLines(
        mimeTypes: List<String> = listOf("*/*"),
        onLine: (String) -> Unit,
    ): Boolean = false

    /**
     * 让用户自己挑保存位置，把 [content] 写成 [fileName]；返回写到哪里（给用户看的一句话），
     * 取消、超时或者平台没有这个能力都回答 null。
     *
     * 和 [exportLog] 的区别就是"位置由谁定"：那个写死在 `Download/Canta/`，这个拉起系统的
     * 「存储到」界面（Android 是 SAF 的 `ACTION_CREATE_DOCUMENT`，桌面是 AWT 的保存对话框），
     * 用户想放哪就放哪——U 盘、网盘挂载、别的文件夹都行。
     */
    suspend fun saveFileAs(
        fileName: String,
        content: String,
        mimeType: String = "application/json",
    ): String? = null

    /**
     * A stable, hashed identifier of this device, used only to hand a reinstall its old identity
     * back: the identity token itself is random and stays the secret, this is just the lookup key.
     *
     * It must survive uninstalling the app and must not be a raw hardware identifier. Android
     * answers with a hash of `Settings.Secure.ANDROID_ID` plus the build fingerprint (ANDROID_ID is
     * scoped to the app's signing key and survives reinstalls; IMEI and the serial number are
     * unreadable for a normal app on Android 10+). Empty where the platform has no such value, in
     * which case the app keeps working with its token alone.
     */
    fun deviceKey(): String = ""

    /**
     * [deviceKey] 是不是「系统给的、卸载重装仍然不变」的那种键。
     *
     * Android 上只有 `ANDROID_ID` 读得到才算稳定。读不到时设备键退成公共目录里的随机锚点
     * （见 `AndroidCantaPlatform.deviceAnchor`）：它仍然每机唯一，但**用户能删掉那个文件**，
     * 删了这台机器就认不回自己的身份。这种机器才需要劝人设一个密码——其他机器不打扰。
     */
    fun deviceKeyIsStable(): Boolean = true

    /**
     * 这台机器的 `ANDROID_ID` 原值，只用来在「身份密码」弹窗里给用户看一眼。
     *
     * 为什么值得显示：设备键稳不稳定全看它读不读得到，而用户看到的后果是「我的号会不会丢」。
     * 把原值摆在弹窗里（读不到时就是空），「为什么这台机器要我设密码」当场就有答案，不必解释
     * 一堆哈希算法。它只显示在用户自己的屏幕上，不上传、不进日志。
     */
    fun androidId(): String = ""

    /**
     * This install's recovery code, as a copy kept outside the app's private data
     * (`Download/Canta/canta-recovery.txt` on Android); empty when none was saved or the copy is
     * unreadable.
     *
     * 它只是一份「看得见的副本」：身份真正靠口令认回是后端 `identity_code_recover` 做的。
     * 副本丢了不影响口令本身还在后端生效——本机读不到只说明这份提示没了。
     */
    fun recoveryCode(): String = ""

    /**
     * Writes the recovery code to that same public copy; a platform that cannot do it stays silent
     * (the backend copy still works).
     */
    fun saveRecoveryCode(code: String) {}

    /**
     * 用户在关于页选过的更新通道，存在应用私有数据之外的一份副本
     * （Android 上是 `Download/Canta/canta-update-channel.txt`）。清应用数据之后
     * 还读得到，于是清数据不会把人从开发版 / 稳定版切到另一条通道。
     * 返回 `"dev"` 或 `"stable"`，没选过或读不到时返回空串。
     */
    fun savedUpdateChannel(): String = ""

    /** 把用户选的更新通道写到应用私有数据之外；写不进去的平台保持空实现。 */
    fun saveUpdateChannel(channel: String) {}

    /** Keep an active self-update download alive while Android is backgrounded. */
    fun setUpdateDownloadActive(active: Boolean) {}

    /** Keep this recommendation download alive independently of other APK downloads. */
    fun setApkDownloadActive(taskId: String, active: Boolean) {}

    /**
     * Downloads [url] into a place the privileged helper can read, reporting the bytes that arrived
     * and the size the server announced.
     *
     * [onProgress] receives a [total] of 0 or less when the answer carries no length — a chunked
     * response, or a proxy that drops `Content-Length`. That case has to be shown as an
     * indeterminate spinner: computing a percentage against a size nobody announced is exactly how
     * a running download sits at 0% while it works.
     *
     * A platform downloader is expected to survive a transfer that dies: keep the bytes it already
     * has, continue them with a `Range` request on the next attempt, and retry a few times by
     * itself. The caller therefore treats one call as "get me this APK", not as "one HTTP request":
     * asking the reader to tap download again after a dropped proxy node is the failure this
     * contract exists to remove.
     *
     * Returns [UpdateDownload.Done] with the absolute path, or [UpdateDownload.Failed] with the
     * reason, so the caller can offer the download page instead of a dead end. The file has to
     * survive until [installUpdate] reads it, so it goes next to the app's own cache rather than
     * into a temporary directory that is cleaned up on the next start.
     */
    suspend fun downloadUpdate(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        /**
         * 临时文件（`.part` / 分段 `.seg*`）名字的后缀。同一个 [fileName] 的不同下载源各用各的
         * 后缀，换源时就不会拿上一个源留下的半截文件续传。空串 = 沿用 `fileName.part`。
         */
        partSuffix: String = "",
        /**
         * Identity of the release this download belongs to. Android uses it to decide whether
         * an already-downloaded update APK may be reused under its single stable file name.
         * Empty means the implementation may fall back to [url].
         */
        cacheKey: String = "",
    ): UpdateDownload = UpdateDownload.Failed(UpdateDownloadFailure.UNSUPPORTED)

    /** 是否支持原生推荐 APK 下载；不支持的平台也不应向下载源发测速请求。 */
    val supportsApkDownload: Boolean get() = false

    /**
     * 下载一个**第三方应用**的安装包（社区推荐页直装用这条）。
     *
     * 与 [downloadUpdate] 是同一份契约，唯一的区别是实现方**可以**用分段并发把它下得更快：
     * 推荐应用里有一批几十上百兆的包（Bitwarden 98 MB、CyIME 83 MB、syncthing 51 MB），单连接在
     * 移动网络上常常跑不满带宽，拖着十几分钟。自更新那条路（[downloadUpdate]）故意保持不变——
     * 那个包只有十几兆，多连接带来的收益抵不过多一条会失败的路径。
     *
     * 默认实现直接退回 [downloadUpdate]：桌面 / 网页没有这套东西，"单流"就是正确答案。
     */
    suspend fun downloadApk(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        /** 见 [downloadUpdate] 的 `partSuffix`：推荐下载按源区分临时文件名用。 */
        partSuffix: String = "",
    ): UpdateDownload = downloadUpdate(url, fileName, onProgress, partSuffix)

    /**
     * 手动「取消下载」之后清掉这一份包的临时下载文件：`.part`、分段 `.seg*`，以及按下载源加过
     * 后缀（`s$index`）的那几份。已经下完落地的正式包与它的校验文件不动。
     *
     * 默认空实现：没有本地下载目录的平台无需处理。
     */
    fun discardApkPartial(fileName: String) {}

    /**
     * Installs the APK at [path] over this app through the privileged runtime, i.e. `pm install`
     * as Shizuku's identity. Answers [InstallAttempt.Success] when the APK replaced this app, or
     * the reason it did not — see [InstallAttempt] for why "没装成" is two different outcomes.
     *
     * [onStage] is called before every route the APK is offered to, with a 0–100 percentage while
     * the APK is being pushed (`/data/local/tmp`) and [INSTALL_PROGRESS_UNKNOWN] everywhere else:
     * `pm install` reports nothing while it runs, and a made-up number is worse than the stage name.
     *
     * Platforms without a privileged helper answer with an explanation instead of throwing: the
     * caller shows it and leaves the manual download link in place.
     */
    suspend fun installUpdate(
        path: String,
        onStage: (InstallStage, Int) -> Unit = { _, _ -> },
    ): InstallAttempt = InstallAttempt.refused("this build cannot install updates")

    /**
     * 安装磁盘上的任意 APK —— 社区推荐页直装第三方开源应用用这条，走与自更新相同的四条通道。
     *
     * 与 [installUpdate] 的区别只有一处：不检查包名是不是本应用，所以不会把"装别人的应用"当成
     * "更新失败"。装成功之后由实现方删除这个安装包；失败时保留，用户点重试不必重新下载。
     */
    suspend fun installApk(
        path: String,
        onStage: (InstallStage, Int) -> Unit = { _, _ -> },
    ): InstallAttempt = InstallAttempt.refused("this build cannot install apks")

    /**
     * 这台设备支持的 ABI，最优先的在前（Android 的 `Build.SUPPORTED_ABIS`）。
     *
     * 空表 = 这个平台没有这个概念，调用方退回"按资产名猜架构"：桌面、网页没有"给这台手机装
     * 哪个包"这件事，默认实现回答空表就是正确答案。
     */
    fun supportedAbis(): List<String> = emptyList()

    /**
     * 读磁盘上 [path] 那个 APK 的包名与版本。装之前读——[installApk] 成功后会删掉这个文件。
     *
     * 读不出来（不是 APK、文件不在、解析失败）回答 null，不抛：调用方据此退到"按资产名判断"。
     */
    fun apkFileInfo(path: String): ApkFileInfo? = null

    /**
     * 更新目录里是否已经躺着一个**完整**的、文件名为 [fileName] 的 APK（上次下完但没装成的那份）。
     *
     * 有就返回它的绝对路径；没有、不是完整的 APK（下了一半）、或者这个平台没有更新目录，返回 null。
     * 平台可将同名旧缓存迁入隔离目录，查询期间不下载。调用方据此显示「安装（已下载）」。
     */
    fun cachedApkPath(fileName: String): String? = null

    /** 这台手机上装着的 [packageName]；没装返回 null。 */
    fun installedApp(packageName: String): InstalledApp? = null

    /** 用户主动预览科研助手申请时读取本机非系统应用。平台不支持或清单受限时返回 null。 */
    suspend fun loadResearchApps(): List<ResearchApp>? = null

    /**
     * 打开 [packageName] 这个应用的主界面。
     *
     * 返回 false 表示打不开：系统里没装、它没有可启动的入口（纯后台服务 / 只提供 Activity 别名给
     * 别的应用），或者系统拒绝启动。调用方据此把「打开」按钮画成不可点，而不是让用户点了没反应。
     */
    fun launchApp(packageName: String): Boolean = false

    /** 这个 GitHub 项目上次从推荐页装的那一份；没记录返回 null。 */
    fun rememberedApkInstall(projectUrl: String): RememberedApk? = null

    /** 记下"这个项目用推荐页装了一份"，下次进详情页用它判断本机版本与是否需要更新。 */
    fun rememberApkInstall(projectUrl: String, info: RememberedApk) = Unit

    /**
     * Hands the APK at [path] to the system package installer through a content:// URI the
     * installer is granted read access to — the path-agnostic way to install, used when the
     * privileged `pm install` cannot read any location the app can write (scoped storage hides
     * `Android/data` from the shell, and ROMs differ on what else they allow). The reader then
     * confirms the install in the system dialog. Returns true when an installer screen launched.
     */
    fun requestInstall(path: String): Boolean = false

    /** Closes the app, so the freshly installed version starts clean on the next launch. */
    fun exitApp() = Unit

    /**
     * 让系统栏（状态栏 / 导航栏）的底色跟着页面背景走。
     *
     * 正常情况下用不上：`enableEdgeToEdge` 之后系统栏是透明的，页面自己就画到那底下。但小米 /
     * 澎湃这类 ROM 在「经典导航键」（三键导航）下不让应用画到系统栏下面，那两条由系统自己填色，
     * 于是在浅色页面上看着是上下各一条黑框。系统既然不给铺，就让它的颜色等于页面底色，视觉上
     * 连成一片。桌面 / 网页 / 测试没有系统栏，沿用默认的空实现。
     *
     * @param backgroundArgb 页面背景色（ARGB，`MaterialTheme.colorScheme.background`）
     * @param lightBars 背景是浅色时为 true，此时系统栏图标要用深色
     */
    fun followSystemBarColor(backgroundArgb: Long, lightBars: Boolean) = Unit

    /**
     * 系统强调色（Android 12+ 的动态取色），ARGB；读不到返回 0。
     *
     * 主题页色板的第一格「跟随系统」用它。桌面 / 网页没有这个概念，保持默认的 0 ——
     * 那边这一格会退成"用 FlClash 的默认蓝"，不会变成一块黑。
     */
    fun systemAccentArgb(): Int = 0

    /**
     * 让用户挑一张图片，返回它的字节。
     *
     * 聊天里发图片走这条路：只有真的有相册的平台才需要实现它。桌面、网页、测试这些没有相册的
     * 目标沿用默认实现回答 null，调用方把 null 当成"没有图片"（用户取消也是这样），不报错。
     */
    suspend fun pickImage(): ByteArray? = null

    /** Pick multiple images when the platform picker supports it; default keeps older platforms single-select. */
    suspend fun pickImages(): List<ByteArray> = pickImage()?.let { listOf(it) }.orEmpty()

    /** Return at most one extra selection so feedback can tell the user when it reached the limit. */
    suspend fun pickFeedbackImages(remaining: Int): List<ByteArray> = pickImages().take(remaining + 1)

    /** Newest accessible photos first. Call from the attachment panel; Android may request access. */
    suspend fun recentChatPhotos(): List<RecentChatPhoto> = emptyList()

    /** Read a listed photo by ID, or return null if it is no longer accessible. Use [pickImage] as the fallback. */
    suspend fun readChatPhoto(id: String): ByteArray? = null

    /**
     * 把一张聊天图存到用户能找到的地方：Android 是相册里的 `Pictures/UniCanta`，桌面是 Downloads
     * 文件夹。返回 true 表示已经落地。
     *
     * [fileName] 只用于展示（相册里那一格叫什么），重名由系统自己加 `(1)` 之类，这里不负责去重。
     * 没有相册、没有写权限的地方（网页版、Android 9 及更早）回答 false，调用方据此提示失败；
     * 不抛异常——保存失败是"这一下没成"，不该把看图的界面打断。
     */
    suspend fun saveChatImage(fileName: String, bytes: ByteArray): Boolean = false

    /**
     * 把一张图压到 [maxBytes] 以内；压不动就回答 null。平台没有解码能力时也回答 null。
     *
     * 聊天里发图**只有超过上限才走这里**：图床不限制大小，6MB 是我们自己的产品规则（见
     * `data/imagebed/ImageBed.MAX_BYTES`）。线内的图原字节直传，不重编码——截图经一次 JPEG
     * 重编码，文字就糊了。压不动的老实现（桌面、网页、测试）沿用默认回答
     * null，调用方据此说"这张图太大，换一张"——它们本来也没有相册，[pickImage] 先一步回了 null。
     *
     * **这是同步的、会占住线程几百毫秒**：解码一张两千万像素的照片就是这个代价。调用方必须
     * 在协程里、并且自己挪到 `Dispatchers.Default` 之类的后台上下文再调它，不要在组合里直接调。
     * 输出是 JPEG，原图的透明通道会变成黑底（聊天图是相册里的照片，这个代价换来的体积更划算）。
     */
    fun compressImage(bytes: ByteArray, maxBytes: Int): ByteArray? = null

    /**
     * 头像专用：按 [crop] 裁成正方形、缩到头像尺寸，再压到 [maxBytes] 以内；压不下去回答 null。
     *
     * 和 [compressImage] 分开是因为两边的目标不一样：聊天图要能放大看（长边留 2560、6MB 上限），
     * 头像最后只画一个 96dp 的圆，体积该落在 `20–200KB` 这一档（见
     * `data/imagebed/ImageBed.AVATAR_MAX_BYTES`）——太大是浪费，太小就糊了。
     *
     * [crop] 是归一化矩形（见 [ImageCrop]）；传 null 就是"整图居中裁方"，也就是以前的默认行为。
     *
     * **同步、会占住线程几十到几百毫秒**：调用方必须挪到 `Dispatchers.Default` 再调。
     * 没有解码能力的平台（桌面、网页、测试）沿用默认回答 null——它们也没有相册，[pickImage] 先一步回 null。
     */
    fun compressAvatar(bytes: ByteArray, crop: ImageCrop?, maxBytes: Int): ByteArray? = null

    /**
     * 有人给这个身份发了新消息，在系统通知栏提醒一次。
     *
     * [conversationId] 同时是"点开去哪一页"的钥匙和通知的 id：同一会话的新消息覆盖上一条，
     * 不同会话各占一格，所以一个人连发三条不会堆成三条通知。
     *
     * 这一条只负责"显示"，判断"该不该显示"是调用方的事（它才知道基线、知道用户有没有关开关）。
     * 没有通知栏的平台（桌面、网页、测试）沿用默认实现，什么也不做。
     */
    fun notifyChat(conversationId: Long, title: String, body: String, unread: Int) = Unit

    /**
     * 把通知栏上关于聊天的提醒全部收掉。回到前台时调用：人已经在看着 app，那几条没有意义了。
     */
    fun clearChatNotices() = Unit

    /** 启动后台消息提醒前台服务（没有该能力的平台默认什么也不做）。 */
    fun startChatNoticeService(owner: String, token: String) = Unit

    /** 停止后台消息提醒前台服务。 */
    fun stopChatNoticeService() = Unit

    /** 告诉后台服务 app 现在是不是在前台：前台不弹系统通知，由页面自己显示。 */
    fun setChatNoticeForeground(visible: Boolean) = Unit

    /**
     * 通知权限现在是不是拿到了。没有这一步的平台回答 false，调用方据此不去申请。
     *
     * Android 13 起这是一项运行时权限，不给就什么都弹不出来；更早的版本装上就有。
     */
    fun canNotify(): Boolean = false

    /**
     * 申请通知权限，回答最后给没给。
     *
     * 平台没有这一步（桌面、网页、Android 13 以下）时回答 false——不是"失败"，是"不需要"，
     * 调用方只看 [canNotify] 决定要不要真的弹。
     */
    suspend fun requestNotifyPermission(): Boolean = false

    /**
     * 这个平台有没有「申请通知权限」这一步，也就是页顶那条「当前无法接收朋友的消息提醒」该不该摆。
     *
     * 桌面/网页没有系统通知这一层，[canNotify] 永远是 false；这时候再摆一条"打开提醒"就是
     * 一条点不开的提示。Android 13 起这是运行时权限，回答 true。
     */
    val canRequestNotify: Boolean get() = false

    /** Schedules or cancels the opt-in daily offline language-learning reminder. */
    fun scheduleLearningReminder(enabled: Boolean, time: String) = Unit

    /**
     * 用户从通知栏点开的那条消息属于哪个会话；平台没有通知栏的一侧是空流。
     *
     * 这是一次性事件而不是状态：冷启动时由入口把 intent 里的会话号塞进来，界面收一次就导航过去。
     * 用流而不是属性，是因为"点了一条通知"这件事发生过一次就是一次，重复读它会把页面又推一遍。
     */
    val chatIntents: Flow<Long>
        get() = emptyFlow()

    /**
     * 有人点了群邀请链接（`unicanta://group/<code>`）而进到这个 app 时，链接里的邀请码。
     *
     * 和 [chatIntents] 同一套：一次性事件、冷启动那一条由入口先存着，平台没有 scheme 入口的一侧
     * 是空流。入群动作不在这里做——平台不知道身份，也不该知道后端。
     */
    val groupInviteCodes: Flow<String>
        get() = emptyFlow()

    /** Screenshots taken while the sponsor QR dialog is visible; Android 14+ supplies this event. */
    val sponsorCodeScreenshots: Flow<Unit>
        get() = emptyFlow()

    /** Restrict screenshot prompts to the interval in which the sponsor QR dialog is on screen. */
    fun setSponsorCodeVisible(visible: Boolean) = Unit

    /** Called by the Android activity's system screenshot callback. */
    fun reportSponsorCodeScreenshot() = Unit

    /** A screenshot or explicit WeChat launch arms this one-shot foreground-return event. */
    fun armSponsorReturn() = Unit

    /** Called by the Android activity when it leaves the foreground with sponsor codes on screen. */
    fun reportSponsorActivityPaused() = Unit

    /** Called by the Android activity whenever it returns to the foreground. */
    fun reportSponsorActivityResumed() = Unit

    /** One-shot foreground return while the sponsor QR dialog is open. */
    val sponsorAppReturns: Flow<Unit>
        get() = emptyFlow()

    // ---------------------------------------------------------------------------------------
    // 工具页「调试开关」：直接写系统 Global 设置切 USB / 无线调试，并按前台应用自动关。
    // 只有 Android 有这套东西；其余平台沿用默认实现（不支持），页面据此提示。
    // ---------------------------------------------------------------------------------------

    /** 这个平台有没有「调试开关」页（Android 为 true）。 */
    val supportsDebugSwitch: Boolean get() = false

    /** 本应用包名：授权命令（pm grant / appops set）要用。 */
    fun appPackageName(): String = ""

    /** 读一次调试开关的整份状态。 */
    fun debugSwitchState(): DebugSwitchState = DebugSwitchState()

    /**
     * 写 USB / 无线调试开关；传 null 表示这一项不动。
     *
     * 成功返回 null，失败返回一句给人看的原因（没授权、被设备策略禁止、系统拒绝写入）。
     */
    fun setDebugSwitch(usb: Boolean? = null, wireless: Boolean? = null): String? =
        "当前平台不支持调试开关"

    /**
     * 保存按应用自动关调试的名单与总开关，并在 Android 上启动 / 停止前台监听服务。
     * 成功返回 null，失败返回原因（没授权、没给使用情况访问、名单为空）。
     */
    fun setDebugWatch(rules: List<String>, enabled: Boolean): String? =
        "当前平台不支持按应用关闭调试"

    /** 打开系统的「使用情况访问」授权页。 */
    fun openUsageAccessSettings() {}

    /**
     * 先关掉调试（USB / 无线 / 可选的开发者选项）再启动 [packageName]。
     *
     * 银行类应用在启动的头几帧就查调试状态，靠轮询来不及，所以给一个「先关再开」的入口。
     * 成功返回 null，失败返回原因（没授权、没有启动入口、系统拒绝启动）。
     */
    fun launchAppWithDebugOff(packageName: String): String? = "当前平台不支持调试开关"

    /** 保存按应用规则的选项：退出后延时恢复（毫秒）、退出后是否保持关闭；null = 不改。 */
    fun setDebugWatchOptions(
        restoreDelayMs: Long? = null,
        keepOff: Boolean? = null,
    ): String? = "当前平台不支持按应用关闭调试"

    /** 立刻把规则关掉的调试恢复回来（「保持关闭」模式下由用户手动点）。 */
    fun restoreDebugNow() {}

    /**
     * 切 MIUI / HyperOS 的「USB 安装」开关（Global `usb_install_enabled`）。
     * 成功返回 null，失败返回原因；非小米 ROM 上写这个 key 可能没有效果。
     */
    fun setUsbInstall(on: Boolean): String? = "当前平台不支持调试开关"

    /** 读一个系统属性（getprop）；读不到返回空串（桌面 / 网页 / 测试也返回空串）。 */
    fun systemProperty(name: String): String = ""

    // ---------------------------------------------------------------------------------------
    // 紫罗兰工具箱：本地偏好（传感器白名单、原机属性备份等）与任意文件选择（分区写入、模块刷入）。
    // 桌面 / 网页 / 测试沿用默认实现，页面会显示不支持。
    // ---------------------------------------------------------------------------------------

    /** 读一条工具箱本地偏好；没有时返回 null。 */
    fun readToolPref(key: String): String? = null

    /** 写一条工具箱本地偏好；value 为 null 时删除。 */
    fun writeToolPref(key: String, value: String?) {}

    /**
     * 让用户挑一个文件并复制到应用缓存，返回本地绝对路径；取消、失败或平台不支持返回 null。
     * 用于分区镜像写入和模块 zip 刷入（root shell 可读取应用缓存路径）。
     */
    suspend fun pickFileToCache(mimeTypes: List<String> = listOf("*/*")): String? = null

    /** 当前 Android 用户号（主用户为 0）；用于 sensorservice 的 --user 参数。 */
    fun currentUserId(): Int = 0

    /** 删除 [pickFileToCache] 产生的缓存文件；只允许删应用自己的 violet_picked 目录。 */
    fun deleteToolCacheFile(path: String) {}
}
