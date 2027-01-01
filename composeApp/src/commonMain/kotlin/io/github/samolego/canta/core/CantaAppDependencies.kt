package io.github.samolego.canta.core

import io.github.samolego.canta.BuildInfo
import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.CantaSettings
import io.github.samolego.canta.data.app.AppListSnapshotStore
import io.github.samolego.canta.data.app.DeletionListStore
import io.github.samolego.canta.data.bloat.BloatDescriptions
import io.github.samolego.canta.data.bloat.BloatOverrides
import io.github.samolego.canta.data.bloat.BloatRepository
import io.github.samolego.canta.data.bloat.BundledBloatList
import io.github.samolego.canta.data.bloat.DEFAULT_LEVEL_FIXES_COMMITS_URL
import io.github.samolego.canta.data.bloat.DEFAULT_LEVEL_FIXES_URL
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.AirportListCache
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.data.community.AppNoteStore
import io.github.samolego.canta.data.community.AppSavedStore
import io.github.samolego.canta.data.community.AirportSavedStore
import io.github.samolego.canta.data.community.FavoriteMailPrefs
import io.github.samolego.canta.data.community.AvatarMissStore
import io.github.samolego.canta.data.community.ChatMessageCache
import io.github.samolego.canta.data.community.ChatMessageStore
import io.github.samolego.canta.data.community.ConversationCache
import io.github.samolego.canta.data.community.ConversationStore
import io.github.samolego.canta.data.community.FavoriteUpdateStore
import io.github.samolego.canta.data.community.ImageStore
import io.github.samolego.canta.data.community.InboxSummaryStore
import io.github.samolego.canta.data.community.PlanCache
import io.github.samolego.canta.data.community.PlanSavedStore
import io.github.samolego.canta.data.community.SharedPlanSavedStore
import io.github.samolego.canta.data.community.PostDraftStore
import io.github.samolego.canta.data.community.PostReplyDraftStore
import io.github.samolego.canta.data.community.PostPositionStore
import io.github.samolego.canta.data.community.PostReadStore
import io.github.samolego.canta.data.history.OperationLogStore
import io.github.samolego.canta.data.preset.CantaPresetStore
import io.github.samolego.canta.data.rank.WeeklyRankRepository
import io.github.samolego.canta.data.haoka.HaokaRepository
import io.github.samolego.canta.data.haoka.HaokaWatchStore
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.PackageTelemetry
import io.github.samolego.canta.util.Telemetry
import io.github.samolego.canta.ui.component.DeviceImageCache
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.bindAvatarHistoryStore
import io.github.samolego.canta.ui.component.bindAvatarMissStore
import io.github.samolego.canta.ui.component.bindAvatarStore
import io.github.samolego.canta.ui.screen.ChatImagePreviewCache
import io.github.samolego.canta.ui.screen.PendingChatImageCache
import io.github.samolego.canta.ui.screen.PendingChatImageStore
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Bundle of the platform implementations handed to the UI.
 * Built once per platform at application start (see [cantaAppDependencies])
 * and passed down explicitly, keeping the UI free of global singletons.
 */
class CantaAppDependencies(
    val handler: CantaHandler,
    val settings: CantaSettings,
    val presetStore: CantaPresetStore,
    val platform: CantaPlatform,
    val bloatRepository: BloatRepository,
    val telemetry: Telemetry,
    /** Shared, so the UI and background checks use the same lock around the pending uninstalls. */
    val packageTelemetry: PackageTelemetry,
    /** Reviews, and the apps and plans this install liked. */
    val notes: AppNoteStore,
    /** The plans this phone saw last time, shown before the network answers. */
    val planCache: PlanCache,
    /** What was uninstalled and put back, and when; mirrored to a CSV in the download folder. */
    val history: OperationLogStore,
    /** 卸载记录与导入进来的「方案」：本机那份现算，导入的每份各存一份（见 [DeletionListStore]）。 */
    val deletionList: DeletionListStore,
    /** 帖子草稿：写在本机、按身份分开，发出去成功才删（见 [PostDraftStore]）。 */
    val postDrafts: PostDraftStore,
    /** 回帖草稿：按身份、帖子和回复目标分别保存在本机（见 [PostReplyDraftStore]）。 */
    val postReplyDrafts: PostReplyDraftStore,
    /** 帖子的已读痕迹与收藏：都写在本机，不进后端（见 [PostReadStore]）。 */
    val postReads: PostReadStore,
    /** 收起来的方案（见 [PlanSavedStore]）：同样只在本机，收藏页拿着编号去问后端。 */
    val savedPlans: PlanSavedStore,
    /** 分享集收藏：与方案收藏分开存储，避免两种内容编号相撞。 */
    val savedSharedPlans: SharedPlanSavedStore,
    /** 收藏内容的更新基线（见 [FavoriteUpdateStore]）：本机的东西，红点靠它点亮。 */
    val favoriteUpdates: FavoriteUpdateStore,
    /** 收藏的应用包名（见 [AppSavedStore]）：同样是本机收藏，红点记录在 [favoriteUpdates]。 */
    val savedApps: AppSavedStore,
    /** 收藏的机场编号（见 [AirportSavedStore]）：同上，只在本机。 */
    val savedAirports: AirportSavedStore,
    /** 收藏项（应用 / 机场）的邮件通知开关（见 [FavoriteMailPrefs]）：只记关掉的，默认全开。 */
    val favoriteMailPrefs: FavoriteMailPrefs,
    /** 每条帖子详情页上次滚到哪儿（见 [PostPositionStore]）：同样只在本机。 */
    val postPositions: PostPositionStore,
    /** 上次扫出来的包列表：进应用列表页的第一帧先把这张表画出来（见 [AppListSnapshotStore]）。 */
    val appListSnapshot: AppListSnapshotStore,
    /** 开源周榜：数据现拉 GitHub，周净增靠本机按天快照（见 [WeeklyRankRepository]）。 */
    val weeklyRank: WeeklyRankRepository,
    /** 172 号卡：店铺商品、商品详情与上下架状态（见 [HaokaRepository]）。 */
    val haoka: HaokaRepository,
    /** 号卡 / 宽带分类关注与服务端邮件提醒（见 [HaokaWatchStore]）。 */
    val haokaWatches: HaokaWatchStore,
    /**
     * 全进程共用的一份 Ktor 客户端：社区/消息/AI/帖子/赞助/称号这些仓储都用它。
     *
     * 以前每个仓储各 `new` 一个 `HttpClient()`（`CantaApp` 一处就有 6 个），每份自带连接池，
     * 同一台手机对同一个域名开着好几条 TLS 连接。后端的 PostgREST 池在 Nano 档只有个位数连接
     * （2026-12-10 审计实测常驻 11 条），客户端这边没必要再多铺一层。
     *
     * 图片类（`UserAvatar` / `PostImage` / `DeviceHero` / 机场图）不走它：那些要关重定向、
     * 设自己的超时，语义不同。
     */
    val httpClient: HttpClient,
    /** Local-only language-learning progress; constructed lazily only when the opt-in mode is used. */
    val learningStorage: AppBlobStorage? = null,
    val inboxSummaryStore: InboxSummaryStore? = null,
)

/** Names of the persisted blobs; each platform maps them to a file or storage key. */
object StoredData {
    const val SETTINGS = "app_settings.pb"
    const val LEARNING_PROGRESS = "language_learning.json"
    const val PRESETS = "presets.pb"
    const val BLOAT_LIST = "bloat_list.json"

    /**
     * 仓库里那份分级修正（`site/bloat/level_fixes.json` 的原文）。
     *
     * 单独一个文件而不是塞进 [BLOAT_LIST]：列表是上游的、会被整份覆盖，修正是我们自己的、要能
     * 在列表没换的情况下单独生效（见 [BloatRepository]）。**这张表从 GitHub 读，不从数据库读**：
     * 数据库那一侧按请求数撑着，见 [BloatRepository] 的构造参数注释。
     */
    const val BLOAT_LEVEL_FIXES = "bloat_level_fixes.json"

    /** Reviews and likes this install wrote: see [io.github.samolego.canta.data.community.AppNoteStore]. */
    const val APP_NOTES = "app_notes.json"

    /** The uninstall/restore log behind the records tab: see [OperationLogStore]. */
    const val OPERATION_LOG = "operation_log.json"

    /** 卸载记录 / 导入进来的方案（见 [DeletionListStore]）：换手机时靠导出、导入那份 JSON 带走。 */
    const val DELETION_LIST = "deletion_list.json"

    /** The last plans lists the ranking/plans page loaded — this phone's and every model's: see [PlanCache]. */
    const val PLAN_CACHE = "plan_cache.json"

    /** 消息页上一次画出来的那份会话列表：冷启动时先画它，不等网络（见 [ConversationStore]）。 */
    const val CONVERSATIONS = "conversations.json"
    const val INBOX_SUMMARY = "inbox_summary.json"

    /** 最近几个会话的最后几条消息：点进会话时先画它（见 [ChatMessageStore]）。 */
    const val CHAT_MESSAGES = "chat_messages.json"

    /** 头像落盘的那一份：冷启动先画照片、不等网络（见 [ImageStore]）。 */
    const val AVATARS = "avatars.json"

    /** 自己换过的历史头像，单独一份，避免被普通头像缓存挤掉。 */
    const val AVATAR_HISTORY = "avatar_history.json"

    /**
     * 「这个头像地址 404 了」那一笔的落盘那份（见 [AvatarMissStore]）。
     *
     * 头像地址是从身份号推出来的，没设过头像的人占多数，一屏几十个 404；这个表让冷启动别再各问一遍图床。
     */
    const val AVATAR_MISSES = "avatar_misses.json"

    /** 聊天图片落盘的那一份：冷启动先画图片气泡、不等网络（见 [ImageStore]）。 */
    const val CHAT_IMAGES = "chat_images.json"
    /** 待发送聊天图片的失败恢复快照。 */
    const val PENDING_CHAT_IMAGES = "pending_chat_images.json"
    /** 帖子/推荐图片落盘的那一份：冷启动先画正文图、不等网络（见 [ImageStore]）。 */
    const val POST_IMAGES = "post_images.json"
    /** HyperOS 机型渲染图独立磁盘缓存，避免被小容量头像缓存挤掉。 */
    const val HYPEROS_IMAGES = "hyperos_images.json"

    /** 帖子草稿：写在本机，发出去成功才删（见 [PostDraftStore]）。 */
    const val POST_DRAFTS = "post_drafts.json"

    /** 回帖草稿：按身份 / 帖子 / 回复目标分开存（见 [PostReplyDraftStore]）。 */
    const val POST_REPLY_DRAFTS = "post_reply_drafts.json"

    /** 帖子的已读痕迹与收藏（见 [PostReadStore]）：本机的东西，换机不跟着走。 */
    const val POST_READS = "post_reads.json"

    /** 收藏的方案编号（见 [PlanSavedStore]）：同上，只在本机。 */
    const val PLAN_SAVED = "plan_saved.json"
    const val SHARED_PLAN_SAVED = "shared_plan_saved.json"

    /** 收藏内容的更新基线与红点（见 [FavoriteUpdateStore]）：同上，只在本机。 */
    const val FAVORITE_UPDATES = "favorite_updates.json"

    /** 收藏的应用包名（见 [AppSavedStore]）：同上，只在本机。 */
    const val SAVED_APPS = "app_saved.json"

    /** 收藏的机场编号（见 [AirportSavedStore]）：同上，只在本机。 */
    const val SAVED_AIRPORTS = "airport_saved.json"

    /** 收藏项的邮件通知开关（见 [FavoriteMailPrefs]）：同上，只在本机。 */
    const val FAVORITE_MAIL_PREFS = "favorite_mail_prefs.json"

    /** 每条帖子的详情页滚动位置（见 [PostPositionStore]）：同上，只在本机。 */
    const val POST_POSITIONS = "post_positions.json"

    /** 各页面快照落盘的那一份（见 [ScreenCache]）：冷启动时先画上次那一屏。 */
    const val SCREEN_CACHE = "screen_cache.json"

    /** 推荐目录的本地缓存：有网从 D1 接口刷新，没网直接加载上一次那份。 */
    const val RECOMMENDATIONS_CATALOG = "recommendations_catalog.json"

    /**
     * 机场价目目录的落盘那份（`site/airports/catalog.json` 的原文）。
     *
     * 与项目/推荐快照同一个思路：冷启动先把上一次的目录画出来，网络那一趟在后台补。
     * 见 `AirportCatalog.load`：先磁盘、再图床/Pages，读到新的就覆盖它。
     */
    const val AIRPORT_CATALOG = "airport_catalog.json"

    /**
     * 机场榜单上一次拉到的整份列表（见 `AirportListCache`）。
     *
     * `AirportTabState` 只活在进程里：被系统回收之后再进机场页，内存是空的，只能等网络——
     * 冷启动那一屏空白就是这里没落盘。接上之后先画上次那份，网络回来再换。
     */
    const val AIRPORT_LIST = "airport_list.json"

    /** 机场页「众筹」那一格上一次拉到的列表（见 `AirportListCache`）：切 tab / 冷启动先画它。 */
    const val CROWD_LIST = "crowd_list.json"

    /** 上次扫出来的包列表（见 [AppListSnapshotStore]）：冷启动先画它，不等整机扫描。 */
    const val APP_LIST_BY_USER = "app_list_by_user.json"

    /** 周榜的候选、按天 star 快照与上一屏结果（见 [WeeklyRankRepository]）。 */
    const val WEEKLY_RANK = "weekly_rank.json"

    /** 流量卡全店在售快照：用来对比出新上架 / 已下架（只存商品 id、名称、销量）。 */
    const val HAOKA_CATALOG = "haoka_catalog.json"

    /** 号卡 / 宽带关注的本地缓存；远端按账号身份同步。 */
    const val HAOKA_WATCHES = "haoka_watches.json"

    /** 流量卡列表页与详情的磁盘缓存：进页面先显示上次内容，后台刷新。 */
    const val HAOKA_PAGES = "haoka_pages_cache.json"

    /** 流量卡上新 / 下架记录的磁盘缓存。 */
    const val HAOKA_UPDATES = "haoka_updates_cache.json"
}

/**
 * Wires up the shared stores and services. Platforms only decide where data
 * lives ([storage], keyed by [StoredData] names) and provide their
 * [platform] and [handler].
 */
fun cantaAppDependencies(
    storage: (name: String) -> AppBlobStorage,
    platform: CantaPlatform,
    /** Reported with analytics: "android", "desktop" or "web". */
    platformName: String,
    handler: (CantaSettings) -> CantaHandler,
): CantaAppDependencies {
    val savedUpdateChannel = platform.savedUpdateChannel().ifBlank {
        // 没有外置副本时，按当前安装包兜底：开发版绝不能因为本地数据被清空就自动跳到稳定通道。
        if (BuildInfo.DEVELOPMENT_BUILD_NUMBER > 0) "dev" else ""
    }
    val settings = CantaSettings(storage(StoredData.SETTINGS), savedUpdateChannel)
    val client = HttpClient()
    val cantaHandler = handler(settings)
    // 消息页的会话列表落盘：冷启动那一屏要能先画出来，而不是转几秒等网络。
    // 这里绑一次就够，之后写入由 ConversationCache 自己派到后台。
    ConversationCache.bind(ConversationStore(storage(StoredData.CONVERSATIONS)))
    // 聊天页同理：最近几个会话的最后几条也落盘，点进去先有东西看。
    ChatMessageCache.bind(ChatMessageStore(storage(StoredData.CHAT_MESSAGES)))
    // 头像也落一份：个人头像/群头像都走同一套 URL→字节，冷启动先画照片再谈网络。
    bindAvatarStore(ImageStore(storage(StoredData.AVATARS)))
    bindAvatarHistoryStore(ImageStore(storage(StoredData.AVATAR_HISTORY), maxBase64Bytes = 4 * 1024 * 1024))
    // 机型渲染图分片存：旧的单文件 42MB blob 冷启动解析、每张图重写整份都太慢。
    DeviceImageCache.bind(
        shardStorage = { name -> storage(name) },
        legacyStorage = storage(StoredData.HYPEROS_IMAGES),
    )
    // 「这个地址 404 了」那一笔也落盘：不接这一步，冷启动进评论页/消息页又要为同一屏几十个没头像的人
    // 各问一次图床（Cloudflare 免费额度，纯白花）。见 AvatarMissStore。
    bindAvatarMissStore(AvatarMissStore(storage(StoredData.AVATAR_MISSES)))
    // 聊天图片、帖子/推荐图片同理：同一次运行里翻页靠各自内存缓存，冷启动就靠这几份盘上的字节。
    ChatImagePreviewCache.bind(ImageStore(storage(StoredData.CHAT_IMAGES), maxBase64Bytes = 8 * 1024 * 1024))
    PendingChatImageCache.bind(PendingChatImageStore(storage(StoredData.PENDING_CHAT_IMAGES)))
    PostImageCache.bind(
        ImageStore(
            storage(StoredData.POST_IMAGES),
            maxBase64Bytes = 12 * 1024 * 1024,
            maxEntryBase64Bytes = 3 * 1024 * 1024,
        ),
    )
    // 各页面快照也落一份：不接这一步，冷启动时它们还是空的，进来又要等网络。
    ScreenCache.bind(storage(StoredData.SCREEN_CACHE))
    // 推荐目录：远端 D1 优先、本地缓存兜底；启动时后台先拉一遍，页面首帧不至于空着。
    Recommendations.bind(storage(StoredData.RECOMMENDATIONS_CATALOG))
    Recommendations.warmUp()
    // 机场价目目录同理：先用盘上那份把价目画出来，新的目录在后台换（见 AirportCatalog.load）。
    AirportCatalog.bind(storage(StoredData.AIRPORT_CATALOG))
    // 机场榜单（社区条目：票数、评价、分享者）也落一份：它以前只有进程内那一份，
    // 冷启动 / 被系统杀过之后再进机场页就是一屏空白等网络。见 AirportListCache。
    AirportListCache.bind(
        storage(StoredData.AIRPORT_LIST),
        crowdStorage = storage(StoredData.CROWD_LIST),
    )
    val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val telemetry = Telemetry(
        client = client,
        platform = platformName,
        scope = backgroundScope,
        isEnabled = { settings.analyticsEnabledFlow.first() },
    )
    // 记录只有一份：页面读它、删除名单也从它取包名。新建第二个实例会让两份内存状态各自漂移。
    val history = OperationLogStore(
        storage(StoredData.OPERATION_LOG),
        platform,
        initialUserId = cantaHandler.selectedUserId,
    )
    backgroundScope.launch { history.ensureReady() }
    return CantaAppDependencies(
        handler = cantaHandler,
        settings = settings,
        presetStore = CantaPresetStore(storage(StoredData.PRESETS)),
        platform = platform,
        bloatRepository = BloatRepository(
            client,
            storage(StoredData.BLOAT_LIST),
            settings,
            descriptions = { BloatDescriptions.bundled() },
            bundled = { BundledBloatList.raw() },
            overrides = { BloatOverrides.bundled() },
            // 修正表读仓库里的静态文件，**不读数据库**：数据库那一侧是按请求数撑着的（Free 档
            // 426 MB 内存，2026-11-25 白屏事故见 ops-notes/backend-incident-2026-11-25.md），
            // 一张几行的表不值得再多一条每天一次的路径。
            correctionsUrl = { DEFAULT_LEVEL_FIXES_URL },
            correctionsCommitsUrl = { DEFAULT_LEVEL_FIXES_COMMITS_URL },
            correctionsCache = storage(StoredData.BLOAT_LEVEL_FIXES),
        ),
        telemetry = telemetry,
        packageTelemetry = PackageTelemetry(cantaHandler, telemetry, settings),
        notes = AppNoteStore(storage(StoredData.APP_NOTES)),
        planCache = PlanCache(storage(StoredData.PLAN_CACHE)),
        inboxSummaryStore = InboxSummaryStore(storage(StoredData.INBOX_SUMMARY)),
        history = history,
        deletionList = DeletionListStore(
            storage(StoredData.DELETION_LIST),
            platform,
            // 「已经删掉的」这个问题的答案在卸载记录里，不在新造的一份清单里。
            // 用上面那一个实例：两份内存状态各写各的会漂移。
            history,
        ),
        postDrafts = PostDraftStore(storage(StoredData.POST_DRAFTS)),
        postReplyDrafts = PostReplyDraftStore(storage(StoredData.POST_REPLY_DRAFTS)),
        postReads = PostReadStore(storage(StoredData.POST_READS)),
        savedPlans = PlanSavedStore(storage(StoredData.PLAN_SAVED)),
        savedSharedPlans = SharedPlanSavedStore(storage(StoredData.SHARED_PLAN_SAVED)),
        favoriteUpdates = FavoriteUpdateStore(storage(StoredData.FAVORITE_UPDATES)),
        savedApps = AppSavedStore(storage(StoredData.SAVED_APPS)),
        savedAirports = AirportSavedStore(storage(StoredData.SAVED_AIRPORTS)),
        favoriteMailPrefs = FavoriteMailPrefs(storage(StoredData.FAVORITE_MAIL_PREFS)),
        postPositions = PostPositionStore(storage(StoredData.POST_POSITIONS)),
        appListSnapshot = AppListSnapshotStore(storage(StoredData.APP_LIST_BY_USER)),
        weeklyRank = WeeklyRankRepository(client, storage(StoredData.WEEKLY_RANK)),
        haoka = HaokaRepository(
            client,
            storage(StoredData.HAOKA_CATALOG),
            storage(StoredData.HAOKA_PAGES),
        ),
        haokaWatches = HaokaWatchStore(
            client,
            storage(StoredData.HAOKA_WATCHES),
            updatesStorage = storage(StoredData.HAOKA_UPDATES),
            identityToken = { DeviceIdentity.ensure(settings) },
        ),
        httpClient = client,
        learningStorage = if (settings.learningModeEnabledNow) storage(StoredData.LEARNING_PROGRESS) else null,
    )
}
