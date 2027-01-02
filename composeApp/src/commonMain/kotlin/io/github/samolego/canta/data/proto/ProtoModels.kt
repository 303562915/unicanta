@file:OptIn(ExperimentalSerializationApi::class)

package io.github.samolego.canta.data.proto

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

/*
 * Protobuf schema for persisted settings and presets, encoded with
 * kotlinx-serialization-protobuf. These mirror the former `settings.proto`
 * and `presets.proto` (proto3) and must stay byte-compatible with the
 * `app_settings.pb` / `presets.pb` files written by earlier Android releases:
 * never renumber or reuse a field number.
 *
 * All defaults are proto3 zero values on purpose: proto3 omits zero-valued
 * fields when encoding, so any other default would change the meaning of
 * a stored `false` / `""`.
 */

@Serializable
data class AppSettingsProto(
    @ProtoNumber(1) val autoUpdateBloatList: Boolean = false,
    @ProtoNumber(2) val confirmBeforeUninstall: Boolean = false,
    // 3 (disableRiskDialog) is unused now; kept so old files still decode.
    @ProtoNumber(3) val disableRiskDialog: Boolean = false,
    @ProtoNumber(4) val latestBloatCommitHash: String = "",
    @ProtoNumber(5) val bloatListUrl: String = "",
    @ProtoNumber(6) val commitsUrl: String = "",
    @ProtoNumber(7) val allowUnsafeUninstalls: Boolean = false,
    @ProtoNumber(8) val hideSuccessDialog: Boolean = false,
    @ProtoNumber(9) val authEnabled: Boolean = false,
    // 10 (disable_adb_helper) was used by development builds: never reuse it.
    @ProtoNumber(11) val analyticsEnabled: Boolean = false,
    @ProtoNumber(12) val onboardingVersion: Int = 0,
    @ProtoNumber(13) val pendingReboot: List<PendingUninstallProto> = emptyList(),
    /**
     * Packages of the last batch the user confirmed in the uninstall dialog; the next dialog
     * highlights whatever is after them, so a list pasted from somewhere else stands out.
     */
    @ProtoNumber(14) val lastConfirmedPackages: List<String> = emptyList(),
    /**
     * Packages that came back although the build had not changed, i.e. were most likely put back
     * by hand to rescue the device. Local only, never part of any request; shown once at start.
     */
    @ProtoNumber(15) val restoreSuspects: List<String> = emptyList(),
    /**
     * Random identity of this install (see `DeviceIdentity`), created on first use and kept
     * forever: it owns the uploaded plans, casts the vote and signs the comments, so the plans
     * page needs no account. Never leaves the device except inside those requests.
     */
    @ProtoNumber(16) val identityToken: String = "",
    /**
     * The number the backend gave this install on first login (10000, 10001, ...). Kept so the
     * app knows who it is without asking again; 0 means "not signed in yet".
     */
    @ProtoNumber(17) val identityUserId: Long = 0,
    /**
     * The name the settings page greets the user with. Local only: it never leaves the device,
     * and the avatar next to it is just its first character.
     */
    @ProtoNumber(18) val userName: String = "",
    /**
     * Whether the bar keeps an entry for the ROM tweaks page. Both optional pages are off by
     * default, so a fresh install shows the three pages everyone needs.
     */
    @ProtoNumber(19) val showTweaksTab: Boolean = false,
    /** Whether the bar keeps an entry for the recommended-apps page; see [showTweaksTab]. */
    @ProtoNumber(20) val showRecommendTab: Boolean = false,
    /**
     * 底栏给帖子页留一格。与上面两个同类：出厂关着，设置里把那一格点亮才出现。
     *
     * 帖子是独立一页（`posts` 路由），不是推荐页的第四个分段——它自带编辑器与本地草稿，
     * 和"看东西"的三页不是一回事。要不要摆在底栏由用户自己定。
     */
    /**
     * 底栏给帖子页留一格。
     *
     * **出厂就是开着的**：帖子是这五个页面之一，不是"想起来了才打开"的附加页，所以新装/升级
     * 上来底栏就有它（应用、规则、帖子、消息、我的，五格）。不想要的人在设置里把那一格点灭即可。
     * 工具页与推荐页不一样，那两个是可选页，出厂关着。
     */
    @ProtoNumber(46) val showPostsTab: Boolean = true,
    /**
     * 底栏给商城页留一格（积分、积分商城、兑换中心）。
     *
     * 与帖子同样出厂开着：它是"钱怎么来怎么花"的独立系统，不该藏在机场榜单里。
     */
    @ProtoNumber(47) val showStoreTab: Boolean = true,
    /**
     * 底栏给「机场」页留一格（推荐 / 投票 / 众筹）。
     *
     * 出厂关着：机场是"用哪家、跟谁合买"的附加页，不是每天都点的那几格；要的人自己在设置的
     * 底栏槽位里点亮。设置页不再单独摆一行入口——入口只有底栏这一处，少一个"从哪进"的岔路。
     */
    @ProtoNumber(59) val showAirportTab: Boolean = false,
    /**
     * When on, a new release is downloaded as soon as the update check finds one, and the app
     * installs it through Shizuku right after the download. The extra confirmation is the
     * [confirmBeforeInstall] switch, off by default.
     *
     * The default follows the update channel: stable on, dev off. A value written by an
     * explicit toggle is marked with [autoInstallUpdatesChosen] and always wins; see
     * `CantaSettings.autoInstallUpdatesFlow`.
     */
    @ProtoNumber(21) val autoInstallUpdates: Boolean = false,
    /**
     * 用户在「关于」页是否显式拨过「自动下载更新」开关。false = 没拨过，按更新通道取默认值
     * （稳定版开、开发版关）；true = 以 [autoInstallUpdates] 为准。
     */
    @ProtoNumber(93) val autoInstallUpdatesChosen: Boolean = false,
    /**
     * Whether the safety page names this phone and opens on its photograph. Off by default: the
     * model a phone reports is not something every user wants on screen, and the page reads the
     * same without it — the band, the counters and the page switch stay exactly where they were.
     */
    @ProtoNumber(22) val showDevicePhoto: Boolean = false,
    /** Update channel: empty defaults to the stable stream; "dev" keeps an explicit dev choice. */
    @ProtoNumber(23) val updateChannel: String = "",
    /**
     * The uninstall batch that was running when the app last stopped, if it was interrupted: the
     * packages that never got an answer. The next start offers to finish the list instead of
     * making the user find the same forty apps again. Empty when no batch was interrupted.
     */
    @ProtoNumber(24) val interruptedBatch: List<String> = emptyList(),
    /** When that batch started, epoch milliseconds; 0 when nothing is pending. */
    @ProtoNumber(25) val interruptedBatchStartedAt: Long = 0,
    /**
     * Which of the two arrangements the recommendations page was left in: false is the icon grid
     * it opens on, true is one card per app. Stored rather than remembered per visit, so leaving
     * the page and coming back shows the arrangement the reader chose — the page used to forget it
     * as soon as it left the composition.
     */
    @ProtoNumber(26) val recommendationsListMode: Boolean = false,
    /**
     * Whether the record of uninstalls and restores is dropped at the next system start. Off by
     * default: a log that empties itself is a surprise unless someone asked for it, and the log is
     * the only way back to what was removed for anyone who did not write it down.
     */
    @ProtoNumber(27) val clearRecordsAfterBoot: Boolean = false,
    /**
     * The boot this install last ran on (see `CantaHandler.bootId`), so "the phone was restarted"
     * can be told apart from "the app was opened again". Empty until a start reports one, and left
     * empty on platforms that cannot report a boot id.
     */
    @ProtoNumber(28) val recordsBootId: String = "",
    /**
     * The vote queue as it stood when this install last looked at it: one `id:agrees:disagrees`
     * triple per suggestion, in id order. Compared against the queue the backend answers now, it
     * is what lights the red dot on the recommendations tab — "somebody voted since you looked"
     * rather than "there are votes", which would never go out. Empty until the queue was seen.
     */
    @ProtoNumber(29) val votesSeen: String = "",
    /**
     * Whether a downloaded release waits for a tap before it replaces the running app. Off by
     * default: the download only happened because automatic updates are on, so the install is
     * what was asked for, and the install itself is slow enough that the "正在安装" line is read
     * before anything closes. Turned on, the confirmation dialog comes back.
     */
    @ProtoNumber(30) val confirmBeforeInstall: Boolean = false,
    /**
     * The accent the app draws with, as ARGB. 0 means "nothing picked yet", which is FlClash's
     * own `#007AFF`; the value is one of `FlAccent`'s colors. Local only, like everything else
     * about how this phone looks.
     */
    @ProtoNumber(31) val themeAccent: Int = 0,
    /**
     * Which dark mode the app draws in: 0 follows the system, 1 forces light, 2 forces dark.
     * 0 is both the proto3 zero value and the default behaviour, so an install that never picked
     * one keeps following the phone.
     */
    @ProtoNumber(32) val themeMode: Int = 0,
    /**
     * Whether the "no VPN" reminder is switched off for good. Off by default: the community data
     * lives in a Tokyo deployment, so a phone without a proxy silently shows cached or empty pages
     * that look like a broken app, and this reminder is the only thing that says why. "不再提示"
     * sets it, and it stays set — asking again after somebody said no is the nagging this exists
     * to avoid.
     */
    @ProtoNumber(33) val hideVpnNotice: Boolean = false,
    /**
     * 34 was a four-digit start-up lock during development and never shipped: the lock is a
     * question plus a date now ([launchQuestion] / [launchAnswer]). Kept so a build that stored
     * the old form still decodes, and never reused — the number stays spent.
     */
    @ProtoNumber(34) val launchRetiredPin: String = "",
    /**
     * 有人发消息来的时候，不要往系统通知栏弹。
     *
     * 存的是"静音"而不是"开启"，因为 proto3 会把零值省略、缺失的字段读回 Kotlin 默认值：默认值
     * 只能是 `false`，而这件事的出厂状态是"要提醒"。所以字段反过来命名——`false` 就是提醒开着，
     * 一个从没写过设置的老安装读出来正是这个意思，不必迁移。
     *
     * 它只管"要不要弹"，不管权限：权限没给的时候即使这里是 `false` 也弹不出来，
     * 那条申请在设置的同一格上（见 `CantaPlatform.requestNotifyPermission`）。
     */
    @ProtoNumber(35) val muteChatNotices: Boolean = false,
    /**
     * Which question the start-up lock asks, by `LaunchQuestion.id` (see `LAUNCH_QUESTIONS`).
     * Empty means no lock at all, which is the default: an app that opens straight into the list
     * is what everyone expects, and this is for the phone that gets handed to somebody who taps
     * first and reads later.
     *
     * The id, never the index: inserting a question in the middle of the list must not change
     * what an install that locked itself a year ago is being asked.
     */
    @ProtoNumber(36) val launchQuestion: String = "",
    /**
     * The date that answers [launchQuestion], written `YYYY-MM-DD` (for example `2000-11-01`).
     * Empty means no lock.
     *
     * Stored in plain text on purpose: this protects against a stray tap, not against somebody who
     * has the phone and its files, and the owner has to be able to read back what they set. Local
     * only, like every other setting.
     */
    @ProtoNumber(37) val launchAnswer: String = "",
    /**
     * 关于页「作者的群」那一行的小红点是不是点过了。
     *
     * 存的是"看过"而不是"没看过"：proto3 省略零值，默认值只能是 `false`，而这件事的出厂状态是
     * "有个点等着你去点"——所以字段反过来命名。点过群之后写 `true`，红点就再也不出现。
     */
    @ProtoNumber(38) val qqGroupSeen: Boolean = false,

    /**
     * 安全页顶部那个「本机机型」胶囊是不是点过。
     *
     * 胶囊在没被点过时会轻轻呼吸一下，提示"这里能换手机"；点过一次就写 `true`，之后不再闪。
     * 和 [qqGroupSeen] 同一个道理：存"点过"，因为出厂状态是"还在闪"。
     */
    @ProtoNumber(39) val scopeHintSeen: Boolean = false,
    /**
     * 每个会话没发出去的草稿，存成一段 JSON 数组文本：`[{"id":12,"t":"你好"}]`。
     *
     * 为什么不是一个 map 字段：protobuf 的 map 在 proto3 里不保序，而这里需要"最旧的先丢"——
     * 数组天然有序，写的时候追加到末尾、超过上限从头部裁。
     *
     * 为什么每敲一个字不直接落盘：见 `ChatScreen` 里那个 600ms 防抖，`CantaSettings` 只负责存。
     * 上限 20 个会话（约 40KB 封顶，单条正文截到 2000 字），再多也没有人会回到那么久的草稿。
     */
    @ProtoNumber(40) val chatDrafts: String = "",
    /**
     * 在应用列表里点一个包，是弹小窗（[AppSettingsProto] 的老样子）还是直接进它的详情页。
     *
     * 存的是"弹窗"而不是"进详情页"：proto3 省略零值，默认值只能是 `false`，而这件事的出厂状态
     * 是"直接开详情页"——所以字段反过来命名，`false` 就是出厂行为，老安装读出来正是这个意思，
     * 不用迁移。界面把它读成「点击应用打开详情页」那个开关。
     */
    @ProtoNumber(41) val appTapOpensDialog: Boolean = false,
    /**
     * 被本机拉黑的人，存的是对方身份号。
     *
     * 后端没有拉黑接口（也不想为它编一套 RPC 和迁移），所以拉黑只在这一台手机上生效：消息页
     * 不再列出这些人的私聊，聊天页把输入框关掉。空列表就是谁都没拉黑，也就是出厂状态。
     *
     * 存身份号而不是名字：人随时能改名，号码不变。
     */
    @ProtoNumber(42) val blockedPeers: List<String> = emptyList(),
    /**
     * The release whose automatic install already failed (or was handed to the system installer
     * and never confirmed), spelled the way the update check labels it (`4.3.0` or
     * `4.3.0 (dev 239)`).
     *
     * Without it the start-up check finds the same "newer" build on every launch — the version on
     * the device never changed, because the install did not go through — downloads the APK it
     * already has and shows "正在安装" again, forever, with no success and no failure to see. With
     * it, one automatic attempt per version: the next launches say "有更新，但自动装不上去" and
     * leave the manual install to the About page.
     */
    @ProtoNumber(43) val skippedAutoInstallVersion: String = "",
    /**
     * 自己设的头像：图床上的**直链**（`https://.../file/unicanta/头像/<owner>.jpg`），空 = 没设过
     * （这时界面画首字母圆，见 `ui/component/UserAvatar`）。
     *
     * 存整条网址而不是图床的 id：读头像的那一侧（Compose 里的 Ktor GET）只需要一个能直接下载的
     * 地址，公开免鉴权，多一层"id → 网址"的拼装对谁都没好处。地址里带着身份号，所以它自己就说明了
     * 这张图是谁的——换头像时对象名不变（覆盖式上传），这里的字符串也就不必跟着变。
     */
    @ProtoNumber(44) val avatarUrl: String = "",
    /**
     * 是否真的上传过头像（后端 `canta_users.has_avatar` 带回来的本地缓存）。
     *
     * 与 [avatarUrl] 分开：头像直链清应用数据会丢，但「设没过」是后端的事实，丢了也能读回来。
     * 判断「能不能发言」用的是这一个，不再是「本机有没有存直链」——从没设过头像的人不该被放行。
     */
    @ProtoNumber(66) val hasAvatar: Boolean = false,
    /**
     * 上一次和 GitHub 核对 bloat 列表的本地日期，写成 `YYYY-MM-DD`；空串 = 从没核对过。
     *
     * 存日期而不是时间戳：要的是"每天最多问一次"，不是"隔 24 小时问一次"——上午开过、晚上再开
     * 不该再问；第二天第一次开才问。核对成功（无论有没有新东西）才写这一格，所以离线那次不算用掉
     * 当天的额度，下次启动还会再试。见 `BloatRepository.refresh()`。
     */
    @ProtoNumber(45) val bloatListCheckedDay: String = "",
    /**
     * 关于页最下面那张「最近更新」是不是展开着；出厂是折叠。
     *
     * 记在设置里而不是页面的 `remember`：它是"这个人选择怎么看这一页"，关掉应用再进来应该还是那个样子；
     * 折叠是默认，因为更新说明有一整屏，压在最下面的位置本来就不该一进来就占屏幕。
     *
     * **编号是 53，不是 46**：46 已经被上面的 [showPostsTab] 占了（两个字段同号会让它们在同一个
     * protobuf 槽上互相覆盖）。这一格以前写的就是 46，于是「帖子页那一格开着」被读成「最近更新
     * 展开着」——只影响首屏展开态，所以一直没被发现。
     */
    @ProtoNumber(53) val updateHistoryExpanded: Boolean = false,
    /**
     * 关于页「赞助者（贡献值）」那一块是不是展开着；出厂是折叠。
     *
     * 与 [updateHistoryExpanded] 同一个做法：折叠是默认，展开与否是这个人的选择，记在设置里。
     */
    @ProtoNumber(52) val sponsorsExpanded: Boolean = false,
    /**
     * 上一次拉「分级修正表」的本地日期（`YYYY-MM-DD`）；空串 = 从没拉过。
     *
     * 单独一格、不与 [bloatListCheckedDay] 共用：两者现在都是自然周一次，但来源不同、将来频率也可能
     * 各自变。见 `BloatRepository.refreshCorrections()`。
     */
    @ProtoNumber(48) val correctionsFetchedDay: String = "",
    /**
     * 上次在「选择机型」里挑的那台机器（`型号|版本` 或 `型号|`），留空就是「全部机型」这个默认范围。
     *
     * 为什么必须落盘：手机型号那一格是"这台手机"的属性，用户挑别的机型看方案，是这个**人**的选择。
     * 以前它只是页面里的 `remember`，离开安全规则页（去应用详情再返回）就重置成全部机型，看起来像
     * 「记不住本机机型」。存下来之后，返回还是那一台，点「全部机型」才会清空。
     */
    @ProtoNumber(49) val planScope: String = "",
    /**
     * 消息页上被本人删掉（不显示）的那些行：官方群用群名，其余会话用会话号（十进制）。
     *
     * 为什么官方群也要落盘：那两个群是**注册时就自动加入**的，后端每趟刷新都会把会话行带回来，
     * 只在前端过滤等于"藏一帧"，断网重进又冒出来。名单在本机，就是本人的选择：
     * 删了就一直不显示，直到他长按同一处恢复。
     *
     * 官方群用名字而不是会话号：群号在没有网络、没有刷新过的时候是拿不到的，而那一行是由
     * `OfficialGroups` 的常量画出来的——它本来就只有名字。
     */
    @ProtoNumber(50) val hiddenMessageRows: List<String> = emptyList(),
    /**
     * 自动安装失败过几次，按版本记：`版本标签\r次数`，多个版本用 `\n` 分隔；空串 = 一次都没失败过。
     *
     * 为什么必须落盘：`UpdateCenter` 里那个重试计数器是**进程内**的，App 一退出就归零。而
     * 「装不上」这条路最后一步是把包交给系统安装器并让 Canta 退出——用户再打开 Canta，计数器
     * 又是满的，于是再重试 4 次、再失败、再退出。线上实测同一台机器同一版本下载 41 次、安装
     * 失败 19 次，屏幕上就是「一直在下、一直退出、以为装好了、打开还是旧的」。
     *
     * 存在这里之后，一次启动最多重试一轮，第二轮的额度不会再被刷新；次数用尽就永久停在
     * 「包在本地，去点安装」，直到版本号真的变了。
     */
    @ProtoNumber(51) val installFailureCounts: String = "",
    /**
     * 手动挑的界面语言，BCP-47 标签（`zh-CN`、`en`、`ja-JP`…）；空串 = 跟随系统。
     *
     * 为什么要能自己挑：Compose Resources 取的是手机报的语言，而不少 ROM 的语言列表只有
     * 「简体中文 / English」，系统语言被识别成英文的机器上界面就整页英文。存的是语言标签而不是
     * 序号：清单以后会增减，序号一挪，已经选过的人就被换到别的语言上。
     */
    @ProtoNumber(54) val appLanguage: String = "",
    /**
     * 本机收藏的聊天消息，`[{c,id,s,n,b,t}]` 一段 JSON；空串 = 一条都没收。
     *
     * 只在这台设备上：群里的「收藏」是本人挑出来留着看的几条，后端没有这一列，和帖子收藏
     * （[io.github.samolego.canta.data.community.PostReadStore]）同一个性质。
     *
     * 存的是**收藏那一刻**的正文：原消息后来被撤回、或者被删掉，收藏里那句话仍然在——收藏要的是
     * "我当时留着的那句话"，不是"现在还剩什么"。
     */
    @ProtoNumber(55) val chatSaved: String = "",
    /**
     * 已经确认过的群公告：`{会话号: 公告指纹}` 的一段 JSON；空串 = 一条都没确认过。
     *
     * 为什么需要它：群公告是"看一遍就够了"的东西。确认过还每次进群都在消息上面挂一条横幅，
     * 等于每次都要再关一次；换一条新公告指纹就变，横幅才重新出现。
     */
    @ProtoNumber(56) val noticeSeen: String = "",
    /**
     * 记录页里点一行是打开那个包的详情页（`true`），还是直接做反向操作（`false`，出厂）。
     *
     * 出厂的 `false` 就是这一页原本的行为：点一条卸载记录就把它装回来。开了之后点一下先进详情页，
     * 那里能看这个包现在什么状态、再决定要不要动它——批量删完回头看记录的人要的是这个。
     * 为什么没有反过来命名：proto3 省略零值，默认值只能是 `false`，而这里的出厂状态正是"直接操作"。
     */
    @ProtoNumber(57) val recordTapOpensDetail: Boolean = false,
    /**
     * 旧版「安全页搜索要不要连应用介绍一起认」的开关。**现在不再读取**：出厂关着的那颗按钮
     * 正是"照着介绍里的字搜却搜不到"的来源。现在换成 [searchWithDescriptions]（默认开），
     * 字段留着只为兼容旧存档 —— 删掉字段号会让 protobuf 把后面的编号错位。
     */
    @ProtoNumber(58) val searchDescriptions: Boolean = false,
    /**
     * 安全页的包搜索要不要也认介绍（名单里那段说明 + 规则里的 why）。
     *
     * 默认 **开**：搜索本该找得到东西，"先点开一个开关才搜得到介绍"是上一个版本的病。
     * 换成新的字段号而不复用 [searchDescriptions]，是因为老存档里那个值几乎都是 `false`
     * （以前出厂就是关的，而且任何一次设置写入都会把它落盘），改默认值救不了它们。
     */
    @ProtoNumber(64) val searchWithDescriptions: Boolean = true,
    /**
     * 已经打开过的那一段剪贴板文本：分享码识别只用它去重。
     *
     * 为什么要落盘：剪贴板里的分享码在有人替换它之前一直存在，而"读到的这一份是不是已经处理过"
     * 只要有一样东西跨进程记住就够了。以前这份记忆放在 Compose 的 `remember` 里，进程一重建就
     * 归零，同一个方案会在每次冷启动/被系统回收后再被打开一遍——那正是"它识别无数次"。
     * 存整段文本而不是方案号：同一段文字才算同一次识别，换一段文字（哪怕指向同一个方案）就是
     * 一次新的复制。
     */
    @ProtoNumber(60) val consumedShareCode: String = "",
    /**
     * 「显示机型与照片」这个开关的默认值是否已经按"关"应用过一次。
     *
     * 出厂值本来就是关的，但升级上来的机器里可能是开着的（早期版本默认开过），所以升级后的
     * 第一次启动要把它关一次。标记位保证只写一次：之后用户在设置里自己打开，就一直是打开的，
     * 不会被下一次启动改回去。
     */
    @ProtoNumber(61) val devicePhotoDefaultedOff: Boolean = false,
    /**
     * 点赞时要不要响一声。出厂关：手指点一下本来就是无声的动作，突然出声是打扰，
     * 尤其在地铁上或开会时——所以这个开关默认必须是不响，想听的人自己去主题页打开。
     *
     * 只管「点赞」这一种声音：方案、帖子、评论四处点赞按钮都读它（见 `LikeSoundGate`）。
     * 存的是"开关"而不是音量：这里没有一个可以调的音量，是一声固定轻度的提示。
     */
    @ProtoNumber(62) val likeSound: Boolean = false,
    /**
     * 应用列表里要不要每一行标出「可卸 / 可停」这两枚标记。**出厂关**。
     *
     * 关着的理由：这两枚是诊断信息，不是每个人每次都要读的东西——一屏十一行、每行两枚彩块，
     * 第一次装的人会以为那是什么状态告警。想知道"这个包在这台机器上动不动得了"的人，在菜单里
     * 打开一次就够，那个选择留在这台手机上。
     */
    @ProtoNumber(63) val showCapabilityBadges: Boolean = false,
    /**
     * 「已停用」那一页的说明弹窗看过没有。出厂没看过（`false`）：第一次切到那一格弹一次，
     * 点掉之后永久不弹——那一格里的应用多半是厂家出厂预设停用的，不是用户自己的决定，
     * 见 `DisabledTabNoticeDialog`。
     */
    @ProtoNumber(65) val disabledTabNoticeSeen: Boolean = false,
    /**
     * 深色模式是不是用纯黑底（`#000000`），照 FlClash 主题页的「纯黑模式」。出厂关：
     * 关着时深色是 FlClash 自己那套带一点蓝的深灰，OLED 屏上用纯黑更省电，但卡片和页面之间
     * 那点层次会一起消失，所以要自己选。
     */
    @ProtoNumber(67) val pureBlackMode: Boolean = false,
    /**
     * 底栏是不是「停靠」形态。存的是"停靠"，所以 `false`（出厂）就是现在这种悬浮胶囊。
     */
    @ProtoNumber(68) val dockedNavigationBar: Boolean = false,
    /**
     * 切换底栏各页时的动画：0 淡入淡出（出厂，本仓原来就是这样），1 横向滑动。
     * 只作用于底栏那几页之间的切换；二级页的动画由 [backAnimation] 单独决定。
     */
    @ProtoNumber(69) val tabAnimation: Int = 0,
    /**
     * 二级页（详情、设置里点进去的页）进/退的动画：0 淡入淡出（出厂），1 横向滑动，2 卡片式返回，3 关闭。
     * 与 [tabAnimation] 分开：一个管底栏之间，一个管详情页。
     */
    @ProtoNumber(90) val backAnimation: Int = 0,
    /** Settings page bottom-bar destination order, stored as destination keys separated by commas. */
    @ProtoNumber(91) val bottomBarOrder: String = "",
    /** 底栏液态玻璃：0 默认实色，1 关闭，2/3 标准，4 极致。 */
    @ProtoNumber(70) val liquidGlass: Int = 0,
    /**
     * 界面字体：空串跟系统，其余是 Compose 自带的通用族（`serif` / `monospace` / `cursive`）。
     * 存族名而不是序号：以后加字体，序号一挪，已经选过的人会被换到别的字体上。
     */
    @ProtoNumber(71) val fontFamily: String = "",
    /**
     * 界面字号百分比（85–130）。100 是系统那一档。只在「自定义」打开时生效，
     * 否则跟随系统的无障碍字号设置（那一份由 `LocalDensity.fontScale` 给）。
     */
    @ProtoNumber(72) val textScalePercent: Int = 100,
    /**
     * 字号是不是用 [textScalePercent] 这一档，而不是跟随系统的无障碍字号。出厂关（跟随系统），
     * 这样本来就调大过系统字号的人不会被这一页重新压回 100%。
     */
    @ProtoNumber(73) val customTextScale: Boolean = false,
    /**
     * 色彩风格：0 鲜艳（出厂），1 柔和，2 内容，3 单色。见 `FlColorStyle`。
     *
     * 与 [themeAccent] 正交：那一格选色相，这一格决定同一支色相有多艳、主色落在哪个亮度带。
     */
    @ProtoNumber(74) val colorStyle: Int = 0,
    /**
     * 自己调的那一支主题色（ARGB），0 = 没调过。
     *
     * 与 [themeAccent] 分开存：色板选的是十二支预设之一（存进 [themeAccent]），这一格存的是
     * 取色器确认下来的那支。切回预设时这一格保留，下次点色板最后一格「自定义」还能回到它。
     */
    @ProtoNumber(75) val customAccent: Int = 0,
    /**
     * 主题色跟随系统（Android 12+ 的动态取色）。开着时 [themeAccent] / [customAccent] 都不参与，
     * 读不到系统色就退回 FlClash 的默认蓝。
     */
    @ProtoNumber(76) val followSystemAccent: Boolean = false,
    /**
     * 本机记下的封号档案（JSON，见 `util/BanRecord.kt`），空串 = 没被封过。
     *
     * 落盘的理由：封号是**离线也要生效**的——被禁的那台机器断网重装、换个网络进来，服务端那一层
     * 拦得住新写入，但"打不开"这件事只能靠本机记着：启动时拿本机的 token / 设备指纹跟这份档案
     * 对一下，命中就直接停在封禁页，一个请求都不必发。
     */
    @ProtoNumber(77) val banRecord: String = "",
    /**
     * 底栏自己的不透明度（20–100 的百分比）。**0 = 跟「液态玻璃」那一档走**（出厂）。
     *
     * 为什么要单独一格：玻璃三档只给了三个固定值，而「停靠」与「悬浮」两种形态对透明度的
     * 感受完全不同——悬浮胶囊飘在内容上，太透看不清图标；停靠贴着底边一条，透一点反而更轻。
     * 所以在三档之上再给一根连续可调的杆；调过的值只在这台手机上生效。
     */
    @ProtoNumber(78) val navBarOpacity: Int = 0,
    /** 悬浮底栏按住或拖动时是否显示只透出图标和文字的玻璃镜片。 */
    @ProtoNumber(88) val lensSeeThrough: Boolean = true,
    /**
     * 锁屏后自动冻结「Google 服务」那一组。出厂关。
     *
     * 开着时 `GoogleAutoFreezeService` 以前台服务挂着，收到 `ACTION_SCREEN_OFF` 就把
     * `googleServiceApps` 整组 suspend；只冻不自动解冻（与 Hail 一致），恢复走快捷开关或冻结池。
     * 只碰 Google 组：别的被冻结的包不在它的范围里。
     */
    @ProtoNumber(79) val autoFreezeGoogle: Boolean = false,
    /**
     * 「已停用」那一页要不要也列出**系统自动停用**的包（厂家出厂就关掉的预装）。**出厂关**。
     *
     * 那一页默认只收自己动手停的（`AppInfo.isDisabledByUser`，含被暂停的）：系统停用的包
     * 没人在这里做过决定，混进来会让人以为"我停过这么多"，也会把本来要做的恢复操作掩在一堆
     * 与自己无关的条目里。但确实有人要核对完整清单（"这个包到底是停用的还是卸掉的"），
     * 所以给一个开关（开关在设置页），而不是替所有人定死。
     *
     * 只管**这一页**的范围：不改「已安装」那一格（ROM 出厂关掉的预装本来就摆在那里），
     * 也不改冻结池。
     */
    @ProtoNumber(80) val showDisabledApps: Boolean = false,
    /**
     * 冻结池成员：逗号分隔的包名。
     *
     * 池子放的是**用户自己选来管理的那一批应用**，不是"系统里当前 suspend 的"——那是结果，不是
     * 名单。有了这份名单，池子里才能双向切换（点一下冻结、再点一下解冻），也才能把没冻着的应用
     * 先摆进来备用。跟 Hail 的 checkedList 是同一个东西。
     */
    @ProtoNumber(81) val poolPackages: String = "",
    /**
     * 冻结池的标签分组：JSON 数组 `[{"name":"常用","packages":["com.x"]}]`，见 `data/app/PoolTags.kt`。
     *
     * 一个包可以同时属于多个标签；标签只影响「在池子里怎么分组看」，不改变它冻没冻。
     */
    @ProtoNumber(82) val poolTags: String = "",
    /**
     * 白名单：逗号分隔的包名。冻「全部」时跳过这些包——有人要留几个常用的不冻。
     */
    @ProtoNumber(83) val poolWhitelist: String = "",
    /**
     * 置顶：逗号分隔的包名。首页网格里这些包排在最前面（照 Hail 的「置顶」）。
     */
    @ProtoNumber(84) val poolPinned: String = "",
    /**
     * 应用列表「仅显示系统应用」勾选；出厂 true（与原版 Canta 一致）。上次退出时的值落在这里。
     */
    @ProtoNumber(85) val onlySystem: Boolean = true,
    /**
     * 应用列表「仅显示用户应用」勾选；出厂 false。与 [onlySystem] 互斥。
     */
    @ProtoNumber(86) val onlyUser: Boolean = false,
    /**
     * 应用列表当前分类筛选的存储键：空串 = 全部，`unclassified` = 未分类，其余为
     * [io.github.samolego.canta.data.app.AppBadgeInfo.name]（如 `RECOMMENDED`）。
     * 出厂空串。
     */
    @ProtoNumber(87) val selectedFilter: String = "",
    /**
     * 「有更新待装」的红点要不要亮着：检测到新版本写 true，检测到已是最新写 false。
     *
     * 落盘而不是进程内 `remember`——冷启动后一次失败的检测不该把红点抹掉，「不更新到最新
     * 版就不取消」靠的就是它跨进程还在；只有真正更新成功（下次检测发现版本已最新）才清掉。
     * 见 `ui/CantaApp.kt` 里 [io.github.samolego.canta.ui.CantaApp] 的 updateAvailable 那一段。
     */
    @ProtoNumber(88) val updateDotVisible: Boolean = false,
    /**
     * 历史字段：Supabase 配额提示「今天不再显示」的日期（本地 `YYYY-MM-DD`）。
     *
     * 提示已随 Supabase 回落一起移除，客户端不再读写这一格；保留字段编号，避免旧数据串到别的字段。
     */
    @ProtoNumber(89) val quotaNoticeHiddenDay: String = "",
    /** Motion-driven balls in the settings Dock are opt-in; existing and new installs stay still. */
    @ProtoNumber(92) val dockBallMotionEnabled: Boolean = false,
    /** Whether the first-run spotlight tour on the app list has been finished or skipped. */
    @ProtoNumber(94) val mainGuideSeen: Boolean = false,
    /** Whether the first-run spotlight tour on the plans page has been finished or skipped. */
    @ProtoNumber(95) val planGuideSeen: Boolean = false,
    /** Whether the optional language-learning entry is visible; off for new and legacy installs. */
    @ProtoNumber(96) val learningModeEnabled: Boolean = false,
    /** Whether the privacy entry is shown in the app's entry points; off by default. */
    @ProtoNumber(97) val privacyEntryEnabled: Boolean = false,
    /** Launch unlock mode: empty keeps the legacy birthday gate, pattern/password/biometric are opt-in. */
    @ProtoNumber(98) val launchUnlockMode: String = "",
    /** Nine-grid unlock pattern, encoded as a unique sequence of cells 1..9. */
    @ProtoNumber(99) val launchPattern: String = "",
    /** Salted PBKDF2 verifier for the launch password; never the clear-text password. */
    @ProtoNumber(100) val launchPasswordVerifier: String = "",
    /** Hidden learning-entry label; empty falls back to the product name. */
    @ProtoNumber(101) val hiddenEntryText: String = "",
    /** Number of consecutive taps needed to reveal the hidden learning entry, clamped to 1..20. */
    @ProtoNumber(102) val hiddenEntryTapCount: Int = 5,
    /** Seconds before learning privacy relocks; accepted values are 0, 30, 60, and 300. */
    @ProtoNumber(103) val learningRelockDelaySeconds: Int = 0,
    /** Require the local airport password before opening the airport page; off by default. */
    @ProtoNumber(104) val airportAuthEnabled: Boolean = false,
    /** One-time migration marker for the airport authentication default. */
    @ProtoNumber(105) val airportAuthDefaultedOff: Boolean = false,
    /** Salted PBKDF2 verifier for the local airport password; never the clear-text password. */
    @ProtoNumber(106) val airportAuthPasswordVerifier: String = "",
    /** Chosen airport authentication method: biometric (fingerprint/pattern/device credential) or password. */
    @ProtoNumber(107) val airportAuthMethod: String = "",
    /**
     * Highest pending comment-report id the user has already opened in the comment jury.
     * A new report with a larger id lights the red dot again until that case is opened.
     */
    @ProtoNumber(108) val commentJurySeenReportId: Long = 0,
    /** 这台安装是否已回答 / 跳过一次性来源调研。 */
    @ProtoNumber(109) val discoverySurveySeen: Boolean = false,
    /** 离线时待补传的匿名来源；空串表示没有待补传记录。 */
    @ProtoNumber(110) val discoverySurveyPendingSource: String = "",
    /** 离线时待补传的可选来源链接，只对抖音 / 其他保留。 */
    @ProtoNumber(111) val discoverySurveyPendingLink: String = "",
    /** 匿名问卷提交的固定随机幂等 ID，避免离线重试重复计数。 */
    @ProtoNumber(112) val discoverySurveyPendingId: String = "",
    /** Show only tools belonging to this phone's vendor; off by default. */
    @ProtoNumber(113) val filterTweaksToDevice: Boolean = false,
    /** Last successfully fetched entry setting; an installation starts in the normal open mode. */
    @ProtoNumber(114) val researchEntryRestricted: Boolean = false,
    /** Account whose approval was last confirmed online; never grants invitation write privileges. */
    @ProtoNumber(115) val researchApprovedOwner: String = "",
)

/**
 * A system-package uninstall awaiting its "did the phone reboot fine" report.
 * [cohortWeek] is the ISO date of that week's Monday; [batchBucket] is
 * "1", "2-10" or "11+".
 */
@Serializable
data class PendingUninstallProto(
    @ProtoNumber(1) val pkg: String = "",
    @ProtoNumber(2) val bootId: String = "",
    @ProtoNumber(3) val cohortWeek: String = "",
    @ProtoNumber(4) val batchBucket: String = "",
    @ProtoNumber(5) val uninstalledAt: Long = 0,
    /** Device context at uninstall time; blank in entries from before it was recorded. */
    @ProtoNumber(6) val brand: String = "",
    @ProtoNumber(7) val rom: String = "",
    @ProtoNumber(8) val romVersion: Int = 0,
    @ProtoNumber(9) val sdk: Int = 0,
    /** Whether `survived_reboot` was already reported; the entry then waits for a possible reinstall. */
    @ProtoNumber(10) val survived: Boolean = false,
    /** `Build.FINGERPRINT` at uninstall time; stored locally only, never sent. Blank if unknown. */
    @ProtoNumber(11) val buildFingerprint: String = "",
    /** Which device the uninstall happened on (see `CantaHandler.deviceKey`); stored locally only, never sent. Blank if unknown. */
    @ProtoNumber(12) val deviceKey: String = "",
    /** True when first observed by the safety page after predating Canta's uninstall tracking. */
    @ProtoNumber(13) val baseline: Boolean = false,
)

/**
 * Whether the pending packages were uninstalled right when the device finished booting; stored
 * locally by the boot receiver until the post-boot check delivers its reports. Never sent.
 */
@Serializable
data class BootSnapshotProto(
    @ProtoNumber(1) val bootId: String = "",
    @ProtoNumber(2) val buildFingerprint: String = "",
    @ProtoNumber(3) val uninstalled: List<String> = emptyList(),
    @ProtoNumber(4) val installed: List<String> = emptyList(),
)

@Serializable
data class CantaPresetProto(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val description: String = "",
    @ProtoNumber(3) val createdDate: Long = 0,
    @ProtoNumber(4) val apps: List<String> = emptyList(),
    @ProtoNumber(5) val version: String = "",
    @ProtoNumber(6) val uuid: String = "",
)

@Serializable
data class PresetsListProto(
    @ProtoNumber(1) val presets: List<CantaPresetProto> = emptyList(),
)
