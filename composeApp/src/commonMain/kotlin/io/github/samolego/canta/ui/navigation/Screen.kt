package io.github.samolego.canta.ui.navigation

/**
 * 路由参数名：独立详情页 `posts/detail/{postId}` 里那一段。
 *
 * 放顶层而不是塞进 `Screen` 的 companion：`Screen` 是 sealed class、没有 companion，
 * 为这一个字符串新开一个 companion 不值得。读路由参数的地方
 * （`CantaApp` 的 `composable(...)`）直接 `backStackEntry.arguments?.getString(ARG_POST_ID)`。
 */
const val ARG_POST_ID = "postId"

sealed class Screen(val route: String) {
    data object Main : Screen("main")
    data object Logs : Screen("logs")

    /**
     * 冻结池：和 Hail 的首页一样——一页图标网格，点一下启动应用（冻着的先解冻再启动），
     * 长按弹菜单（冻结/解冻、标签、白名单、延迟冻结、从池子移除），顶部按标签分页。
     *
     * 池子收的是用户自己选进来的应用（`AppSettingsProto.poolPackages`），不是"系统里当前冻结的"
     * 那一批；后者只是池子里的状态。它是应用页右上角菜单和「我的」页进的二级页，**不占底栏**。
     * 设备上冻着但不在池子里的包也一并显示在这里（图标压暗），不再单独开「其他冻结」页。
     */
    data object FrozenPool : Screen("frozen-pool")

    /**
     * 新设置页：外观、通用开关、权限、底栏槽位、启动密码与高级项，布局照关于页的卡片流。
     *
     * 从 [Mine] 进；底栏不再直接进这里。
     */
    data object Settings : Screen("settings")

    /**
     * 电池健康：选小米 bugreport 压缩包解析电池容量 / 循环次数 / 健康度，结果上传到服务器，
     * 页面下面列自己的历史记录。从 [Mine] 进，不占底栏。
     */
    data object BatteryHealth : Screen("battery-health")

    /**
     * "我的"：这个安装自己的身份，以及只有它自己知道的那些东西（评论、方案）。
     *
     * 底栏那个齿轮进的是这一页 —— 用户说的"把设置改为我的"改的就是这个入口。
     */
    data object Mine : Screen("mine")

    /**
     * 个人主页：自己的名字、头像和身份号，从 [Mine] 上那张身份卡点进来。
     *
     * 单独一页是因为"换头像"要走相册、压缩、上传图床三步，每一步都可能失败并要求一句人话；
     * [Mine] 是入口清单，不适合放这套流程。
     */
    data object Profile : Screen("profile")

    /** The app's own page: version, the switches that shape how it behaves, and where it lives. */
    data object About : Screen("about")
    data object BugFeedback : Screen("bug-feedback")

    /** 172 号卡：店铺商品、推广链接与官方代理商品接口；从 [About] 的「贡献者」下面进入。 */
    data object Haoka : Screen("haoka")
    data object HaokaUpdates : Screen("haoka_updates")

    /**
     * 遥测组件指南：各厂商预置的运营商 / 行为采集组件、它们要的权限，以及三条通道
     * （Shizuku / Dhizuku / Root）下的卸载结论。
     *
     * 从 [About] 进。单独一页而不是关于页上的一段：内容是按厂商分组的几十行，
     * 塞进关于页会把那一页的卡片流打断，而且这块是"查资料"用的，不是每次进关于页都要看的。
     */
    data object TelemetryGuide : Screen("telemetry-guide")

    /**
     * 卸载记录：一份份「方案」——本机的卸载记录算一份，导入进来的每一份各算一份。
     *
     * 可以导出、导入、点开看包含哪些包、整份装回来。从 [Settings] 那一页进，不占底栏。
     */
    data object DeletionList : Screen("deletion-list")
    data object Rules : Screen("rules")

    data object Tweaks : Screen("tweaks")
    /** Root-only management of launcher entries, linked from the ROM tools page. */
    data object LauncherApps : Screen("launcher-apps")
    /** 调试开关：直切 USB / 无线调试，按应用自动关（照 debugger-kit 搬过来）。由工具页入口打开。 */
    data object DebugSwitch : Screen("debug-switch")
    /** SIM 国家码与运营商覆盖页，由工具页入口打开。 */
    data object SimCountry : Screen("sim-country")
    /** 整机分区（字库）备份：root 下读取 by-name，备份到公共存储并生成恢复脚本。 */
    data object PartitionBackup : Screen("partition-backup")

    /** 紫罗兰工具箱（从 violet_Box 迁移）：SELinux、传感器防护、ID/机型伪装、分区与模块。 */
    data object VioletTools : Screen("violet-tools")
    data object VioletSelinux : Screen("violet/selinux")
    data object VioletAndroidId : Screen("violet/android-id")
    data object VioletDeviceSpoof : Screen("violet/device-spoof")
    data object VioletSensorGuard : Screen("violet/sensor-guard")
    data object VioletPartitionManager : Screen("violet/partitions")
    data object VioletModuleManager : Screen("violet/modules")

    /**
     * 音频白名单：HyperOS / MIUI 按应用切低频、压音量的那一套。
     *
     * 拆成两个入口（见 [Tweaks] 小米分组里的两个按钮）：
     * - `scene`（K100 Pro Max，非 root）：写 `persist.sys.scene.partition.level = -1`，引擎整张名单跳过；
     * - `lowpower`（K90 Pro Max，root）：改 `/odm` 的低功耗清单（volume 与 power_save 都归 1.0），生成模块覆盖。
     *
     * `{mode}` 是路径参数：`audio/scene` 或 `audio/lowpower`；老入口不带参数时走 `auto`（自动分流）。
     */
    data object Audio : Screen("audio/{mode}") {
        /** 带参数的路由：`audio/scene`、`audio/lowpower`。 */
        fun routeFor(mode: String) = "audio/$mode"
    }

    /**
     * Everything this install wrote and everything other people wrote back: the comments it left
     * on plans and app pages, and the replies under them. Each row opens the page it lives on.
     */
    data object MyComments : Screen("my-comments")

    /**
     * 收藏：两栏——「方案」与「帖子」，都只在本机（`PlanSavedStore` / `PostReadStore`）。
     *
     * 单独一页而不是挂在「我的」下面：收藏是"我留着的东西"，数量会长，和设置项不是一类；
     * 从 [Mine] 进，与「我的方案」「我的评论」并列。
     */
    data object Favorites : Screen("favorites")

    /**
     * 称号页：全部称号、获得条件，以及这个身份的进度。
     *
     * 带 `{owner}`：从「我的」进来看自己，从某人主页点称号进来看他。空身份用 `-` 占位
     * （路由参数不能是空段），页面把它当空串处理，只画介绍。
     */
    data object Titles : Screen("titles/{owner}") {
        fun routeFor(owner: String): String = "titles/${owner.ifBlank { "-" }}"
    }

    /** Open-source apps worth installing; the cards only link out to their project pages. */
    data object Recommendations : Screen("recommend")

    /** 澎湃 OS 版本公告与设备/代号目录，数据由 Cloudflare D1 定期同步。 */
    data object HyperOSCatalog : Screen("hyperos-catalog")

    /**
     * 一个推荐条目的整页：图标、作者、许可证、介绍、这台手机还装着的那些被替换的包，以及下面
     * 那条能回话的评论线程。
     *
     * 为什么是整页而不是 [Recommendations] 上的弹窗：评论要读、要回、要滚，弹窗高度有限、外面
     * 还压着一层遮罩，回一句要跟滚动条抢；[PlanDetail] 和 [AppDetail] 那种页面才是"可以交流的"
     * 样子。
     *
     * 路径里放「来源 + id」，而不是把项目地址塞进来：地址里带 `/`（`https://github.com/x/y`），
     * 当作一段路径参数取出来只剩前半截，评论就挂到别的 target 上了。`source` 只有
     * `app`（内置目录条目的字符串 id）和 `suggestion`（社区条目的数字 id）两个值——两边的 id
     * 可能撞名（一个是 `cyime`，一个是 `7`），所以来源必须一起带。
     */
    data object RecommendDetail : Screen("recommend/{source}/{key}?download={download}") {
        /** 具体路由：`recommend/app/cyime`、`recommend/suggestion/7`。 */
        fun routeFor(source: String, key: String, download: Boolean = false) =
            "recommend/$source/$key?download=$download"
    }

    /**
     * 一份**分享方案**的整页：清单（哪个软件、图标）、分享者与机型、推荐。
     *
     * 与机场那一页同一个规矩：列表只负责"有哪几份"，点进去才是这份的全部内容与投票——
     * 一张卡上塞不下一百多个软件，而列表上每行都摆一排按钮又没人看得懂点哪个。
     */
    data object SharedPlan : Screen("share/{planId}") {
        /** 具体路由：`share/12`。 */
        fun routeFor(id: Long) = "share/$id"
    }
    data object SharedPlanCreate : Screen("share/new")
    data object SharedPlanEdit : Screen("share/{planId}/edit") {
        fun routeFor(id: Long) = "share/$id/edit"
    }

    /**
     * 一条推荐评论：打开那个条目，并停在写它的那一行上（「我的评论 / 最近评论」点进来）。
     *
     * 只收社区条目（`suggestion`）：评论的落点由后端给的 `ref` 决定，那是 `recommend_suggestions.id`，
     * 内置目录条目（`app` 来源）没有这种 id，也没有可回的评论线程——那种评论不属于这一条路由。
     */
    data object RecommendComment : Screen("recommend/suggestion/{suggestionId}/comment/{commentId}") {
        fun routeFor(suggestionId: Long, commentId: Long) =
            "recommend/suggestion/$suggestionId/comment/$commentId"
    }

    /**
     * 一条机场的整页：名字、类型、六格参数、投票、打分、订阅链接，以及下面的评论区。
     *
     * 与 [RecommendDetail] 同一个理由：机场详情原来也是弹窗，评论塞在最下面一截，读长一点的
     * 线路吐槽就得跟弹窗自己的滚动抢。
     */
    data object AirportDetail : Screen("airport/{airportId}") {
        /** 具体路由：`airport/7`，配对 `airportId` 那个参数。 */
        fun routeFor(id: Long) = "airport/$id"
    }

    /** 一条机场评论：打开那条机场，并停在写它的那一行上。 */
    data object AirportComment : Screen("airport/{airportId}/comment/{commentId}") {
        fun routeFor(airportId: Long, commentId: Long) = "airport/$airportId/comment/$commentId"
    }

    data object ResearchApplication : Screen("research-application")
    data object ResearchInvitation : Screen("research-invitation")

    /**
     * 「科研资料」独立页：推荐 / 投票 / 众筹三格（见 [io.github.samolego.canta.ui.screen.AirportHubScreen]）。
     *
     * 从 [Settings] 那一行点进来，**不占底栏**（以前它是底栏槽位里点亮才出现的一格）。以前机场两格
     * 挤在 [Recommendations] 的分段控件上，后来又加了众筹——三格机场加两格应用，一条分段控件上
     * 就是四个系统，所以整块搬到这里。
     *
     * 路径不带参数：三格是同一页的三段，详情各有自己的路由（[AirportDetail]）。
     */
    data object Airports : Screen("airports")

    /**
     * 社区帖子：一页自己的讨论区——发帖、看帖、回帖、点赞，带本地草稿。
     *
     * 从推荐页右上角的「帖子」进。不挂在推荐页的顶部分段里：那是一张要滚很久的列表，
     * 还要自己带一个编辑器，塞进推荐页会让那一页同时是目录、投票、机场和论坛。
     */
    data object Posts : Screen("posts")

    /**
     * 写新话题：从 [Posts] 里单独开出来的一页，**不挂底栏**。
     *
     * 以前编辑器是 [Posts] 内部的一个 pane —— 点「发帖」后整页在原地换成编辑态，
     * 底栏还在下面。写东西的时候底栏那一排图标既没用又占地方，手指还容易误触走掉；
     * 所以改成一条独立路由，离开时 [Posts] 的列表就留在它自己的返回栈里。
     *
     * 草稿仍然只在 [Posts] 那一份（`deps.postDrafts`），这里不另存。
     */
    data object PostEditor : Screen("posts/new?draftId={draftId}") {
        fun routeFor(draftId: String = ""): String = "posts/new?draftId=$draftId"
    }
    /** 草稿列表：选择后通过 `PostEditor.routeFor(draftId)` 恢复本地草稿。 */
    data object PostDrafts : Screen("posts/drafts")

    /**
     * 读一条帖子：从 [Posts] 里单独开出来的一页，**不挂底栏**。
     *
     * 以前详情是 [Posts] 内部的一个 pane —— 点开一条帖子后整页在原地换成详情，底栏还在下面。
     * 但底栏那几格是"应用 / 规则 / 调整 / 推荐 / 帖子 / 消息 / 我的"，**没有一格与"正在读的
     * 这条帖子"有关**：读帖时它们既没用又容易被误触走掉。
     *
     * 这也是 fluxdo 的做法：`TopicDetailPage` 全部是 `Navigator.push(MaterialPageRoute(...))`
     * 打开的全屏页（见 `mini_app_detail_page.dart:292`、`bookmarks_page.dart:225` 等十几处），
     * 它自己的 `Scaffold` 没有 `bottomNavigationBar`；底栏只在主框架
     * `adaptive_scaffold.dart:230` 上出现。
     *
     * 带 `{postId}`：这一页要先知道读哪一条。详情、回帖、点赞、引用、跳楼全还是
     * [io.github.samolego.canta.ui.screen.PostsScreen] 那一份实现，这里只决定"起步停在哪一格"。
     */
    data object PostDetail : Screen("posts/detail/{$ARG_POST_ID}") {
        /** 带参数的实例化路由：`posts/detail/123`。 */
        fun of(postId: Long): String = "posts/detail/$postId"
    }

    /**
     * 开源周榜：帖子页顶上那张卡片的详情——整期海报 + 这一周的十条榜单。
     *
     * 从 [Posts] 列表顶部的卡片进（不占底栏）。数据写死在
     * `io.github.samolego.canta.ui.screen.WeeklyRankScreen.kt` 里的 `weeklyRankWeek47`：
     * 一期周榜是一份快照，不是后端能实时算出来的东西，所以这一页不联网，也不用等。
     */
    data object WeeklyRank : Screen("weekly-rank")

    /**
     * 商城：积分怎么来、怎么花。每天领分、积分商城（谁都能挂）、兑换中心（CDK 码池）。
     *
     * 它与机场分开：机场那一页只管投票榜单，钱和兑换都在这。
     */
    data object Store : Screen("store")

    /**
     * 评论判官：被举报评论的待评审队列与已处理记录。
     *
     * 从被举报评论上的「举报评审中」标记进入，也可从「我的」页的「评论判官」入口进入。
     */
    data object CommentJury : Screen("comment-jury")

    /**
     * The messages page: what other people did around this install, the chats it is in, and the
     * way into both.
     *
     * It is a bar page of its own rather than a tab of [MyComments]: news about other people is
     * something a reader checks while doing nothing else, and it was buried behind the page about
     * this install's own writing.
     */
    data object Messages : Screen("messages")

    /**
     * The four kinds of news in full: replies, comments under my plans, hearts, and endorsements,
     * with the list of who started following this install beside them.
     */
    data object Interactions : Screen("interactions")

    /**
     * One conversation — a direct message or a group — in full.
     *
     * The id is a path argument, so [routeFor] is the only place that builds the URL.
     */
    data object Chat : Screen("chat/{conversationId}") {
        /** Concrete route for conversation [id]; pairs with the `conversationId` argument. */
        fun routeFor(id: Long) = "chat/$id"
    }

    /**
     * 同一个聊天页，但**开门那一刻就知道这是群**。
     *
     * 为什么需要另一条路由：聊天页写进返回栈之后，形参 `isGroup` 就定死了——它自己那一趟
     * `conversation_detail` 回来只更新内部的 `grouped`，不会回头改形参。而从消息页进来时，路由
     * 只带会话号，群身份要靠聊天页再去问一次 `conversations_for`，问回来之前一律当私聊：群里
     * 别人的消息一条头像都没有，顶栏还写着「私聊」（截图里就是这个）。
     *
     * 消息页手上本来就有这一行（`Conversation.isGroup`），所以给它一个能把这个结论带进来的入口：
     * 结论在**进页那一刻**就定下，不必等第二个请求。老路由 `chat/{id}` 保留给别的入口
     * （搜索结果之外没有别的地方带得出结论），它只是少了这一份提前量。
     */
    data object ChatGroup : Screen("chat-group/{conversationId}") {
        /** 群聊的具体路由：`group` 那一段就是「这是群」这个结论。 */
        fun routeFor(id: Long) = "chat-group/$id"
    }

    /** 发起群聊：挑人、起名、建一个群。不是 `group/…` 底下的一段，免得和上面的群资料抢路由。 */
    data object CreateGroup : Screen("group-new")

    /**
     * 一个群的资料：成员、改名、加人、退群。
     *
     * The id is a path argument, so [routeFor] is the only place that builds the URL.
     */
    data object GroupInfo : Screen("group/{conversationId}") {
        /** Concrete route for conversation [id]. */
        fun routeFor(id: Long) = "group/$id"
    }

    /** 群主从群设置或聊天顶栏打开的成员列表。 */
    data object GroupMembers : Screen("group-members/{conversationId}") {
        fun routeFor(id: Long) = "group-members/$id"
    }

    /** 这个身份折叠起来的那些群，从消息页「折叠的群聊」进去；没折叠的群留在消息页主列表里。 */
    data object Groups : Screen("groups")

    /**
     * 某人的关注与粉丝两个列表，两段路径参数分别是人和要打开的那一栏。
     *
     * 一栏一份路由而不是 query：`followers` / `following` 是两种列表，读 URL 就该知道是哪一种。
     */
    data object FollowList : Screen("follow/{owner}/{tab}") {
        /** Concrete route for person [owner], on the followers or the following list. */
        fun routeFor(owner: String, followers: Boolean) =
            "follow/$owner/${if (followers) "followers" else "following"}"
    }

    /**
     * How the app looks: the accent picked from the twelve, and which dark mode to draw it in.
     *
     * A page of its own rather than a card in the settings, the way the reference app does it:
     * the swatches want the whole width, and the choice is one a user comes back to.
     */
    data object Theme : Screen("theme")

    data object Onboarding : Screen("onboarding")

    /**
     * One community plan in full: its packages and comments.
     *
     * The id is a path argument, so [routeFor] is the only place that builds the URL and the
     * `planId` segment is what [route] declares.
     */
    data object PlanDetail : Screen("plan/{planId}") {
        /** Concrete route for plan [id]; pairs with the `planId` argument of [route]. */
        fun routeFor(id: Long) = "plan/$id"
    }

    /**
     * One app's own page: what it is, whether it can be removed, and its reviews.
     *
     * The package name is a path argument, so [routeForApp] is the only place that builds
     * the URL and the `package` segment is what [route] declares.
     */
    data object AppDetail : Screen("app/{package}") {
        /** Concrete route for [packageName]; pairs with the `package` argument of [route]. */
        fun routeForApp(packageName: String) = "app/$packageName"
    }

    /**
     * One app's page, opened on one comment: what a mention in the inbox leads to.
     *
     * A separate route rather than an argument on [AppDetail], because a package name is a path
     * segment with dots in it and an optional query on top of that is a URL a reader cannot read.
     */
    data object AppComment : Screen("app/{package}/comment/{commentId}") {
        fun routeFor(packageName: String, commentId: Long) = "app/$packageName/comment/$commentId"
    }

    /**
     * One plan's page, opened on one comment: the other half of what a mention leads to.
     */
    data object PlanComment : Screen("plan/{planId}/comment/{commentId}") {
        fun routeFor(planId: Long, commentId: Long) = "plan/$planId/comment/$commentId"
    }

    /**
     * One uploader and everything they put up: the answer to "should I trust their other plans too",
     * which is what a reader wonders after one of them worked.
     *
     * The owner is an identity number, a path argument like every other page's key.
     */
    data object Uploader : Screen("user/{owner}") {
        fun routeFor(owner: String) = "user/$owner"
    }

    /**
     * 某人同步到云端的卸载记录：主页上那个「卸载记录」入口点进来的独立页，样式照应用列表。
     */
    data object DeletionRecord : Screen("user/{owner}/deletion") {
        fun routeFor(owner: String) = "user/$owner/deletion"
    }

    /**
     * The corrected descriptions of one app: what people proposed, how the votes stand, and the two
     * numbers a rewrite has to reach before the page shows it instead of the published line.
     *
     * The package is a path argument again, so [routeForApp] is the only place that builds the URL.
     */
    data object DescriptionFix : Screen("app/{package}/fixes") {
        /** Concrete route for [packageName]'s corrections. */
        fun routeForApp(packageName: String) = "app/$packageName/fixes"
    }

    /**
     * 「这个包该被标成什么级别」：提案、投票，票够之后由工作流合并进名单仓库。
     *
     * 与 [DescriptionFix] 分开一条路由：两件事的对象不同（一个改说明、一个改徽标），
     * 门槛不同，生效方式也不同（说明直接下发、级别要等工作流），合在一页只会让人分不清
     * "投完了到底什么时候生效"。
     */
    data object LevelFix : Screen("app/{package}/level") {
        /** Concrete route for [packageName]'s level corrections. */
        fun routeForApp(packageName: String) = "app/$packageName/level"
    }
}
