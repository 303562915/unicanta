package io.github.samolego.canta.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.samolego.canta.data.CantaSettings
import io.github.samolego.canta.data.SavedChat
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.UserEmailLoginResult
import io.github.samolego.canta.data.community.UserEmailStore
import io.github.samolego.canta.data.proto.AppSettingsProto
import io.github.samolego.canta.ui.component.AvatarLoader
import io.github.samolego.canta.ui.component.cachedAvatar
import io.github.samolego.canta.ui.component.loadCachedAvatar
import io.github.samolego.canta.ui.component.personAvatarUrl
import io.github.samolego.canta.util.BanRecord
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.PackageTelemetry
import io.github.samolego.canta.util.encodeBan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bump to show the onboarding again to everyone (existing users have 0). */
const val CURRENT_ONBOARDING_VERSION = 3

/**
 * Exposes [CantaSettings] as [StateFlow]s for the UI. Every value is derived
 * from the store, so the UI can never drift from what is persisted.
 *
 * [repository] is only used for the user's display name: it is the one setting that belongs to
 * the person rather than to the phone, so it is written through to the backend and pulled back on
 * start. Everything else stays on the device.
 */
class SettingsViewModel(
    private val settingsStore: CantaSettings,
    private val packageTelemetry: PackageTelemetry? = null,
    private val repository: PlanRepository? = null,
    /** The phone's stable lookup key, so a reinstall gets its old identity back. */
    private val deviceKey: String = "",
    /**
     * This phone, read when the identity is claimed. Sent with the bind so the backend knows which
     * model an install is even when the user never opens the community page — the catalog counts
     * people per model, and an identity with no model is a person nobody can count.
     */
    private val deviceProfile: suspend () -> DeviceProfile? = { null },
    /**
     * Which privilege route is in force right now, read at the moment the identity is claimed
     * (`root`, `shizuku`, `dhizuku`, `none`). Reported with the bind so the backend can say how
     * many installs run on each route — the Dhizuku one is new and would otherwise be invisible.
     */
    private val privilege: () -> String = { "" },
    /** 这台机器的 ANDROID_ID：随登录一起上报，别人的主页才看得见（见 `identity_bind`）。 */
    private val androidId: String = "",
    /** 恢复码在公共目录里的那份副本；读不到就当作「没设过」。见 `CantaPlatform.recoveryCode`。 */
    private val readRecoveryCode: () -> String = { "" },
    /** 把恢复码写进那份副本（后端已经存了哈希，这里只是留一份用户抄得回来的）。 */
    private val writeRecoveryCode: (String) -> Unit = {},
    /**
     * 把用户选的更新通道写到应用私有数据之外的一份副本里，清应用数据后还能读回来；
     * 见 `CantaPlatform.savedUpdateChannel`。
     */
    private val writeSavedUpdateChannel: (String) -> Unit = {},
    /** 打开「名单级别更新」后立即检查一次，并把结果提示给用户。 */
    private val onAutoUpdateBloatListEnabled: suspend () -> Unit = {},
) : ViewModel() {

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    private fun save(block: suspend CantaSettings.() -> Unit) {
        viewModelScope.launch { settingsStore.block() }
    }

    val autoUpdateBloatList = settingsStore.autoUpdateBloatListFlow.state(true)
    val confirmBeforeUninstall = settingsStore.confirmBeforeUninstallFlow.state(true)
    val bloatListUrl = settingsStore.bloatListUrlFlow.state("")
    val commitsUrl = settingsStore.commitsUrlFlow.state("")
    val allowUnsafeUninstalls = settingsStore.allowUnsafeUninstallsFlow.state(false)
    val hideSuccessDialog = settingsStore.hideSuccessDialogFlow.state(false)
    /** 锁屏后自动冻结 Google 服务组；见 [CantaSettings.autoFreezeGoogleFlow]。 */
    val autoFreezeGoogle = settingsStore.autoFreezeGoogleFlow.state(false)
    /** 冻结池成员（逗号分隔的包名）；见 [CantaSettings.poolPackagesFlow]。 */
    val poolPackages = settingsStore.poolPackagesFlow.state("")
    /** 冻结池标签（JSON）；见 [CantaSettings.poolTagsFlow]。 */
    val poolTags = settingsStore.poolTagsFlow.state("")
    /** 冻结池白名单（逗号分隔）；见 [CantaSettings.poolWhitelistFlow]。 */
    val poolWhitelist = settingsStore.poolWhitelistFlow.state("")
    /** 冻结池置顶（逗号分隔）；见 [CantaSettings.poolPinnedFlow]。 */
    val poolPinned = settingsStore.poolPinnedFlow.state("")
    val authEnabled = settingsStore.authEnabledFlow.state(false)
    /** 打开机场页面前是否要求验证；默认关闭，方式由用户选择。 */
    val airportAuthEnabled = settingsStore.airportAuthEnabledFlow.state(false)
    val airportAuthPasswordVerifier = settingsStore.airportAuthPasswordVerifierFlow.state(settingsStore.airportAuthPasswordVerifierNow)
    val airportAuthMethod = settingsStore.airportAuthMethodFlow.state(settingsStore.airportAuthMethodNow)

    val analyticsEnabled = settingsStore.analyticsEnabledFlow.state(false)

    /**
     * 本机记下的封号档案（原始 JSON，空串 = 没被封过）。
     *
     * 初值取**已经落盘**的那一份（见 `CantaSettings.banRecordNow`），所以启动第一帧就能拦人；
     * 之后网络上问到的结果会覆盖它。
     */
    val banRecord: StateFlow<String> = settingsStore.banRecordFlow.state(settingsStore.banRecordNow)

    /** The display name reviews and comments are signed with; the avatar is its first character. */
    val userName = settingsStore.userNameFlow.state("")

    /**
     * The number the backend handed this install, or 0 before it has one.
     *
     * The settings page shows it as "#10134" while no name has been picked: that number is what
     * everybody else sees this install as, which is the reason the page keeps asking them to pick
     * something better.
     */
    val identityUserId = settingsStore.identityUserIdFlow.state(0L)

    /**
     * 本机当前 token。实时连接、页面里的身份快照和轮换后的重建都盯着它：
     * token 换了但号码没换时，只观察号码不会重启连接，WebSocket 会继续按旧 token 认错人。
     */
    val identityToken = settingsStore.identityTokenFlow.state(settingsStore.identityTokenNow)

    /**
     * 这台手机设过恢复码没有（公共目录里那份副本在不在）。
     *
     * 只是「有没有」，不是口令本身：口令不进界面、不进设置文件，只有后端那份哈希和用户手里
     * 那一份（`Download/Canta/canta-recovery.txt`）知道它。
     */
    private val _recoveryCodeSet = MutableStateFlow(false)
    val recoveryCodeSet: StateFlow<Boolean> = _recoveryCodeSet.asStateFlow()

    /**
     * 自己设的头像直链；空串 = 没设过，界面画首字母圆。
     *
     * 出厂就是空串，和 [userName] 一样是"读了才知道"之前也可以安全用的值：没有头像本来就是这个
     * 默认状态，页面不会先闪一张别人的图再换回来。
     */
    val avatarUrl = settingsStore.avatarUrlFlow.state("")

    /**
     * 名字与头像都设过了没有——**没设过就不许往社区里写任何东西**（见 [IdentitySetup]）。
     *
     * 名字、头像直链、以及后端带回的「是否设过头像」三样合出来：改名或换头像当场变绿；
     * 「设过头像」以后端为准，清应用数据丢了直链也不会被误锁。三样都没读出来那版是 UNSET。
     */
    private val storedIdentitySetup: Flow<IdentitySetup> =
        combine(
            settingsStore.userNameFlow,
            settingsStore.avatarUrlFlow,
            settingsStore.hasAvatarFlow,
        ) { name, avatar, hasMark ->
            IdentitySetup(name = name, avatarUrl = avatar, hasAvatarMark = hasMark)
        }

    val identitySetup: StateFlow<IdentitySetup> =
        storedIdentitySetup.state(IdentitySetup.UNSET)

    /** The optional bar entries: off by default, turned on in the settings. */
    val showTweaksTab = settingsStore.showTweaksTabFlow.state(false)
    val showRecommendTab = settingsStore.showRecommendTabFlow.state(false)
    /** 底栏要不要给帖子页留一格。 */
    val showPostsTab = settingsStore.showPostsTabFlow.state(true)
    /** 底栏要不要给商城页留一格：出厂开着，与帖子同类。 */
    val showStoreTab = settingsStore.showStoreTabFlow.state(true)
    /** 底栏要不要给机场页（推荐 / 投票 / 众筹）留一格：出厂关着，自己在设置里点亮。 */
    val showAirportTab = settingsStore.showAirportTabFlow.state(false)
    val filterTweaksToDevice = settingsStore.filterTweaksToDeviceFlow.state(false)
    val bottomBarOrder = settingsStore.bottomBarOrderFlow.state("")

    /** Which arrangement the recommendations page was left in: false grid, true list. */
    val recommendationsListMode = settingsStore.recommendationsListModeFlow.state(false)

    /** Whether the safety page names this phone and opens on its picture; off unless turned on. */
    val showDevicePhoto = settingsStore.showDevicePhotoFlow.state(false)

    /** Whether the records tab empties itself at the next system start; off unless turned on. */
    val clearRecordsAfterBoot = settingsStore.clearRecordsAfterBootFlow.state(false)

    /**
     * 应用列表每一行要不要标「可卸 / 可停」（见 `PackageCapability`）。**出厂关**，
     * 开关在应用页右上角那个菜单里，跟「日志」挨着。
     */
    val showCapabilityBadges = settingsStore.showCapabilityBadgesFlow.state(false)

    /**
     * 「已停用」那一页要不要也列出系统自动停用的包。**出厂关**：那一页默认只收自己动手停的，
     * 系统停用的留在原处不动；想核对完整清单的人在设置页打开那一行（见 `AppList` 的过滤）。
     */
    val showDisabledApps = settingsStore.showDisabledAppsFlow.state(false)

    /** 「已停用」页的说明弹窗看过没有；看过一次就不再弹，出厂没看过。 */
    val disabledTabNoticeSeen = settingsStore.disabledTabNoticeSeenFlow.state(false)

    /** 主页第一次聚光引导看过没有；完成或跳过后不再弹。 */
    val mainGuideSeen = settingsStore.mainGuideSeenFlow.state(false)
    /** 方案页第一次聚光引导看过没有；完成或跳过后不再弹。 */
    val planGuideSeen = settingsStore.planGuideSeenFlow.state(false)

    /**
     * 记录页里点一行是进详情页（`true`）还是直接反向操作（`false`，出厂）；
     * 见 `AppSettingsProto.recordTapOpensDetail`。
     */
    val recordTapOpensDetail = settingsStore.recordTapOpensDetailFlow.state(false)

    /**
     * 列表里点一个包是弹小窗（`true`）还是直接进详情页（`false`，出厂）。
     * 存的是"弹窗"，所以界面上那个「点击应用打开详情页」的开关读的是它的反；
     * 见 `AppSettingsProto.appTapOpensDialog`。
     */
    val appTapOpensDialog = settingsStore.appTapOpensDialogFlow.state(false)

    /** Downloads a found release on its own; [confirmBeforeInstall] decides whether it waits for a tap. */
    val autoInstallUpdates = settingsStore.autoInstallUpdatesFlow.state(false)
    /** Whether installing a downloaded release asks first; off means it installs right away. */
    val confirmBeforeInstall = settingsStore.confirmBeforeInstallFlow.state(false)
    /**
     * The release whose automatic install already failed. The start-up check reads it so a build
     * that would not install is not downloaded and retried on every launch.
     */
    val skippedAutoInstallVersion = settingsStore.skippedAutoInstallVersionFlow.state("")
    val updateChannel = settingsStore.updateChannelFlow.state<String?>(null)

    /** The accent the app draws with, as ARGB; 0 is FlClash's own `#007AFF`. */
    val themeAccent = settingsStore.themeAccentFlow.state(0)
    /** Dark mode: 0 follows the system, 1 forces light, 2 forces dark. */
    val themeMode = settingsStore.themeModeFlow.state(0)
    /** 深色用纯黑底；出厂关。 */
    val pureBlackMode = settingsStore.pureBlackModeFlow.state(false)
    /** 底栏停靠（`true`）/ 悬浮（`false`，出厂）。 */
    val dockedNavBar = settingsStore.dockedNavigationBarFlow.state(false)
    /** 底栏切页动画：0 淡入，1 滑动。 */
    val tabAnimation = settingsStore.tabAnimationFlow.state(0)
    /** 二级页进/退动画：0 淡入，1 滑动，2 卡片式返回，3 关闭。 */
    val backAnimation = settingsStore.backAnimationFlow.state(0)
    /** 底栏液态玻璃档位，零值由 FlGlass.ofStored 解析。 */
    val liquidGlass = settingsStore.liquidGlassFlow.state(0)
    /** 界面字体族名，空串跟系统。 */
    val fontFamily = settingsStore.fontFamilyFlow.state("")
    /** 自定义字号倍数（85–130）与它是否生效。 */
    val textScalePercent = settingsStore.textScalePercentFlow.state(100)
    val customTextScale = settingsStore.customTextScaleFlow.state(false)
    /** 色彩风格：0 鲜艳，1 柔和，2 内容，3 单色。 */
    val colorStyle = settingsStore.colorStyleFlow.state(0)
    /** 自己调的那支主题色（ARGB），0 = 没调过。 */
    val customAccent = settingsStore.customAccentFlow.state(0)
    /** 主题色是否跟随系统动态取色。 */
    val followSystemAccent = settingsStore.followSystemAccentFlow.state(false)
    /** 底栏不透明度百分比（20–100）；0 = 跟液态玻璃那一档走。 */
    val navBarOpacity = settingsStore.navBarOpacityFlow.state(0)
    /** 玻璃底栏的镜片折射开关。 */
    val lensSeeThrough = settingsStore.lensSeeThroughFlow.state(true)
    /** 点赞提示音开着没有；出厂关，开关在主题页。 */
    val likeSound = settingsStore.likeSoundFlow.state(false)

    /**
     * 手动挑的界面语言，BCP-47 标签；空串 = 跟随系统。
     *
     * 初值取盘上那一份而不是空串：空串会让应用先按系统语言画一遍、等这一格到了再按新语言整棵树
     * 重建一次，看起来像"刚打开就被刷了一下"。
     */
    val appLanguage = settingsStore.appLanguageFlow.state(settingsStore.appLanguageNow)

    /** Optional language-learning entry; defaults off. */
    val learningModeEnabled = settingsStore.learningModeEnabledFlow.state(settingsStore.learningModeEnabledNow)
    /** Optional privacy entry; defaults off. */
    val privacyEntryEnabled = settingsStore.privacyEntryEnabledFlow.state(settingsStore.privacyEntryEnabledNow)
    val hiddenEntryText = settingsStore.hiddenEntryTextFlow.state(settingsStore.hiddenEntryTextNow)
    val hiddenEntryTapCount = settingsStore.hiddenEntryTapCountFlow.state(settingsStore.hiddenEntryTapCountNow)
    val learningRelockDelaySeconds = settingsStore.learningRelockDelaySecondsFlow.state(settingsStore.learningRelockDelaySecondsNow)
    /** Launch unlock mode and local verifier fields. */
    val launchUnlockMode = settingsStore.launchUnlockModeFlow.state(settingsStore.launchUnlockModeNow)
    val launchPattern = settingsStore.launchPatternFlow.state(settingsStore.launchPatternNow)
    val launchPasswordVerifier = settingsStore.launchPasswordVerifierFlow.state(settingsStore.launchPasswordVerifierNow)

    /**
     * The question the start-up lock asks and the date that answers it; both empty means no lock.
     *
     * Null until the store has been read, like [onboardingVersion]: the lock screen must never be
     * decided from a "not loaded yet" empty answer, or an install with a lock would flash the app
     * list for a frame before the question appeared. The two are read separately because they are
     * two fields, and the caller builds the gate with `launchGateOf`, which is also what decides
     * whether a stored pair is usable at all.
     */
    val launchQuestion: StateFlow<String?> = settingsStore.launchQuestionFlow.state<String?>(null)
    val launchAnswer: StateFlow<String?> = settingsStore.launchAnswerFlow.state<String?>(null)

    /**
     * 新消息要不要往系统通知栏弹；`false` 是出厂状态（要弹）。
     *
     * 存的是"静音"而不是"开启"，理由在 `AppSettingsProto.muteChatNotices` 上：proto3 省略零值，
     * 默认值只能是 `false`，而这件事的出厂状态是开着的。界面把它读成"消息通知"那个开关。
     */
    val muteChatNotices = settingsStore.muteChatNoticesFlow.state(false)

    /**
     * 关于页「作者的群」那一行的红点是不是点过了。出厂是没点过（`false`），点一次就永久熄灭。
     */
    val qqGroupSeen = settingsStore.qqGroupSeenFlow.state(false)
    /** 评论判官已读的最新举报编号。 */
    val commentJurySeenReportId = settingsStore.commentJurySeenReportIdFlow.state(settingsStore.commentJurySeenReportIdNow)

    /** 关于页最下面那张「最近更新」是否展开；出厂折叠，展开与否记在设置里。 */
    val updateHistoryExpanded = settingsStore.updateHistoryExpandedFlow.state(false)
    /** 关于页「赞助者（贡献值）」展开没展开；出厂折叠。 */
    val sponsorsExpanded = settingsStore.sponsorsExpandedFlow.state(false)

    /**
     * 各会话没发出去的草稿，`会话号 -> 正文`，最近写的在最后。
     *
     * 给界面读的是一份快照（`Map`）：`ChatScreen` 只需要在进来那一刻问一句「这个会话有没有草稿」，
     * 之后由它自己拿着 `draft` 改，不需要跟着每条草稿的写入重组整个页面。
     */
    val chatDrafts = settingsStore.chatDraftsFlow.state(emptyList<Pair<Long, String>>())

    /**
     * 本机收藏的聊天消息，收得最晚的在最后。
     *
     * 和草稿一样给一份快照：聊天页只在进这一屏时按会话号筛一遍，收藏/取消收藏会写回设置，
     * 下一帧自然跟着变。
     */
    val chatSaved = settingsStore.chatSavedFlow.state(emptyList<SavedChat>())

    /**
     * 已经确认过的群公告：`会话号 -> 公告指纹`。
     *
     * 聊天页只问一句「这个群的这条公告确认过没有」，所以这一层给一份快照就够；
     * 换新公告指纹不同，横幅会自己回来。
     */
    val noticeSeen = settingsStore.noticeSeenFlow.state(emptyMap<Long, String>())

    /**
     * 本机拉黑过的人（身份号）。
     *
     * 后端没有拉黑接口，这份名单只落在设置文件里：消息页据此把这些人的私聊从列表里滤掉。
     * 界面只问「这个人在不在里面」，所以在这一层就换成 `Set`，别让每个调用点各转一次。
     */
    val blockedPeers: StateFlow<Set<String>> =
        settingsStore.blockedPeersFlow.map { peers -> peers.toSet() }.state(emptySet<String>())

    /** 消息页上本人删掉的那几行（官方群名 / 会话号）；见 [AppSettingsProto.hiddenMessageRows]。 */
    val hiddenMessageRows: StateFlow<Set<String>> =
        settingsStore.hiddenMessageRowsFlow.map { rows -> rows.toSet() }.state(emptySet<String>())

    /**
     * 安全页顶部机型胶囊是不是点过了。出厂是没点过（`false`），点一次就永久停止呼吸提示。
     */
    val scopeHintSeen = settingsStore.scopeHintSeenFlow.state(false)

    /**
     * 「选择机型」上一次挑的是哪一台（见 `PlanScope.toStoredValue`，空串 = 全部机型）。
     *
     * **为什么放在这里而不是页面自己订阅**：页面级的 `collectAsStateWithLifecycle(initialValue = "")`
     * 在页面重新进入时（从应用详情返回、切 tab）第一帧拿到的是那个 `initialValue`，也就是空串 =
     * 「全部机型」，要等协程把存储读回来才换成真正选的那台。那一段中间态就是用户说的
     * 「每次退出来都先显示全部，然后再跳到我们之前选的」。
     *
     * 这个 ViewModel 跟着导航图活，比页面久：它一早就把值收进 `StateFlow`，页面任何时候读到的都是
     * 已经读好的那一份，不会先画一遍「全部机型」。
     *
     * **初值必须是存储里的现有值**，不能写 `state("")`：那个空串就是「全部机型」，首帧照样会先画
     * 全部再跳回来。`settingsStore.planScopeNow` 是同步读的现有值（存储构造时就已从磁盘读完），
     * 所以拿到的是真值。
     */
    val planScope = settingsStore.planScopeFlow.state(settingsStore.planScopeNow)

    /**
     * Whether the lock has been answered in this process.
     *
     * It lives here rather than in the composition for two reasons. Turning on the lock from the
     * about page must not lock the page that just turned it on — the writer is obviously the
     * owner — and a configuration change (rotation, dark mode, font size) rebuilds the activity,
     * which would otherwise ask for the answer again although the person never left the app.
     *
     * A ViewModel does not survive the process, so a real restart still asks: that is the whole
     * point of the feature.
     */
    private val _sessionUnlocked = MutableStateFlow(false)
    val sessionUnlocked: StateFlow<Boolean> = _sessionUnlocked.asStateFlow()

    /** The keypad was answered, or the owner just set or cleared the lock. */
    fun markSessionUnlocked() {
        _sessionUnlocked.value = true
    }

    /** The app left the screen: the next look at it starts behind the question again. */
    fun markSessionLocked() {
        _sessionUnlocked.value = false
    }

    /** Null until the stored settings have loaded, so the UI doesn't flash the wrong screen. */
    val onboardingVersion: StateFlow<Int?> = settingsStore.onboardingVersionFlow.state<Int?>(null)

    init {
        _recoveryCodeSet.value = runCatching { readRecoveryCode().isNotEmpty() }.getOrDefault(false)
        viewModelScope.launch { syncName() }
    }

    /** Retry the asynchronous device identity bind after a transient network failure. */
    fun retryIdentitySync() {
        viewModelScope.launch { syncName() }
    }

    /**
     * Claims this phone's identity and pulls the name that belongs to it.
     *
     * The device key is what makes a reinstall look like the same person: when this phone bound a
     * token before, the backend answers with that old token and the app adopts it, plus the number
     * and the name that came with it. A local name the cloud does not have yet is pushed up.
     */
    private suspend fun syncName() {
        val repo = repository ?: return
        var localToken = DeviceIdentity.ensure(settingsStore)
        // Best effort: a read that fails (no helper, no root) leaves the model empty here and the
        // backend keeps whatever an earlier call knew.
        val phone = runCatching { deviceProfile() }.getOrNull()
        var remote = repo.identify(localToken, deviceKey, phone, privilege(), androidId)
        if (remote == null) {
            // 登录被拒最常见的原因就是封号：认出来就记进本机档案（见 `util/BanRecord.kt`），
            // 之后断网启动也会停在封禁页。别的原因（断网、老后端）一律不写——
            // 把"没问到"当成"被封"，等于让断网的人被自己的手机锁在外面。
            rememberBanIfRefused(localToken)
            return
        }
        // 设备键命中旧号、但本地 token 还绑在新号上：不把这种裂开状态写进本机。
        // 换一根本机从未绑定过的 token 再走一次设备命中，让 token 和“我的”页面都落到旧号。
        if (remote.tokenAdopted == false) {
            val rotated = DeviceIdentity.newToken()
            val retried = repo.identify(rotated, deviceKey, phone, privilege(), androidId)
            if (retried != null && retried.tokenAdopted == true) {
                localToken = rotated
                settingsStore.setIdentityToken(rotated)
                remote = retried
            } else {
                // 换 token 后重绑没成功：保留新 token 但先清掉号码，宁可这一轮不认人，
                // 也不继续用旧 token 以另一个号发消息；下次启动设备键会重新绑定旧号。
                settingsStore.setIdentityToken(rotated)
                settingsStore.setIdentityUserId(0L)
                runCatching { DeviceIdentity.current(settingsStore) }
                return
            }
        }
        // 登录成功 = 没被封：把可能留下的旧档案清掉，解封之后下一次启动就正常进页面。
        if (settingsStore.banRecordFlow.first().isNotEmpty()) settingsStore.setBanRecord("")
        // Adopt the token the phone already owned, if this is a reinstall.
        val token = remote.token.ifEmpty { localToken }
        if (token != localToken) settingsStore.setIdentityToken(token)
        if (remote.userId > 0) settingsStore.setIdentityUserId(remote.userId)
        // 后端带回来的「设过头像」：清应用数据丢直链后，这道门靠它重新打开。
        if (remote.hasAvatar) {
            settingsStore.setHasAvatar(true)
        } else if (remote.userId > 0) {
            // 后端没这个标记，但头像可能还在图床上（老版本换头像没走过 markAvatar、或清数据丢了
            // 直链）：按身份号推地址探测一次，有图就把直链和标记都补上，别把人误锁成「没换头像」。
            // `wasMissing` 挡住「已经确认没头像」的人，避免每次启动都白问一遍。
            val probeUrl = personAvatarUrl(remote.userId.toString())
            if (probeUrl.isNotEmpty() && !AvatarLoader.wasMissing(probeUrl)) {
                val has = withContext(Dispatchers.Default) { AvatarLoader.load(probeUrl) != null }
                if (has) {
                    settingsStore.setAvatarUrl(probeUrl)
                    settingsStore.setHasAvatar(true)
                }
            }
        }
        val local = settingsStore.userNameFlow.first().trim()
        when {
            local.isEmpty() && remote.name.isNotEmpty() -> settingsStore.setUserName(remote.name)
            local.isNotEmpty() && local != remote.name -> repo.setName(token, local)
        }
        // 让 `DeviceIdentity.remembered()` 也跟上刚写入的 token/号码，页面重建时不再取到启动前的旧快照。
        runCatching { DeviceIdentity.current(settingsStore) }
    }

    /**
     * 登录被后端拒绝时，看一眼是不是封号；是就把它记进本机档案。
     *
     * 后端把封禁抛成 `account banned`（见 `20261201170000_canta_bans.sql` 的 `identity_of` /
     * `identity_bind`），PostgREST 会把它包进一段错误 JSON 里，所以这里按子串认，不要求格式。
     *
     * 认出来之后再问一次 [PlanRepository.banStatus]：理由、身份号、时间都在那张黑名单里，
     * 能问到就一起存下来（断网时就只有"这台机器被禁了"这一句）。
     */
    private suspend fun rememberBanIfRefused(token: String) {
        val repo = repository ?: return
        val refused = repo.lastError.orEmpty()
        if (!refused.contains("account banned", ignoreCase = true)) return
        val status = runCatching { repo.banStatus(token, deviceKey) }.getOrNull()
        settingsStore.setBanRecord(
            encodeBan(
                BanRecord(
                    token = status?.token.orEmpty().ifEmpty { token },
                    deviceKey = status?.deviceKey.orEmpty().ifEmpty { deviceKey },
                    userId = status?.userId.orEmpty(),
                    name = status?.name.orEmpty(),
                    reason = status?.reason.orEmpty(),
                    at = status?.at.orEmpty(),
                ),
            ),
        )
    }

    /**
     * 给这台手机设一个恢复码（口令）：后端只存哈希，公共目录里留一份明文副本供用户抄回。
     *
     * 这是「token 没了、设备锚点也被删了」时唯一还能认回原来那个号的路，所以只在一个前提下
     * 才写本机副本——后端真的收下了（`identity_code_set` 成功）。写失败就什么也不留，别让人
     * 以为自己有恢复码、真出事时才发现没有。
     *
     * @return 真的设上了没有；失败原因（口令太短、口令已被别的身份占用、断网）由调用方提示。
     */
    suspend fun setRecoveryCode(code: String): Boolean {
        val trimmed = code.trim()
        if (trimmed.length < DeviceIdentity.RECOVERY_CODE_MIN) return false
        val repo = repository ?: return false
        val token = DeviceIdentity.ensure(settingsStore)
        val remote = repo.setRecoveryCode(trimmed, token, deviceKey) ?: return false
        if (remote.token.isNotEmpty()) settingsStore.setIdentityToken(remote.token)
        if (remote.userId > 0) settingsStore.setIdentityUserId(remote.userId)
        runCatching { writeRecoveryCode(trimmed) }
        _recoveryCodeSet.value = true
        return true
    }

    /**
     * 用恢复码认回原来的身份：把后端认出来的 token、号码、名字全部收回本机。
     *
     * 认回之后后端也会把这台设备的 device_key 指过去（见 `identity_code_recover`），所以
     * 下一次启动直接就是本人，不必再输。
     *
     * @return 认出来了没有；口令错、还没设过、断网都是 false。
     */
    suspend fun restoreWithRecoveryCode(code: String): Boolean {
        val trimmed = code.trim()
        if (trimmed.length < DeviceIdentity.RECOVERY_CODE_MIN) return false
        val repo = repository ?: return false
        val token = DeviceIdentity.ensure(settingsStore)
        val remote = repo.restoreWithCode(trimmed, deviceKey, token) ?: return false
        if (remote.token.isNotEmpty()) settingsStore.setIdentityToken(remote.token)
        if (remote.userId > 0) settingsStore.setIdentityUserId(remote.userId)
        if (remote.name.isNotEmpty()) settingsStore.setUserName(remote.name)
        runCatching { writeRecoveryCode(trimmed) }
        _recoveryCodeSet.value = true
        return true
    }

    suspend fun loginWithEmail(
        emailStore: UserEmailStore,
        email: String,
        password: String,
        userId: Long = 0L,
    ): UserEmailLoginResult {
        return applyEmailLoginResult(emailStore.login(email, password, deviceKey, userId))
    }

    suspend fun loginWithEmailCode(
        emailStore: UserEmailStore,
        email: String,
        code: String,
        userId: Long = 0L,
    ): UserEmailLoginResult {
        return applyEmailLoginResult(emailStore.loginWithCode(email, code, deviceKey, userId))
    }

    /** Switch between accounts already linked to the signed-in email; no second verification. */
    suspend fun switchLinkedAccount(
        emailStore: UserEmailStore,
        email: String,
        userId: Long,
    ): UserEmailLoginResult {
        val result = emailStore.switchAccount(email, userId, deviceKey)
        return applyEmailLoginResult(result, deferRemoteSync = true)
    }

    private suspend fun applyEmailLoginResult(
        result: UserEmailLoginResult,
        deferRemoteSync: Boolean = false,
    ): UserEmailLoginResult {
        if (!result.success) return result
        val accountChanged = identityUserId.value != result.userId
        settingsStore.setIdentityToken(result.token)
        settingsStore.setIdentityUserId(result.userId)
        // A switch must not keep the previous account's display name or custom avatar.
        settingsStore.setUserName(result.displayName)
        if (accountChanged) {
            val avatarUrl = personAvatarUrl(result.userId.toString())
            val knownAvatar = avatarUrl.isNotEmpty() && cachedAvatar(avatarUrl) != null
            settingsStore.setAvatarUrl(if (knownAvatar) avatarUrl else "")
            settingsStore.setHasAvatar(knownAvatar)
        }
        runCatching { DeviceIdentity.current(settingsStore) }
        viewModelScope.launch { refreshEmailAvatar(result) }

        if (deferRemoteSync) {
            viewModelScope.launch { syncEmailIdentity(result) }
        } else {
            syncEmailIdentity(result)
        }
        return result
    }

    /** Detect the target account's real avatar instead of leaving the previous account's mark. */
    private suspend fun refreshEmailAvatar(result: UserEmailLoginResult) {
        val avatarUrl = personAvatarUrl(result.userId.toString())
        if (avatarUrl.isEmpty() || identityUserId.value != result.userId) return
        val cached = loadCachedAvatar(avatarUrl)
        if (identityUserId.value != result.userId) return
        if (cached != null) {
            settingsStore.setAvatarUrl(avatarUrl)
            settingsStore.setHasAvatar(true)
            return
        }
        if (AvatarLoader.wasMissing(avatarUrl)) return
        val loaded = withContext(Dispatchers.Default) { AvatarLoader.load(avatarUrl) }
        if (identityUserId.value != result.userId) return
        if (loaded != null) {
            settingsStore.setAvatarUrl(avatarUrl)
            settingsStore.setHasAvatar(true)
        }
    }

    /** Background metadata sync for an account switch; the server already moved the token. */
    private suspend fun syncEmailIdentity(result: UserEmailLoginResult) {
        val remote = repository?.identify(
            result.token,
            deviceKey,
            runCatching { deviceProfile() }.getOrNull(),
            privilege(),
            androidId,
        ) ?: return
        if (identityUserId.value != result.userId || remote.userId != result.userId) return
        if (remote.name.isNotBlank()) settingsStore.setUserName(remote.name)
        if (remote.hasAvatar) settingsStore.setHasAvatar(true)
        runCatching { DeviceIdentity.current(settingsStore) }
    }

    /** Records the onboarding choice; [contribute] is the analytics opt-in. */
    fun completeOnboarding(contribute: Boolean) = save {
        setAnalyticsEnabled(contribute)
        setOnboardingVersion(CURRENT_ONBOARDING_VERSION)
    }

    fun setAnalyticsEnabled(enabled: Boolean) = save {
        setAnalyticsEnabled(enabled)
        if (!enabled) packageTelemetry?.clearPending() ?: setPendingReboot(emptyList())
    }

    fun saveAutoUpdateBloatList(autoUpdate: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoUpdateBloatList(autoUpdate)
            if (autoUpdate) onAutoUpdateBloatListEnabled()
        }
    }
    fun saveConfirmBeforeUninstall(confirm: Boolean) = save { setConfirmBeforeUninstall(confirm) }
    fun saveBloatListUrl(url: String) = save { setBloatListUrl(url) }
    fun saveCommitsUrl(url: String) = save { setCommitsUrl(url) }
    fun saveAllowUnsafeUninstalls(allow: Boolean) = save { setAllowUnsafeUninstalls(allow) }
    fun saveHideSuccessDialog(hide: Boolean) = save { setHideSuccessDialog(hide) }
    fun saveAuthEnabled(enabled: Boolean) = save { setAuthEnabled(enabled) }
    fun saveAirportAuthEnabled(enabled: Boolean) = save { setAirportAuthEnabled(enabled) }
    fun saveAirportAuthPasswordVerifier(verifier: String) = save { setAirportAuthPasswordVerifier(verifier) }
    fun saveAirportAuthMethod(method: String) = save { setAirportAuthMethod(method) }
    fun saveShowTweaksTab(show: Boolean) = save { setShowTweaksTab(show) }
    fun saveShowRecommendTab(show: Boolean) = save { setShowRecommendTab(show) }
    fun saveShowPostsTab(show: Boolean) = save { setShowPostsTab(show) }
    fun saveShowAirportTab(show: Boolean) = save { setShowAirportTab(show) }
    fun saveShowStoreTab(show: Boolean) = save { setShowStoreTab(show) }
    fun saveFilterTweaksToDevice(enabled: Boolean) = save { setFilterTweaksToDevice(enabled) }
    fun saveBottomBarOrder(order: String) = save { setBottomBarOrder(order) }
    fun saveRecommendationsListMode(list: Boolean) = save { setRecommendationsListMode(list) }
    fun saveShowDevicePhoto(show: Boolean) = save { setShowDevicePhoto(show) }
    fun saveClearRecordsAfterBoot(clear: Boolean) = save { setClearRecordsAfterBoot(clear) }
    /** 应用列表要不要标「可卸 / 可停」；出厂关，开关在应用页右上角那个菜单里。 */
    fun saveShowCapabilityBadges(show: Boolean) = save { setShowCapabilityBadges(show) }
    /** 「已停用」那一页要不要也列出系统自动停用的包；出厂关，开关在设置页。 */
    fun saveShowDisabledApps(show: Boolean) = save { setShowDisabledApps(show) }
    /** 锁屏自动冻结 Google 服务组；服务本身的起停在设置页调 [io.github.samolego.canta.core.CantaPlatform.setGoogleAutoFreeze]。 */
    fun saveAutoFreezeGoogle(auto: Boolean) = save { setAutoFreezeGoogle(auto) }
    /** 冻结池成员；见 [CantaSettings.setPoolPackages]。 */
    fun savePoolPackages(packages: List<String>) = save { setPoolPackages(packages) }
    /** 冻结池标签；见 [CantaSettings.setPoolTagsJson]。 */
    fun savePoolTags(json: String) = save { setPoolTagsJson(json) }
    /** 冻结池白名单；见 [CantaSettings.setPoolWhitelist]。 */
    fun savePoolWhitelist(packages: List<String>) = save { setPoolWhitelist(packages) }
    /** 冻结池置顶；见 [CantaSettings.setPoolPinned]。 */
    fun savePoolPinned(packages: List<String>) = save { setPoolPinned(packages) }    /** 「已停用」页的说明弹窗点掉了：以后不再弹。 */
    fun saveDisabledTabNoticeSeen(seen: Boolean) = save { setDisabledTabNoticeSeen(seen) }

    fun saveMainGuideSeen(seen: Boolean) = save { setMainGuideSeen(seen) }

    fun savePlanGuideSeen(seen: Boolean) = save { setPlanGuideSeen(seen) }
    /** 记录页里点一行：进详情页（`true`）或直接恢复 / 卸载（`false`，出厂）。 */
    fun saveRecordTapOpensDetail(detail: Boolean) = save { setRecordTapOpensDetail(detail) }
    /** 列表里点一个包：弹小窗（`true`）或直接进详情页（`false`，出厂）。 */
    fun saveAppTapOpensDialog(showsDialog: Boolean) = save { setAppTapOpensDialog(showsDialog) }
    fun saveAutoInstallUpdates(auto: Boolean) = save { setAutoInstallUpdates(auto) }
    fun saveConfirmBeforeInstall(confirm: Boolean) = save { setConfirmBeforeInstall(confirm) }
    /** Records that the automatic install of [version] failed; empty clears the mark. */
    fun saveSkippedAutoInstallVersion(version: String) = save { setSkippedAutoInstallVersion(version) }

    /**
     * 清掉某一版的安装失败次数。
     *
     * 用户明确点「重新尝试自动更新」时一起清：那个计数是跨进程的自动重试闸门，只清 skip 标记
     * 而不清它，`check()` 仍然会因为次数用尽而拒绝自动下载，那一下点击就没有效果。
     */
    fun clearInstallFailureCount(version: String) = save {
        if (version.isNotBlank()) this.clearInstallFailureCount(version)
    }
    fun saveUpdateChannel(channel: String) {
        val normalized = if (channel == "dev") "dev" else "stable"
        // 这份副本就是为「清除数据后仍保留选择」准备的，先同步写下去；不能把它放在
        // viewModelScope 的异步任务里，否则用户紧接着点「清除数据」时，进程可能在写入前就被系统杀掉。
        runCatching { writeSavedUpdateChannel(normalized) }
        save { setUpdateChannel(normalized) }
    }
    fun saveThemeAccent(argb: Int) = save { setThemeAccent(argb) }
    fun saveThemeMode(mode: Int) = save { setThemeMode(mode) }
    fun savePureBlackMode(on: Boolean) = save { setPureBlackMode(on) }
    fun saveDockedNavBar(docked: Boolean) = save { setDockedNavigationBar(docked) }
    fun saveTabAnimation(value: Int) = save { setTabAnimation(value) }
    fun saveBackAnimation(value: Int) = save { setBackAnimation(value) }
    fun saveLiquidGlass(value: Int) = save { setLiquidGlass(value) }
    fun saveFontFamily(name: String) = save { setFontFamily(name) }
    fun saveTextScalePercent(percent: Int) = save { setTextScalePercent(percent) }
    fun saveCustomTextScale(on: Boolean) = save { setCustomTextScale(on) }
    fun saveColorStyle(value: Int) = save { setColorStyle(value) }
    fun saveCustomAccent(argb: Int) = save { setCustomAccent(argb) }
    fun saveFollowSystemAccent(on: Boolean) = save { setFollowSystemAccent(on) }
    fun saveNavBarOpacity(percent: Int) = save { setNavBarOpacity(percent) }
    fun saveLensSeeThrough(on: Boolean) = save { setLensSeeThrough(on) }
    fun saveLikeSound(on: Boolean) = save { setLikeSound(on) }

    /** 选一门界面语言（BCP-47 标签）；空串 = 跟随系统。 */
    fun saveAppLanguage(tag: String) = save { setAppLanguage(tag) }
    fun saveLearningModeEnabled(enabled: Boolean) = save { setLearningModeEnabled(enabled) }
    fun savePrivacyEntryEnabled(enabled: Boolean) = save { setPrivacyEntryEnabled(enabled) }
    fun saveHiddenEntryText(text: String) = save { setHiddenEntryText(text) }
    fun saveHiddenEntryTapCount(count: Int) = save { setHiddenEntryTapCount(count) }
    fun saveLearningRelockDelaySeconds(seconds: Int) = save { setLearningRelockDelaySeconds(seconds) }
    /** Persists an unlock choice; passwordVerifier must come from LaunchPassword.hash. */
    fun saveLaunchUnlockConfig(mode: String, pattern: String = "", passwordVerifier: String = "") {
        markSessionUnlocked()
        save { setLaunchUnlockConfig(mode, pattern, passwordVerifier) }
    }
    fun saveLaunchUnlockMode(mode: String) = saveLaunchUnlockConfig(mode)
    fun saveLaunchPattern(pattern: String) = saveLaunchUnlockConfig("pattern", pattern)
    fun saveLaunchPasswordVerifier(verifier: String) = saveLaunchUnlockConfig("password", passwordVerifier = verifier)

    /**
     * Sets the start-up lock to [questionId] answered by [answer] (`YYYY-MM-DD`), or clears it when
     * both are empty.
     *
     * The session counts as answered either way: whoever just picked the question and typed the
     * date in is the owner, and dropping them onto their own lock screen the instant they set it
     * would look like the app forgot what they were doing.
     */
    fun saveLaunchGate(questionId: String, answer: String) {
        markSessionUnlocked()
        save { setLaunchGate(questionId, answer) }
    }

    /** Turns the start-up lock off. */
    fun clearLaunchGate() = saveLaunchGate("", "")

    /** 静音（`true`）或恢复（`false`）新消息的通知栏提醒。 */
    fun saveMuteChatNotices(mute: Boolean) = save { setMuteChatNotices(mute) }

    /** 「作者的群」那行点过了：红点熄灭，而且不再亮起来。 */
    fun saveQqGroupSeen(seen: Boolean) = save { setQqGroupSeen(seen) }
    /** 评论判官已读最新举报编号；之后只有更大的新举报编号才会重新亮红点。 */
    fun saveCommentJurySeenReportId(reportId: Long) = save { setCommentJurySeenReportId(reportId) }

    /** 记住「最近更新」那张卡片是展开还是折叠。 */
    fun saveUpdateHistoryExpanded(expanded: Boolean) = save { setUpdateHistoryExpanded(expanded) }
    /** 记住关于页「赞助者（贡献值）」是展开还是折叠。 */
    fun saveSponsorsExpanded(expanded: Boolean) = save { setSponsorsExpanded(expanded) }

    /** 记下（或清掉，传空串）一个会话的草稿；防抖在调用方那边，这里每次都落盘。 */
    fun saveChatDraft(conversationId: Long, text: String) = save { setChatDraft(conversationId, text) }

    /** 收藏 / 取消收藏一条聊天消息；只落本机设置，后端不知道。 */
    fun saveChatSaved(entry: SavedChat, keep: Boolean) = save { setChatSaved(entry, keep) }

    /** 记下「这个群的这条公告我看过了」：以后不再自动挂横幅，换新公告才再出现。 */
    fun saveNoticeSeen(conversationId: Long, fingerprint: String) =
        save { setNoticeSeen(conversationId, fingerprint) }

    /** 拉黑或取消拉黑一个人；后端没有这个接口，落的是本机设置里的那份名单。 */
    fun saveBlockedPeer(peer: String, blocked: Boolean) = save { setBlockedPeer(peer, blocked) }

    /** 消息页上删掉 / 恢复一行（官方群传群名，其余会话传会话号）。 */
    fun saveMessageRowHidden(key: String, hidden: Boolean) = save { setMessageRowHidden(key, hidden) }

    /**
     * 记下换好的头像直链（传空串就是清掉，界面回到首字母圆）。
     *
     * 只落本机设置：图在上传那一步已经进了图床，这里存的是它的地址。后端没有头像字段，所以这份
     * 地址只在这台手机上用——「我的」那张身份卡和个人页照着它去图床取图。
     */
    fun saveAvatarUrl(url: String) = save {
        setAvatarUrl(url)
        // 上传成功即「设过头像」：本地这道闸当场打开，后端那一格由 markAvatar 同步置上。
        setHasAvatar(true)
    }

    /** 顶部机型胶囊点过了：呼吸提示停掉，以后只当普通按钮。 */
    fun saveScopeHintSeen(seen: Boolean) = save { setScopeHintSeen(seen) }

    /**
     * 记下「选择机型」挑的是哪一台（空串 = 全部机型）。
     *
     * 走 viewModel 而不是页面自己起协程：和 [saveScopeHintSeen] 同一条路，页面销毁不会把这次写入
     * 半路掐掉——"返回就变回全部机型"正是页面级状态被销毁的结果。
     */
    fun savePlanScope(scope: String) = save { setPlanScope(scope) }

    /**
     * Renames this install: the value is stored at once, so the page and the next review use it
     * even offline, and written to the backend so the same token gets it back anywhere.
     */
    fun saveUserName(name: String) {
        val trimmed = name.trim()
        viewModelScope.launch {
            settingsStore.setUserName(trimmed)
            val repo = repository ?: return@launch
            val token = DeviceIdentity.ensure(settingsStore)
            repo.setName(token, trimmed)?.let { if (it.userId > 0) settingsStore.setIdentityUserId(it.userId) }
        }
    }
}
