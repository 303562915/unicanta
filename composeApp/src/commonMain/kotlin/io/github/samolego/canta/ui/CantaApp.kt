package io.github.samolego.canta.ui

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.samolego.canta.data.app.BackupApp
import io.github.samolego.canta.data.app.toBackupApp
import io.github.samolego.canta.data.bloat.BloatData
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import io.github.samolego.canta.generated.resources.dt_body
import io.github.samolego.canta.generated.resources.dt_ok
import io.github.samolego.canta.generated.resources.dt_ok_wait
import io.github.samolego.canta.generated.resources.dt_title
import io.github.samolego.canta.generated.resources.main_guide_action_body
import io.github.samolego.canta.generated.resources.main_guide_action_title
import io.github.samolego.canta.generated.resources.main_guide_done
import io.github.samolego.canta.generated.resources.main_guide_list_body
import io.github.samolego.canta.generated.resources.main_guide_list_title
import io.github.samolego.canta.generated.resources.main_guide_next
import io.github.samolego.canta.generated.resources.main_guide_search_body
import io.github.samolego.canta.generated.resources.main_guide_search_title
import io.github.samolego.canta.generated.resources.main_guide_skip
import io.github.samolego.canta.generated.resources.main_guide_step
import io.github.samolego.canta.generated.resources.main_guide_tabs_body
import io.github.samolego.canta.generated.resources.main_guide_tabs_title
import io.github.samolego.canta.generated.resources.plan_guide_build_body
import io.github.samolego.canta.generated.resources.plan_guide_build_title
import io.github.samolego.canta.generated.resources.plan_guide_device_body
import io.github.samolego.canta.generated.resources.plan_guide_device_title
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.savedstate.read
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.samolego.canta.core.CantaAppDependencies
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.DeviceUser
import io.github.samolego.canta.core.PrivilegeChoice
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.data.community.BannedUsers
import io.github.samolego.canta.data.community.CdkStore
import io.github.samolego.canta.data.community.COMMENT_KIND_AIRPORT
import io.github.samolego.canta.data.community.COMMENT_KIND_APP
import io.github.samolego.canta.data.community.COMMENT_KIND_PLAN
import io.github.samolego.canta.data.community.COMMENT_KIND_RECOMMEND
import io.github.samolego.canta.data.community.ChatEdgeListSource
import io.github.samolego.canta.data.community.ChatListLiveEvent
import io.github.samolego.canta.data.community.ChatListLiveSource
import io.github.samolego.canta.data.community.ChatLiveSource
import io.github.samolego.canta.data.community.ChatMessage
import io.github.samolego.canta.data.community.ChatEdgeLiveSource
import io.github.samolego.canta.data.community.ChatUnread
import io.github.samolego.canta.data.community.CommunityClient
import io.github.samolego.canta.data.community.DiscoverySurveyStore
import io.github.samolego.canta.data.community.FAVORITE_UPDATE_CHECK_INTERVAL_MS
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSReviewStore
import io.github.samolego.canta.data.community.LevelFixRepository
import io.github.samolego.canta.data.community.OfficialGroups
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.PlansByOwnerResult
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.data.battery.BatteryHealthStore
import io.github.samolego.canta.data.community.BugFeedbackStore
import io.github.samolego.canta.data.community.PostStore
import io.github.samolego.canta.data.community.ConversationCache
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.SponsorStore
import io.github.samolego.canta.data.community.TitleStore
import io.github.samolego.canta.data.community.PromotionAmbassadorStore
import io.github.samolego.canta.data.community.InboxSummary
import io.github.samolego.canta.data.community.FAVORITE_APP_MINE_CHECK_INTERVAL_MS
import io.github.samolego.canta.data.community.FavoriteAirportsApi
import io.github.samolego.canta.data.community.ResearchStatus
import io.github.samolego.canta.data.community.FavoriteAppsApi
import io.github.samolego.canta.data.community.FavoritesSyncApi
import io.github.samolego.canta.data.community.MAIL_PREF_AIRPORT_PREFIX
import io.github.samolego.canta.data.community.MAIL_PREF_APP_PREFIX
import io.github.samolego.canta.data.community.UserEmailStore
import io.github.samolego.canta.data.community.AccountDevices
import io.github.samolego.canta.ui.screen.AccountCenter
import io.github.samolego.canta.ui.screen.AccountRoute
import io.github.samolego.canta.data.community.refreshFavoriteAirportUpdates
import io.github.samolego.canta.data.community.refreshFavoriteAppUpdates
import io.github.samolego.canta.data.community.refreshFavoriteUpdates
import io.github.samolego.canta.data.SavedChat
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.data.history.RestoreMode
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.recommend.newAppliedSince
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ct_report_failed
import io.github.samolego.canta.generated.resources.discovery_survey_thanks
import io.github.samolego.canta.generated.resources.ct_report_submitted
import io.github.samolego.canta.generated.resources.airport_auth_title
import io.github.samolego.canta.generated.resources.airport_auth_subtitle
import io.github.samolego.canta.generated.resources.bloat_list_refresh_checking
import io.github.samolego.canta.generated.resources.bloat_list_refresh_updated
import io.github.samolego.canta.generated.resources.bloat_list_refresh_up_to_date
import io.github.samolego.canta.generated.resources.pf_recovery_need
import io.github.samolego.canta.generated.resources.privilege_root_refused
import io.github.samolego.canta.generated.resources.privilege_root_opened
import io.github.samolego.canta.generated.resources.about_auto_install_paused
import io.github.samolego.canta.generated.resources.settings
import io.github.samolego.canta.generated.resources.tab_home
import io.github.samolego.canta.generated.resources.tab_messages
import io.github.samolego.canta.generated.resources.tab_mine
import io.github.samolego.canta.generated.resources.tab_posts
import io.github.samolego.canta.generated.resources.tab_rules
import io.github.samolego.canta.generated.resources.tab_tweaks
import io.github.samolego.canta.ui.AppsTab
import io.github.samolego.canta.ui.AppsType
import io.github.samolego.canta.ui.dialog.CrashReportDialog
import io.github.samolego.canta.ui.dialog.DiscoverySurveyDialog
import io.github.samolego.canta.ui.dialog.PrivilegeChooserDialog
import io.github.samolego.canta.ui.dialog.restoreExportMessage
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.AppBarSlotOrder
import io.github.samolego.canta.ui.component.CoachMarkOverlay
import io.github.samolego.canta.ui.component.CollapsingBottomBar
import io.github.samolego.canta.ui.component.DockAppearance
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.LocalDockAppearance
import io.github.samolego.canta.ui.component.MainGuideAnchors
import io.github.samolego.canta.ui.component.PlanGuideAnchors
import io.github.samolego.canta.ui.component.GlassMenuHost
import io.github.samolego.canta.ui.component.GlassMenuHostState
import io.github.samolego.canta.ui.component.LocalGlassMenuHost
import io.github.samolego.canta.ui.component.LocalOpenCommentJury
import io.github.samolego.canta.ui.component.LocalReportComment
import io.github.samolego.canta.ui.component.PasswordDialog
import io.github.samolego.canta.ui.component.PlanScope
import io.github.samolego.canta.ui.component.toStoredValue
import io.github.samolego.canta.ui.component.ScrollToTop
import io.github.samolego.canta.ui.component.ThemeToastHost
import io.github.samolego.canta.ui.component.TitleUnlockWatcher
import io.github.samolego.canta.ui.component.dockedBarInset
import io.github.samolego.canta.ui.component.dockScroll
import io.github.samolego.canta.ui.component.rememberDockVisibility
import io.github.samolego.canta.ui.component.personAvatarUrl
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.samolego.canta.ui.fl.FlAccent
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlColorStyle
import io.github.samolego.canta.ui.fl.resolveAccent
import io.github.samolego.canta.ui.fl.FlBackAnimation
import io.github.samolego.canta.ui.fl.FlFontFamily
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlTabAnimation
import io.github.samolego.canta.ui.fl.FlThemeMode
import io.github.samolego.canta.ui.fl.textScaleOf
import io.github.samolego.canta.ui.lock.launchGateOf
import io.github.samolego.canta.ui.lock.AirportAuthMethod
import io.github.samolego.canta.ui.lock.airportAuthMethodOf
import io.github.samolego.canta.ui.dialog.AirportPasswordDialog
import io.github.samolego.canta.ui.navigation.ARG_POST_ID
import io.github.samolego.canta.ui.navigation.Screen
import io.github.samolego.canta.ui.screen.AboutScreen
import io.github.samolego.canta.ui.screen.AirportDetailScreen
import io.github.samolego.canta.ui.screen.AirportHubScreen
import io.github.samolego.canta.ui.screen.BatteryHealthScreen
import io.github.samolego.canta.ui.screen.BugFeedbackScreen
import io.github.samolego.canta.ui.screen.HyperOSCatalogScreen
import io.github.samolego.canta.ui.screen.AirportTabState
import io.github.samolego.canta.ui.screen.AppDetailScreen
import io.github.samolego.canta.ui.screen.AudioWhitelistScreen
import io.github.samolego.canta.ui.screen.DescriptionFixScreen
import io.github.samolego.canta.ui.screen.LevelFixScreen
import io.github.samolego.canta.ui.screen.DeletionListScreen
import io.github.samolego.canta.ui.screen.BannedScreen
import io.github.samolego.canta.ui.screen.DeletionRecordScreen
import io.github.samolego.canta.ui.screen.LaunchLockScreen
import io.github.samolego.canta.ui.screen.LogsScreen
import io.github.samolego.canta.ui.screen.MainDialogs
import io.github.samolego.canta.ui.screen.MainScreen
import io.github.samolego.canta.ui.screen.PostsScreen
import io.github.samolego.canta.ui.screen.WeeklyRankScreen
import io.github.samolego.canta.ui.screen.HaokaScreen
import io.github.samolego.canta.ui.screen.HaokaUpdatesScreen
import io.github.samolego.canta.ui.screen.CommentJuryScreen
import io.github.samolego.canta.ui.screen.StoreScreen
import io.github.samolego.canta.ui.screen.ChatScreen
import io.github.samolego.canta.ui.screen.ChatSettingsAction
import io.github.samolego.canta.ui.screen.resolvedChatIsGroup
import io.github.samolego.canta.ui.screen.PendingChatImageCache
import io.github.samolego.canta.ui.screen.CreateGroupScreen
import io.github.samolego.canta.ui.screen.GroupMembersScreen
import io.github.samolego.canta.ui.screen.GroupSettingsScreen
import io.github.samolego.canta.ui.screen.FollowListScreen
import io.github.samolego.canta.ui.screen.GroupsScreen
import io.github.samolego.canta.ui.screen.InteractionsScreen
import io.github.samolego.canta.ui.screen.MessagesScreen
import io.github.samolego.canta.ui.screen.FavoritesScreen
import io.github.samolego.canta.ui.screen.FrozenPoolScreen
import io.github.samolego.canta.ui.screen.MyPlansScreen
import io.github.samolego.canta.ui.screen.UserProfileScreen
import io.github.samolego.canta.ui.screen.OnboardingScreen
import io.github.samolego.canta.ui.screen.PlanDetailScreen
import io.github.samolego.canta.ui.screen.RecommendDetailScreen
import io.github.samolego.canta.ui.screen.RecommendationsScreen
import io.github.samolego.canta.ui.screen.UploaderProfileScreen
import io.github.samolego.canta.ui.screen.SafetyRulesScreen
import io.github.samolego.canta.ui.screen.SharedPlanDetailScreen
import io.github.samolego.canta.ui.screen.SharedPlanEditScreen
import io.github.samolego.canta.ui.screen.updateLabel
import io.github.samolego.canta.ui.update.UpdateCenter
import io.github.samolego.canta.ui.screen.UpdateChannel
import io.github.samolego.canta.ui.screen.UpdateState
import io.github.samolego.canta.ui.screen.isNewerThanInstalled
import io.github.samolego.canta.ui.screen.latestReleaseFromPage
import io.github.samolego.canta.ui.screen.TweaksScreen
import io.github.samolego.canta.ui.screen.LauncherAppsScreen
import io.github.samolego.canta.ui.screen.SimCountryScreen
import io.github.samolego.canta.ui.screen.DebugSwitchScreen
import io.github.samolego.canta.ui.screen.PartitionBackupScreen
import io.github.samolego.canta.ui.screen.VioletAndroidIdScreen
import io.github.samolego.canta.ui.screen.VioletDeviceSpoofScreen
import io.github.samolego.canta.ui.screen.VioletModuleManagerScreen
import io.github.samolego.canta.ui.screen.VioletPartitionManagerScreen
import io.github.samolego.canta.ui.screen.VioletSelinuxScreen
import io.github.samolego.canta.ui.screen.VioletSensorGuardScreen
import io.github.samolego.canta.ui.screen.VioletToolsScreen
import io.github.samolego.canta.ui.screen.TelemetryGuideScreen
import io.github.samolego.canta.ui.screen.rememberTelemetryPermissionProbe
import io.github.samolego.canta.ui.screen.TitlesScreen
import io.github.samolego.canta.ui.screen.MineScreen
import io.github.samolego.canta.ui.screen.ResearchApplicationScreen
import io.github.samolego.canta.ui.screen.ResearchInvitationScreen
import io.github.samolego.canta.ui.screen.ProfileScreen
import io.github.samolego.canta.ui.screen.LanguageLearningScreen
import io.github.samolego.canta.ui.screen.SettingsScreen
import io.github.samolego.canta.ui.screen.ThemeScreen
import io.github.samolego.canta.generated.resources.about_install_cancel
import io.github.samolego.canta.generated.resources.about_install_confirm
import io.github.samolego.canta.generated.resources.about_install_message
import io.github.samolego.canta.generated.resources.about_install_title
import io.github.samolego.canta.ui.theme.CantaTheme
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.CURRENT_ONBOARDING_VERSION
import io.github.samolego.canta.ui.viewmodel.MainViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import io.github.samolego.canta.util.Identity
import io.github.samolego.canta.util.CrashReportStore
import io.github.samolego.canta.util.BAN_APPEAL_CONTACT
import io.github.samolego.canta.util.BanRecord
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.decodeBan
import io.github.samolego.canta.util.encodeBan
import io.github.samolego.canta.util.LikeSoundGate
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.SafetyRules
import io.github.samolego.canta.util.ShareCode
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.isNightNow
import io.github.samolego.canta.BuildInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.ca_copied
import io.github.samolego.canta.generated.resources.ca_dm_failed
import io.github.samolego.canta.generated.resources.ca_group_copied
import io.github.samolego.canta.generated.resources.ca_identity_missing
import io.github.samolego.canta.generated.resources.ca_identity_pending
import io.github.samolego.canta.generated.resources.ca_invite_failed
import io.github.samolego.canta.generated.resources.ca_mentions_you
import io.github.samolego.canta.generated.resources.ca_my_records
import io.github.samolego.canta.generated.resources.ca_new_message
import io.github.samolego.canta.generated.resources.ca_notify_off
import io.github.samolego.canta.generated.resources.ca_notify_on
import io.github.samolego.canta.generated.resources.ca_removed_from_group
import io.github.samolego.canta.generated.resources.ca_preview_card
import io.github.samolego.canta.generated.resources.ca_preview_image
import io.github.samolego.canta.generated.resources.ca_record_unsynced
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.ca_records_sent
import io.github.samolego.canta.generated.resources.ca_send_failed
import io.github.samolego.canta.generated.resources.ca_share_copied
import io.github.samolego.canta.generated.resources.ca_share_opening
import io.github.samolego.canta.generated.resources.ca_skipped
import io.github.samolego.canta.generated.resources.rx_done_all
import io.github.samolego.canta.generated.resources.rx_done_n
import io.github.samolego.canta.generated.resources.rx_done_empty
import io.github.samolego.canta.generated.resources.rx_saved
import io.github.samolego.canta.generated.resources.rx_unsupported

/** How long one page takes to fade in while the one under it fades out. */
private const val PAGE_FADE_MS = 220

/**
 * 底栏切页用滑动时的时长，比淡入稍长一点。
 *
 * 淡入只需要"看出换了一页"，滑动还要让位移读得出来；220 ms 推一整屏会像被拽了一下。
 */
private const val TAB_SLIDE_MS = 260
/** Back navigation is intentionally slower and farther than a tab change, so the selected option is unmistakable. */
private const val BACK_SLIDE_MS = 420

/**
 * 这一跳是不是「底栏两页之间」的切换：两头都在 [BOTTOM_BAR_ROUTES] 里才算。
 *
 * 为什么要判两头：底栏 → 详情页时如果也横推，返回时详情页会从左边滑出去，像退回到了另一个
 * 选项卡；而那些页本来就没有选项卡关系，淡入才是它们的语言。
 */
private fun isTabSwitch(
    initial: NavBackStackEntry,
    target: NavBackStackEntry,
): Boolean = initial.isTabRoute() && target.isTabRoute()

/** 这一页是不是底栏那几个目的地之一；带参数的（`plan/{id}` 这类）按前缀认。 */
private fun NavBackStackEntry.isTabRoute(): Boolean {
    val route = destination.route ?: return false
    return BOTTOM_BAR_ROUTES.any { barRoute -> route == barRoute || route.startsWith("$barRoute/") }
}

/**
 * How often the running app asks for a release again.
 *
 * Five minutes, not thirty seconds. The loop already stops itself the moment it finds a newer
 * build (or a build that already failed to install), so this number only decides how long a person
 * waits *after opening the app* before a new release is noticed — and five minutes is still far
 * inside the window where they are looking at the app.
 *
 * What a poll actually costs: [UpdateChecker.fetchRelease] asks `latest.json` /
 * `development.json` on our own GitHub Pages site first, and only falls back to the GitHub API and
 * the release HTML page when the static site has not been deployed yet. So a steady-state poll is
 * **not** a GitHub API call and cannot burn the anonymous quota — it is still a real HTTP request
 * though, for two files `pages.yml` rewrites only when a release is published, i.e. a handful of
 * times a day. Thirty seconds meant up to 120 of those an hour on every open device: 99.9% of them
 * read a byte-for-byte identical answer.
 *
 * The About page keeps its own explicit "check now", so anyone impatient has a button.
 */
private const val UPDATE_CHECK_INTERVAL_MILLIS = 300_000L

/**
 * App 退到后台之后多久问一次「有没有新消息」，用来决定要不要弹通知栏。
 *
 * 一分钟和上面那个未读计数同一个节奏：更勤只是白花电和流量，更慢则人已经走了才提醒。
 * 它只在 `appVisible` 为 false 时跑，回前台第一个 effect 就把循环取消掉。
 */
private const val CHAT_NOTICE_POLL_MILLIS = 60_000L

/**
 * 未读聊天数的最短重问间隔。
 *
 * 那个数字要让后端把**全部会话**算一遍才知道（`conversationsFor(owner).sumOf { it.unread }`），
 * 而计数用的 effect 跟着切页跑：底栏五个页面来回点，每点一次就是一份全量列表。
 * 十秒内再来沿用上一次：红点晚十秒不算错。
 */
private const val CHAT_UNREAD_TTL_MILLIS = 10_000L

/**
 * 互动摘要（消息页「互动消息」那行的副标题和红点）第一次没拉到时，先当成冷启动抖动重试几次。
 *
 * 冷启动那几百毫秒里网络栈、DNS、代理、TLS 都可能还没就绪；以前单次失败就把
 * 「CF inbox refresh failed」挂到消息页上，下一次重算要等切页或三分钟那一拍，
 * 人看到的就是「刚打开报错，过一会儿自己好了」。隔一会儿再问，都失败才挂错误。
 */
private const val INBOX_SUMMARY_ATTEMPTS = 3
private const val INBOX_SUMMARY_RETRY_GAP_MILLIS = 1_500L
/**
 * Where the manager behind Stellar/Shizuku comes from. The app points at the fork it recommends,
 * and this is also the fallback for "open the manager": shared code has no way to launch another
 * app by package name yet, so the page it is installed from is the closest thing available.
 */
private const val STELLAR_URL = "https://github.com/roro2239/Stellar/releases"

/** The manager app that holds the Shizuku service; Stellar is the fork this build recommends. */
private const val STELLAR_PACKAGE = "roro.stellar.manager"

/** 应用页停在哪个 tab，落盘用（见 [AppsTabMemory]）。 */
private const val APPS_TAB_MEMORY = "tab:apps"

/**
 * 应用页上一次停在哪一格（未卸载/记录/冻结/已卸载）。
 *
 * 单独一个模型而不是复用 `ScrollMemory`：那个记的是「滚到第几行、偏多少像素」，这里是「哪个 tab」，
 * 混用会让两件事互相覆盖。
 */
@Serializable
private data class AppsTabMemory(val index: Int = 0)

/** The upstream manager, for installs that already run plain Shizuku. */
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

/**
 * The manager that shares the DeviceOwner role instead of a shell. It is a third route, not a
 * replacement: it gives the freeze half of the app, and its own app is where both the activation
 * and the per-app grant live.
 */
private const val DHIZUKU_PACKAGE = "com.rosan.dhizuku"

/** Where Dhizuku is published; it has no Play Store listing, so this is the download. */
private const val DHIZUKU_URL = "https://github.com/iamr0s/Dhizuku/releases"

/**
 * 分享码识别的日志标签：日志页筛它就能看到每次启动读到什么、为什么打开或跳过。
 *
 * 用 INFO 而不是 DEBUG：这一条只在启动时写一行，不刷屏，但"复制了却没反应"的现场只能靠它。
 */
private const val SHARE_TAG = "ShareCode"

/**
 * The root managers whose own screen has to be visited to change an answer. Kept next to the
 * names detection uses in `PrivilegeChain`: a grant lives in that app, not in an API Canta can
 * call, so the best this side can do is open it.
 */
private val ROOT_MANAGER_PACKAGES = listOf(
    "com.topjohnwu.magisk",
    "io.github.vvb2060.magisk",
    "io.github.huskydg.magisk",
    "me.weishu.kernelsu",
    "com.rifsxd.ksunext",
    "me.bmax.apatch",
)

/** The app's root composable, shared by the Android, desktop and web entry points. */
@Composable
fun CantaApp(deps: CantaAppDependencies, closeApp: () -> Unit, crashReports: CrashReportStore? = null) {
    // One client for the community pages, and the settings view model that owns how the app
    // looks: both are made here rather than inside the navigation, because the theme is applied
    // above it and has to read the stored accent and dark mode before anything is drawn.
    //
    // 两个仓储都带上身份凭据。写函数的身份一直是客户端自报的（`p_owner => '10003'`），知道别人的
    // 号码就能替别人发消息、投票；带上 token 之后服务端以 token 认出来的号码为准，自报的只在没带
    // token 时才采信。**顺序不能反**：这一条依赖服务端已经推过 20261123110000 那个迁移，先发客户端
    // 会在旧库上报 "function ... does not exist"。
    val communityRepository = remember {
        PlanRepository(
            deps.httpClient,
            identityToken = { DeviceIdentity.ensure(deps.settings) },
            // 快照读到之后落盘、断网时读回来：`PlanCache` 本来就在存「上次看到的方案」，
            // 这里只是把它接到快照那条路上。见 PlanRepository.offlinePlans 的兜底顺序。
            persistSnapshot = { rows -> deps.planCache.writeAll(rows) },
            loadPersisted = { deps.planCache.readAll() },
        )
    }
    // Direct messages, groups and follows: their own calls, against the same backend.
    val socialRepository = remember {
        SocialRepository(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    // 兑换中心（码池）与社区帖子：各自一套 RPC，但身份凭据与上面两个仓储同一个 token。
    // 客户端是**全进程共用的一份**（`deps.httpClient`）：以前每个仓储各一个 `HttpClient()`，
    // 同一台手机对同一个后端开着好几条连接（2026-12-10 审计）。
    val cdkStore = remember {
        CdkStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    val postStore = remember {
        PostStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    // 赞助榜（贡献值那一栏）：只读一张榜 + 记一笔，自己一套 RPC，凭据与上面几个仓储同一个 token。
    val sponsorStore = remember {
        SponsorStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    // Anonymous one-time source survey. Its request does not use the identity token.
    val discoverySurveyStore = remember { DiscoverySurveyStore(deps.httpClient) }
    // 称号：目录与判定都在后端 `titles_for`，这里只管取。与上面几个仓储同一种构造。
    val titleStore = remember {
        TitleStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    val promotionAmbassadorStore = remember {
        PromotionAmbassadorStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    // 分享方案：把自己留下的一套软件晒出去。同样是自己的文件、自己的 RPC（`shared_plans` 那三个
    // 函数），不往 PlanRepository 里挤。
    val sharedPlanStore = remember {
        SharedPlanStore(CommunityClient(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) }))
    }
    val hyperOSCatalogStore = remember {
        HyperOSCatalogStore(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    // 电池健康：解析结果上传与历史记录，走边缘 `/api/v1/battery-reports`，身份是同一个 token。
    val batteryHealthStore = remember {
        BatteryHealthStore(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    // 设备标识不可用（空/全零/全 F）且还没设密码：启动就弹一次密码框。
    // 只弹一次、可关：关掉之后本次运行不再打扰，个人页那条红字（以及那一行）仍然留着。
    val passwordNeededHint = stringResource(Res.string.pf_recovery_need)
    var showPasswordPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(deps) {
        if (!deps.platform.deviceKeyIsStable() && deps.platform.recoveryCode().isBlank()) {
            showPasswordPrompt = true
        }
    }
    val handler = deps.handler
    val platform = deps.platform
    val appListViewModel: AppListViewModel = viewModel {
        AppListViewModel(
            handler,
            deps.bloatRepository,
            deps.packageTelemetry,
            deps.history,
            deps.settings,
            deps.appListSnapshot,
        )
    }
    val settingsViewModel: SettingsViewModel = viewModel {
        SettingsViewModel(
            deps.settings,
            deps.packageTelemetry,
            communityRepository,
            deps.platform.deviceKey(),
            { deps.handler.deviceProfile() },
            { deps.handler.privilegeKind.wire },
            // ANDROID_ID 随登录上报：别人的主页要能看见它，才能判断两台手机是不是共了设备键。
            deps.platform.androidId(),
            // 恢复码的那份公共目录副本：读它只为了显示「已设置 / 未设置」，写它是给用户留一份抄得回来的。
            { deps.platform.recoveryCode() },
            { code -> deps.platform.saveRecoveryCode(code) },
            // 更新通道的公共目录副本：清数据后用它把用户之前选的通道读回来。
            { channel -> deps.platform.saveUpdateChannel(channel) },
            {
                platform.showMessage(getString(Res.string.bloat_list_refresh_checking))
                val updated = appListViewModel.refreshBloatNow()
                platform.showMessage(
                    getString(
                        if (updated) Res.string.bloat_list_refresh_updated
                        else Res.string.bloat_list_refresh_up_to_date
                    )
                )
            },
        )
    }
    // token 是聊天实时连接和页面身份快照的一部分：token 轮换而号码没变时，也必须重建连接和页面，
    // 否则 WebSocket 会继续按旧 token 收另一个号的广播。
    val identityToken by settingsViewModel.identityToken.collectAsStateWithLifecycle()
    val identityUserIdNow by settingsViewModel.identityUserId.collectAsStateWithLifecycle()
    val writtenIdentity = remember(identityToken, identityUserIdNow) {
        Identity(identityToken, identityUserIdNow)
    }
    LaunchedEffect(identityToken, identityUserIdNow) {
        runCatching { DeviceIdentity.current(deps.settings) }
    }
    // 实时聊天：服务端在 messages 上挂的 INSERT 触发器往 `chat:<会话号>` 广播一声，这里订阅它。
    // 只走边缘（Durable Object 广播）；网页版没有 websocket 引擎，构造得出来但连不上，聊天页会退回轮询。
    val chatLive: ChatLiveSource? = remember(identityToken) {
        runCatching {
            ChatEdgeLiveSource(token = { DeviceIdentity.ensure(deps.settings) })
        }.getOrNull()
    }
    // 消息列表的实时通道：一个用户一条全局连接，服务端按会话成员过滤；断线仍由列表轮询兜底。
    val chatListLive: ChatListLiveSource? = remember(identityToken) {
        runCatching {
            ChatEdgeListSource(token = { DeviceIdentity.ensure(deps.settings) })
        }.getOrNull()
    }
    if (showPasswordPrompt) {
        PasswordDialog(
            androidId = deps.platform.androidId(),
            onDismiss = { showPasswordPrompt = false },
            onSet = { code -> settingsViewModel.setRecoveryCode(code) },
            onRestore = { code -> settingsViewModel.restoreWithRecoveryCode(code) },
            reason = passwordNeededHint,
        )
    }
    val themeAccent by settingsViewModel.themeAccent.collectAsStateWithLifecycle()
    val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    // 主题页的另外四件（纯黑、字体、字号）在 `CantaTheme` 那一层整棵树生效，理由同界面语言。
    val pureBlackMode by settingsViewModel.pureBlackMode.collectAsStateWithLifecycle()
    val colorStyle by settingsViewModel.colorStyle.collectAsStateWithLifecycle()
    val customAccent by settingsViewModel.customAccent.collectAsStateWithLifecycle()
    val followSystemAccent by settingsViewModel.followSystemAccent.collectAsStateWithLifecycle()
    // 系统动态取色只在 Android 12+ 有；读不到时 `resolveAccent` 会退回默认蓝，不会给一片黑。
    val systemAccent = remember { deps.platform.systemAccentArgb() }
    val accentChoice = remember(themeAccent, customAccent, followSystemAccent, systemAccent) {
        resolveAccent(themeAccent, customAccent, followSystemAccent, systemAccent)
    }
    val fontFamilyName by settingsViewModel.fontFamily.collectAsStateWithLifecycle()
    val textScalePercent by settingsViewModel.textScalePercent.collectAsStateWithLifecycle()
    val customTextScale by settingsViewModel.customTextScale.collectAsStateWithLifecycle()
    // 点赞提示音：开关在主题页，出厂关。这里把它读成一份进程级的状态（见 [LikeSoundGate]），
    // 四处点赞按钮只管调 play()，不必各自把设置传到最深一层。
    val likeSoundEnabled by settingsViewModel.likeSound.collectAsStateWithLifecycle()
    LaunchedEffect(likeSoundEnabled) { LikeSoundGate.enabled = likeSoundEnabled }
    // 界面语言：空串 = 跟随系统。它与主题同一层生效（见 `CantaTheme`），换语言等于整页按新语言重画。
    val appLanguage by settingsViewModel.appLanguage.collectAsStateWithLifecycle()

    // The start-up lock: both halves are null until the store has been read, so an install with a
    // lock never shows the app list for a frame. Once read, a usable pair keeps the question over
    // everything until its date is typed — and again every time the app is left, which is what
    // "打开软件要先回答问题" means to the person who set it.
    val lockQuestion by settingsViewModel.launchQuestion.collectAsStateWithLifecycle()
    val lockAnswer by settingsViewModel.launchAnswer.collectAsStateWithLifecycle()
    val unlocked by settingsViewModel.sessionUnlocked.collectAsStateWithLifecycle()
    val learningModeEnabled by settingsViewModel.learningModeEnabled.collectAsStateWithLifecycle()
    val learningModeAtLaunch = remember { deps.settings.learningModeEnabledNow }
    val learningReminderScope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        settingsViewModel.markSessionLocked()
    }

    // ---------------------------------------------------------------- 封号闸门（离线生效）
    //
    // 后端那一层（`private.canta_bans`）拦的是写入；"打不开"这件事只能靠本机记着。所以每次启动：
    //   1. 拿本机这份档案（`AppSettingsProto.banRecord`）跟这台机器的 token / 设备指纹对一下，命中就
    //      整页停在 [BannedScreen]，**一个请求都不发**——断网、换 SIM、清缓存都绕不过去；
    //   2. 联网且身份已知时问一次 `ban_status`：问到了就把理由/身份号/时间补进档案，或者（解封了）
    //      把档案清掉；问不到就什么都不做，已经生效的档案继续生效。
    val banRaw by settingsViewModel.banRecord.collectAsStateWithLifecycle()
    val ban = remember(banRaw) { decodeBan(banRaw) }
    val deviceKeyNow = remember { deps.platform.deviceKey() }
    val banHit = ban?.takeIf { it.matches(writtenIdentity.token, deviceKeyNow) }
    LaunchedEffect(writtenIdentity.token, banRaw) {
        val token = writtenIdentity.token
        if (token.isEmpty()) return@LaunchedEffect
        val status = communityRepository.banStatus(token, deviceKeyNow) ?: return@LaunchedEffect
        if (status.banned) {
            val fresh = encodeBan(
                BanRecord(
                    token = status.token.ifEmpty { token },
                    deviceKey = status.deviceKey.ifEmpty { deviceKeyNow },
                    userId = status.userId,
                    name = status.name,
                    reason = status.reason,
                    at = status.at,
                ),
            )
            if (fresh != banRaw) deps.settings.setBanRecord(fresh)
        } else if (banRaw.isNotEmpty()) {
            // 后端说没封：解封了。清掉档案，下一次启动就正常进页面。
            deps.settings.setBanRecord("")
        }
    }

    // 社区里被别人封掉的那几个号（[BannedUsers]）：只用来给他们的头像盖戳、把评论与方案码住。
    // 与上面那份"本机被封"的档案是两回事，也不影响任何请求——没拉到就只是先不盖戳。
    LaunchedEffect(Unit) {
        BannedUsers.refresh(communityRepository)
    }

    val systemDark = isSystemInDarkTheme()
    val themeModeNow = FlThemeMode.ofStored(themeMode)
    // 「跟随时间」：进这一页时按钟点定一次，之后一分钟看一次表——19:00 那一刻正开着应用的人
    // 不用重启才等到深色。只在 Auto 时才起这个循环，别的模式一次都不跑。
    var timedDark by remember { mutableStateOf(isNightNow()) }
    LaunchedEffect(themeModeNow) {
        if (themeModeNow != FlThemeMode.Auto) return@LaunchedEffect
        while (true) {
            timedDark = isNightNow()
            delay(60_000)
        }
    }
    val darkTheme = when (themeModeNow) {
        FlThemeMode.Light -> false
        FlThemeMode.Dark -> true
        FlThemeMode.System -> systemDark
        FlThemeMode.Auto -> timedDark
    }
    CantaTheme(
        darkTheme = darkTheme,
        accentColor = accentChoice.color,
        appLocale = appLanguage.ifBlank { null },
        pureBlack = pureBlackMode,
        colorStyle = FlColorStyle.ofStored(colorStyle),
        fontFamily = FlFontFamily.ofStored(fontFamilyName),
        // 跟随时给 null：那一档的倍数由系统无障碍字号自己决定，这里不再乘一遍。
        textScale = if (customTextScale) textScaleOf(textScalePercent) else null,
    ) {
        // 系统栏（状态栏 / 导航栏）的底色跟着页面背景走。`enableEdgeToEdge()` 能让内容画到系统栏
        // 底下时这一步看不出来；但小米 / 澎湃这类 ROM 在「经典导航键」（三键导航）下不让应用铺
        // 过去，系统自己给那两条填色，于是浅色页面上看着是上下各一条黑框（群里 pmkarl 报的
        // 「经典导航键模式下的黑框」/「小米14上下都有黑框」）。系统既然不给铺，就让它的颜色等于
        // 页面底色。桌面 / 网页没有系统栏，平台侧是空实现。
        val background = MaterialTheme.colorScheme.background
        SideEffect {
            deps.platform.followSystemBarColor(
                backgroundArgb = background.toArgb().toLong() and 0xFFFFFFFFFFL,
                lightBars = background.luminance() > 0.5f,
            )
        }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // Plain locals, so the two are smart-cast together: a delegated property is not.
            val question = lockQuestion
            val answer = lockAnswer
            Box(modifier = Modifier.fillMaxSize()) {
                val bannedNow = banHit
                if (bannedNow != null) {
                    // 封号页 **代替** 导航，而不是盖在它上面：一个不许进去的应用，不该在底下还把
                    // 页面、轮询、上报都跑起来（那正是"封了号却还在给别人刷数据"）。
                    val bannedGroupCopied = stringResource(Res.string.ca_group_copied)
                    BannedScreen(
                        record = bannedNow,
                        contact = BAN_APPEAL_CONTACT,
                        onCopyContact = {
                            deps.platform.copyToClipboard(BAN_APPEAL_CONTACT)
                            deps.platform.showMessage(bannedGroupCopied)
                        },
                        onExit = closeApp,
                    )
                } else if (learningModeAtLaunch && learningModeEnabled) {
                    LanguageLearningScreen(
                        storage = deps.learningStorage,
                        onNavigateBack = null,
                        onDisableLearningMode = {
                            settingsViewModel.saveLearningModeEnabled(false)
                            platform.scheduleLearningReminder(false, "")
                        },
                        onReminderChange = { enabled, time ->
                            if (!enabled) {
                                platform.scheduleLearningReminder(false, time)
                            } else if (platform.canRequestNotify && !platform.canNotify()) {
                                learningReminderScope.launch {
                                    val granted = platform.requestNotifyPermission()
                                    if (granted || platform.canNotify()) {
                                        platform.scheduleLearningReminder(true, time)
                                    } else {
                                        platform.scheduleLearningReminder(false, time)
                                        platform.showMessage("未允许通知权限；请在系统设置中允许 UniCanta 发送提醒。")
                                    }
                                }
                            } else {
                                platform.scheduleLearningReminder(true, time)
                            }
                        },
                    )
                } else if (question != null && answer != null) {
                    // A pair that is not a question this build knows plus a real date — a file
                    // edited by hand, a retired format — is ignored instead of becoming a question
                    // nobody could answer: the one mistake this lock must never make is locking
                    // the owner out for good.
                    val gate = launchGateOf(question, answer)
                    // Composed only once the store has answered: before that there is nothing
                    // worth drawing, and the alternative is a flash of the app list under the
                    // question.
                    key(identityToken) {
                        CantaNavigation(
                            deps,
                            closeApp,
                            crashReports,
                            communityRepository,
                            socialRepository,
                            settingsViewModel,
                            chatLive,
                            chatListLive,
                            handler = handler,
                            platform = platform,
                            appListViewModel = appListViewModel,
                            cdkStore = cdkStore,
                            postStore = postStore,
                            sponsorStore = sponsorStore,
                            titleStore = titleStore,
                            promotionAmbassadorStore = promotionAmbassadorStore,
                            sharedPlanStore = sharedPlanStore,
                            hyperOSCatalogStore = hyperOSCatalogStore,
                            batteryHealthStore = batteryHealthStore,
                            discoverySurveyStore = discoverySurveyStore,
                            writtenIdentity = writtenIdentity,
                        )
                    }
                    // The lock is a cover rather than a replacement. Drawn over the pages, it
                    // keeps their state and their side effects — the telemetry flush on the way
                    // out, the one look at the update feed — alive; swapping the navigation out and
                    // back would throw the back stack away and cancel the work that was running.
                    if (gate != null && !unlocked) {
                        LaunchLockScreen(gate = gate, onUnlock = { settingsViewModel.markSessionUnlocked() })
                    }
                }
            }
        }
    }
}

@Composable
private fun CantaNavigation(
    deps: CantaAppDependencies,
    closeApp: () -> Unit,
    crashReports: CrashReportStore?,
    communityRepository: PlanRepository,
    socialRepository: SocialRepository,
    settingsViewModel: SettingsViewModel,
    /** 实时聊天的那条订阅；null 表示这一侧没有（网页版），聊天页会退回轮询。 */
    chatLive: ChatLiveSource?,
    /** 消息列表的实时通道；null 时列表仍按 60 秒轮询。 */
    chatListLive: ChatListLiveSource?,
    handler: CantaHandler,
    platform: CantaPlatform,
    appListViewModel: AppListViewModel,
    /**
     * CDK 兑换中心与帖子页的两个仓储。
     *
     * 它们在 [CantaApp] 那一层 `remember` 出来（各自一个 `CommunityClient` + `HttpClient`），
     * 这里必须当参数接进来：`CantaNavigation` 是另一个函数，看不到外层的局部变量——上一版直接
     * 在这里写 `cdkStore` 就是"跨作用域引用"，编不过。
     */
    cdkStore: CdkStore,
    postStore: PostStore,
    /** 赞助榜（贡献值那一栏）的数据层：构造理由与 [cdkStore] 相同。 */
    sponsorStore: SponsorStore,
    /** 称号页的数据层：一次只读调用，构造理由同上。 */
    titleStore: TitleStore,
    promotionAmbassadorStore: PromotionAmbassadorStore,
    /** 分享方案页的数据层：构造理由与 [cdkStore] 相同（在 [CantaApp] 里 remember，这个函数看不到）。 */
    sharedPlanStore: SharedPlanStore,
    hyperOSCatalogStore: HyperOSCatalogStore,
    /** 电池健康页的数据层：构造理由与 [cdkStore] 相同。 */
    batteryHealthStore: BatteryHealthStore,
    /** 匿名一次性来源调研；构造理由与 [cdkStore] 相同。 */
    discoverySurveyStore: DiscoverySurveyStore,
    /**
     * 预热出来的身份，给「我的头像」兜底用（见那边的 `shownAvatarUrl`）。
     *
     * 必须当参数传进来，理由与上面 [cdkStore] 那条注释一样：`writtenIdentity` 是
     * [CantaApp] 里的局部 `var`，这个函数看不到它。2026-11-26 那版就是直接在这里写
     * `writtenIdentity.owner`，于是 `Unresolved reference 'writtenIdentity'`，开发版连红两次。
     */
    writtenIdentity: Identity,
) {
    // 导出恢复脚本的结果提示：拼在协程里，先在这里取好。
    val airportAuthEnabled by settingsViewModel.airportAuthEnabled.collectAsStateWithLifecycle()
    val airportAuthPasswordVerifier by settingsViewModel.airportAuthPasswordVerifier.collectAsStateWithLifecycle()
    val airportAuthMethodSetting by settingsViewModel.airportAuthMethod.collectAsStateWithLifecycle()
    val selectedAirportAuthMethod = airportAuthMethodOf(airportAuthMethodSetting, airportAuthPasswordVerifier)
    val airportAuthTitle = stringResource(Res.string.airport_auth_title)
    val airportAuthSubtitle = stringResource(Res.string.airport_auth_subtitle)
    var airportPasswordDialogShown by remember { mutableStateOf(false) }
    var pendingAirportOpen by remember { mutableStateOf<(() -> Unit)?>(null) }
    val txtRxDoneAll = stringResource(Res.string.rx_done_all)
    val txtRxDoneN = stringResource(Res.string.rx_done_n)
    val txtRxDoneEmpty = stringResource(Res.string.rx_done_empty)
    val txtRxSaved = stringResource(Res.string.rx_saved)
    val txtRxUnsupported = stringResource(Res.string.rx_unsupported)
    // 这些提示在协程 / 回调里用，那里读不了 stringResource，先在这里取好。
    val txtIdentityPending = stringResource(Res.string.ca_identity_pending)
    val txtInviteFailed = stringResource(Res.string.ca_invite_failed)
    val txtRemovedFromGroup = stringResource(Res.string.ca_removed_from_group)
    val txtNewMessage = stringResource(Res.string.ca_new_message)
    val txtMentioned = stringResource(Res.string.ca_mentions_you)
    val txtPreviewCard = stringResource(Res.string.ca_preview_card)
    val txtPreviewImage = stringResource(Res.string.ca_preview_image)
    val txtShareOpening = stringResource(Res.string.ca_share_opening)
    val txtDmFailed = stringResource(Res.string.ca_dm_failed)
    val txtNotifyOn = stringResource(Res.string.ca_notify_on)
    val txtNotifyOff = stringResource(Res.string.ca_notify_off)
    val txtIdentityMissing = stringResource(Res.string.ca_identity_missing)
    val txtRecordUnsynced = stringResource(Res.string.ca_record_unsynced)
    val txtRecordsSent = stringResource(Res.string.ca_records_sent)
val txtMyRecords = stringResource(Res.string.ca_my_records)
    val txtSendFailed = stringResource(Res.string.ca_send_failed)
    val txtShareCopied = stringResource(Res.string.ca_share_copied)
    val txtSkipped = stringResource(Res.string.ca_skipped)
    val txtCopied = stringResource(Res.string.ca_copied)
    // 名字 + 头像设过了没有：没设过就发不了言（评论、方案评论、修正、群聊发言都读这一份）。
    // 在这里读一次，各页共用——每页自己 `collectAsState` 也行，但那样漏接一处就是一个能被发帖的漏洞。
    val setupGate by settingsViewModel.identitySetup.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()
    val backPreview = remember { BackPreview() }

    // 「显示机型与照片」按新默认关一次（只做一次，见 `CantaSettings.applyDevicePhotoDefaultOff`）：
    // 出厂是关的，升级上来的机器里可能是开着的，这里把它对齐一次，之后尊重用户自己的选择。
    LaunchedEffect(Unit) { deps.settings.applyDevicePhotoDefaultOff() }

    val mainViewModel: MainViewModel = viewModel { MainViewModel(handler, platform, deps.settings, appListViewModel) }
    // User-partitioned operation history follows whichever Android user currently owns the handler.
    LaunchedEffect(handler.privilegeKind) { deps.history.selectUser(handler.selectedUserId) }

    // Hoisted so preset-applying (below) knows which tab is showing.
    //
    // 停在哪个 tab 也落盘：回到应用页还是上次那一格（已安装/记录/未安装/已停用），
    // 不是每次都先落在第一格再自己点回去。
    //
    // **冷启动只恢复「已安装」「记录」两格**：这两格是"看东西"的地方，回来接着看是好事；
    // 「未安装」「已停用」是收容页——上次滑到那里、下次一打开就落在那里，看起来就像列表坏了、
    // 应用全被停用了（2026-12-03 用户报的「应用页面打开就是已停用页面」正是这个）。
    // 落盘那一份照旧每次都写，只在读的时候把收容页折回「已安装」。
    val savedAppsTab = remember {
        val stored = ScreenCache.get<AppsTabMemory>(APPS_TAB_MEMORY)?.index ?: 0
        val landing = AppsTab.entries.getOrNull(stored)
            ?.takeIf { it == AppsTab.INSTALLED || it == AppsTab.RECORDS }
            ?: AppsTab.INSTALLED
        AppsTab.entries.indexOf(landing)
    }
    val pagerState = rememberPagerState(
        initialPage = savedAppsTab.coerceIn(0, AppsTab.entries.lastIndex),
        pageCount = { AppsTab.entries.size },
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page -> ScreenCache.put(APPS_TAB_MEMORY, AppsTabMemory(page)) }
    }
    // The records tab shows no app list, so a preset applied from there falls back to installed.
    val selectedAppsType = AppsTab.entries[pagerState.currentPage].appsType ?: AppsType.INSTALLED

    // Send queued analytics when the app goes to the background.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        coroutineScope.launch { deps.telemetry.flush() }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(platform) {
        platform.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // A release found at start-up is downloaded without asking; the install runs as soon as the
    // download is done, unless the about page's switch asks for a confirmation first (it is off
    // by default).
    val autoInstallUpdates by settingsViewModel.autoInstallUpdates.collectAsStateWithLifecycle()
    val updateChannel by settingsViewModel.updateChannel.collectAsStateWithLifecycle()
    val skippedAutoInstall by settingsViewModel.skippedAutoInstallVersion.collectAsStateWithLifecycle()
    // 自己设的头像直链：个人页和「我的」那张身份卡都读它，所以在这里收一次，
    // 换完头像两处一起变。空串 = 本机没有记录（没设过，或者刚清完应用数据），
    // 这时**不能**直接画首字母——真正的地址由下面的 [shownAvatarUrl] 按身份号推出来。
    val myAvatarUrl by settingsViewModel.avatarUrl.collectAsStateWithLifecycle()
    // 这张照片的地址：存着就用存着的，存着的是空串（从没设过，或者刚清完应用数据）就按身份号
    // 从图床推出来（见 `personAvatarUrl`）。为什么非要推：后端没有头像列，图床上的对象名是固定的
    // `unicanta/头像/<身份号>.jpg`，所以**这个人有没有头像，图床自己答得上来**；设置里那条直链
    // 只是本机的一个缓存。以前只读那条缓存，清一次数据就把自己那张照片弄丢了——头像明明还在图床上。
    // 真没设过的人这条地址是 404，`UserAvatar` 会记一笔并退回名字首字，代价只是多一次询问。
    // 身份号是异步读的（`writtenIdentity` 是上面那次预热存下来的结果），读到之后这一串才有意义。
    //
    // 注意这里必须是**局部变量的普通赋值**（`remember` 里算出值），
    // 不能写成 `val x: String get() = ...`：自定义 getter 只允许出现在类/对象的成员上，
    // 写在 Composable 函数体里编译器给的是
    // 「Unresolved reference 'get'」+「Variable expected」+ 下游两处
    // 「Variable 'shownAvatarUrl' must be initialized」——2026-11-26 开发版就是这么红的。
    //
    // 用 `remember` 而不是每次重组现算：`personAvatarUrl(...)` 会拼字符串，
    // 输入（`myAvatarUrl`、身份号）变了才该重算。
    //
    // 身份号有两份来源：启动预热那次的结果（[writtenIdentity]），以及存储里的 `identityUserId`。
    // **以后者为准**：预热那次可能跑在 `identify()` 回来之前（刚清完应用数据就是这样），那时它还是
    // 空的，只靠它这张照片就一直是首字母；而 `identityUserId` 是绑好身份之后由存储推上来的活值。
    val myOwner by settingsViewModel.identityUserId.collectAsStateWithLifecycle()
    val shownAvatarUrl: String = remember(myAvatarUrl, myOwner, writtenIdentity) {
        val owner = if (myOwner > 0L) myOwner.toString() else writtenIdentity.owner
        myAvatarUrl.trim().ifEmpty { personAvatarUrl(owner) }
    }
    /**
     * 更新只接线一次：启动时那条自动下载和「关于」页的手点，用的是同一份实现、同一个状态。
     * 进程级实例让切后台或旋转屏幕重建 Activity 时，正在跑的下载和重试不被取消。
     */
    val updateCenter = remember {
        UpdateCenter.sharedInstance(
            platform = platform,
            settings = deps.settings,
            telemetry = deps.packageTelemetry,
            client = deps.httpClient,
        )
    }

    // The poll below only asks while the app is visible: in the background nobody is reading the
    // answer, and a check every half minute is a request the person never asked for.
    var appVisible by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appVisible = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { appVisible = false }

    // ---------------------------------------------------------------- 新消息的通知栏提醒
    //
    // 这一段的边界要先说清：它只在**进程还活着**的时候有用。消息是下面那个后台轮询问出来的，
    // 轮询是协程，协程活在进程里；App 被系统回收之后没有任何东西在跑，也就没有人在那一刻调用
    // 通知栏。真正的后台推送要 FCM 或者一条常驻长连接，这一轮不做，所以这里也不假装做了——
    // 被杀掉就是没有通知，直到人再次打开 App 为止。
    //
    // 为什么不复用上面那个 60 秒的未读计数：那一个只在四个带数字的页面上跑，而且它手里只有
    // 一个「一共几条」的总数，说不出「哪个会话来了几条」。人从聊天页退到后台的时候，正好是
    // 那一处不跑、而这条通知最该来的时候。
    val muteChatNotices by settingsViewModel.muteChatNotices.collectAsStateWithLifecycle()

    // 点通知进来的：把会话号交给导航。冷启动那一条由入口先存着（进程刚起来时还没人在听），
    // 这里第一次收集时补发，之后才是后续的推送。
    LaunchedEffect(navController) {
        platform.chatIntents.collect { conversation ->
            navController.navigate(Screen.Chat.routeFor(conversation)) { launchSingleTop = true }
        }
    }

    // 点群邀请链接（`unicanta://group/<code>`）进来的：入群，然后直接进那个群。
    //
    // 入群要身份（后端既认 token、也认自报的号码），而冷启动时本地设置还没读出来，第一帧的 owner
    // 是空串。这条链接只来一次事件，不能靠「等 owner 变了再重试」——那次事件已经消费掉了。
    // 所以在这里原地等一小会儿（最多三秒）：等到了再发，等不到就直说，别拿空身份去问后端。
    LaunchedEffect(navController) {
        platform.groupInviteCodes.collect { code ->
            var owner = ""
            var waited = 0
            while (owner.isEmpty() && waited < 20) {
                val identity = DeviceIdentity.current(deps.settings)
                owner = identity.owner.ifEmpty { identity.token }
                if (owner.isEmpty()) {
                    delay(150)
                    waited += 1
                }
            }
            if (owner.isEmpty()) {
                platform.showMessage(txtIdentityPending)
                return@collect
            }
            // 后端幂等：本来就在群里也返回同一个会话号，所以点两次不会变成"进不去"。
            val joined = runCatching { socialRepository.joinByInvite(owner, code) }.getOrNull()
            if (joined != null) {
                navController.navigate(Screen.Chat.routeFor(joined)) { launchSingleTop = true }
            } else {
                platform.showMessage(txtInviteFailed)
            }
        }
    }

    // 回到前台就把通知栏上的聊天提醒收掉：人已经在看着 app 了，那几条没有意义。
    LaunchedEffect(appVisible) {
        if (appVisible) platform.clearChatNotices()
    }

    // 后台消息用 WorkManager 的 ChatNoticeWorker 定期检查，不再启动前台服务：
    // 前台服务在 Android 上必然带一条常驻通知，即使渠道是 IMPORTANCE_NONE 也会被系统提到 LOW。
    // 这里只把旧的 ChatNoticeService 停掉，保证升级后打开软件不再残留「后台消息提醒」。
    LaunchedEffect(appVisible, muteChatNotices) {
        platform.setChatNoticeForeground(appVisible)
        platform.stopChatNoticeService()
    }

    LaunchedEffect(appVisible, muteChatNotices, chatListLive) {
        // 只在后台、且开关是开的时候跑。开关默认就是开的（proto 存的是"静音"）。
        if (appVisible || muteChatNotices) return@LaunchedEffect
        // 弹不出来的设备就别轮询了。权限要人自己去设置里开，而绝大多数人不会去开——         // 对他们来说这个循环一分钟一次请求，只换来一个被系统丢掉的 notify，纯属白耗电和流量。
        // 权限是在设置页给的，那一刻 app 可见，回前台会让本 effect 以新的 key 重启，所以
        // 这里只看一次不会漏掉"中途给了权限"的情况。
        if (!platform.canNotify()) return@LaunchedEffect
        // 基线：上一次看到的「每个会话几条未读」。第一圈只记不弹——否则一退到后台就会把此前
        // 积攒的未读一口气补成一屏通知，那不是提醒，是把历史重播一遍。
        var baseline: Map<Long, Int>? = null
        val wake = Channel<Unit>(Channel.CONFLATED)
        // 进程还活着时，实时通道收到「哪个会话有新消息」就立刻查一次；60 秒只是兜底。
        launch {
            runCatching {
                chatListLive?.updates()?.collect { event ->
                    if (event is ChatListLiveEvent.Changed) wake.trySend(Unit)
                }
            }
        }
        launch {
            while (true) {
                delay(CHAT_NOTICE_POLL_MILLIS)
                wake.trySend(Unit)
            }
        }
        // 第一圈先建立基线，不弹通知。
        wake.trySend(Unit)
        for (ignored in wake) {
            val identity = DeviceIdentity.current(deps.settings)
            val owner = identity.owner.ifEmpty { identity.token }
            if (owner.isNotEmpty()) {
                val conversations = runCatching { socialRepository.conversationsFor(owner) }.getOrNull()
                if (conversations != null) {
                    baseline?.let { before ->
                        for (conversation in conversations) {
                            // 只有数字往上走才算「来了新的」。同一个数字反复看到不弹，这就是
                            // 同一条消息不会连弹三次的第一层；第二层在平台那一侧——通知 id 用
                            // 会话号，同一会话的提醒互相覆盖而不是堆成一列。
                            if (conversation.unread > (before[conversation.id] ?: 0)) {
                                val who = conversation.title
                                    .ifBlank { conversation.peerName }
                                    .ifBlank { txtNewMessage }
                                platform.notifyChat(
                                    conversationId = conversation.id,
                                    // 被点名和群里闲聊不是一回事：标题直接写「某某 @了你」，
                                    // 正文仍是那条消息的摘要。判断在后端（last_mentions_me），
                                    // 客户端只管照说的写。
                                    title = if (conversation.lastMentionsMe) txtMentioned.replace("%1\$s", who) else who,
                                    body = noticeBody(conversation.lastBody, txtNewMessage, txtPreviewCard, txtPreviewImage),
                                    unread = conversation.unread,
                                )
                            }
                        }
                    }
                    baseline = conversations.associate { it.id to it.unread }
                }
            }
        }
    }

    LaunchedEffect(autoInstallUpdates, updateChannel, skippedAutoInstall) {
        if (!autoInstallUpdates || updateChannel == null) return@LaunchedEffect
        // 自动下载属于「自动下载更新」这个开关本身，稳定版与开发版一视同仁。
        // 没拨过开关时，开关的默认值按通道取（稳定版开、开发版关），见 CantaSettings。
        // `updateChannel` 仍是这个 effect 的 key：换了通道就重新进一次。
        // F-Droid signs its own builds; downloading this repo's APK over one of them cannot work.
        if (platform.isInstalledFromFdroid()) return@LaunchedEffect

        // One look at start-up misses every release published while the app stays open, so the
        // check repeats for the rest of the session — a person who keeps the app running in the
        // background is exactly the one who wants the new build without a restart. The poll reads
        // the release page, not the API: half a minute cannot spend the anonymous quota the about
        // page needs for a clean answer. A failing poll says nothing, because the next one is the
        // retry; a poll that found a build stops the loop, since asking again cannot make the APK
        // that is already here fresher.
        // 已经提醒过「自动装不上」的版本：只 toast 一次，别每轮轮询都说一遍。
        val warnedSkipped = mutableSetOf<String>()
        LogUtils.i(LogUtils.UPDATE_TAG, "启动自动更新：开始轮询（每 ${UPDATE_CHECK_INTERVAL_MILLIS} ms）")
        while (true) {
            if (appVisible) {
                // The download lives in the process-scoped UpdateCenter. Recreating the Activity
                // must not cancel it by starting the same release again from this polling effect.
                val currentUpdate = updateCenter.state
                if (currentUpdate !is UpdateState.Idle &&
                    currentUpdate !is UpdateState.Latest &&
                    currentUpdate !is UpdateState.Failed &&
                    currentUpdate !is UpdateState.FailedWith
                ) {
                    delay(UPDATE_CHECK_INTERVAL_MILLIS)
                    continue
                }
                // 读法只有一份（UpdateCenter.poll）：读发布页、失败吞掉；关于页也用同一份状态。
                val release = updateCenter.poll()
                if (release != null && release.isNewerThanInstalled()) {
                    val label = updateLabel(release)
                    LogUtils.i(LogUtils.UPDATE_TAG, "启动轮询发现新版本：$label")
                    // This exact build already failed to install on its own. Another download and
                    // another "正在安装" would be the loop this mark exists to break: say it once,
                    // point at the page that can still do it by hand, and stop asking.
                    if (label == skippedAutoInstall) {
                        // 这一版自动装过、没装上：说一句就够，别在底部再压一条横幅。
                        // **但不能 `return`**：那会让这个 LaunchedEffect 整轮结束，之后整个会话
                        // 都不再查更新——用户装不上这一版，就再也收不到"下一版已经好了"的提示，
                        // 只能自己隔几天点一次关于页。这里说完继续轮询，下一版会正常下载。
                        if (!warnedSkipped.contains(label)) {
                            warnedSkipped += label
                            coroutineScope.launch {
                                platform.showMessage(getString(Res.string.about_auto_install_paused, label))
                            }
                        }
                        delay(UPDATE_CHECK_INTERVAL_MILLIS)
                        continue
                    }
                    // 下载、进度、安装、留痕全在 UpdateCenter 里：它只 toast 一句「正在下载」，
                    // 并且把状态写给关于页，所以那里也看得到进度条。
                    updateCenter.startDownload(release, auto = true)
                    return@LaunchedEffect
                }
            }
            delay(UPDATE_CHECK_INTERVAL_MILLIS)
        }
    }

    // The optional pages: off by default, so the bar only leads to what everyone needs.
    val showTweaksTab by settingsViewModel.showTweaksTab.collectAsStateWithLifecycle()
    val showPostsTab by settingsViewModel.showPostsTab.collectAsStateWithLifecycle()
    val bottomBarOrder by settingsViewModel.bottomBarOrder.collectAsStateWithLifecycle()
    // 「应用推荐」与「机场」不再读 `showRecommendTab` / `showAirportTab`：两页已经整页搬出底栏，
    // 入口在「我的」页（见 [MineScreen] 的 onOpenRecommendations / onOpenResearch）。
    // 存着的两个字段留着——老安装的设置文件里那两个值不必迁移。
    // 商城那一格不再读：它已经从底栏挪到「我的」页（见 [MineScreen] 的 onOpenStore），
    // 存着的 `showStoreTab` 因此没有读者，但字段留着——老安装的设置文件里那个值不必迁移。

    // 主题页那三格的当下值：底栏形态、液态玻璃、底栏切页动画。整页重画只发生在这三格变了的时候。
    val dockedNavBar by settingsViewModel.dockedNavBar.collectAsStateWithLifecycle()
    val liquidGlass by settingsViewModel.liquidGlass.collectAsStateWithLifecycle()
    val lensSeeThrough by settingsViewModel.lensSeeThrough.collectAsStateWithLifecycle()
    val navBarOpacity by settingsViewModel.navBarOpacity.collectAsStateWithLifecycle()
    val dockAppearance = DockAppearance(
        glass = FlGlass.ofStored(liquidGlass),
        lensSeeThrough = lensSeeThrough,
        barAlpha = if (navBarOpacity > 0) navBarOpacity.coerceIn(20, 100) / 100f else null,
    )
    val tabAnimation by settingsViewModel.tabAnimation.collectAsStateWithLifecycle()
    val backAnimation by settingsViewModel.backAnimation.collectAsStateWithLifecycle()

    // Null until the stored settings have loaded, so the wrong screen never flashes.
    val onboardingVersion by settingsViewModel.onboardingVersion.collectAsStateWithLifecycle()
    val storedOnboardingVersion = onboardingVersion ?: return

    // 新获得的称号在启动后弹一次揭示动画；已经看过的那份会记进本地缓存。
    if (storedOnboardingVersion >= CURRENT_ONBOARDING_VERSION) {
        TitleUnlockWatcher(store = titleStore, owner = writtenIdentity.owner)
    }

    // Fixed at first composition: finishing onboarding navigates explicitly.
    val startDestination = remember {
        if (storedOnboardingVersion >= CURRENT_ONBOARDING_VERSION) Screen.Main.route else Screen.Onboarding.route
    }

    // 下载完了等一句话（「安装前确认」开着才这样）：自动和手动共用这一个对话框。
    updateCenter.pendingConfirm?.let { ready ->
        AlertDialog(
            onDismissRequest = { updateCenter.postponePending() },
            title = { Text(stringResource(Res.string.about_install_title, ready.version)) },
            text = { Text(stringResource(Res.string.about_install_message)) },
            confirmButton = {
                TextButton(onClick = { updateCenter.confirmPending() }) {
                    Text(stringResource(Res.string.about_install_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { updateCenter.postponePending() }) {
                    Text(stringResource(Res.string.about_install_cancel))
                }
            },
        )
    }

    val currentEntry = navController.currentBackStackEntryAsState().value
    val currentRoute = currentEntry?.destination?.route
    val research = rememberResearchAccess(deps.httpClient, writtenIdentity, currentRoute, appVisible, deps.settings)
    val openResearchAirport: () -> Unit = {
        val openAirport: () -> Unit = {
            navController.navigate(Screen.Airports.route) { launchSingleTop = true }
        }
        if (!airportAuthEnabled) {
            openAirport()
        } else if (selectedAirportAuthMethod == AirportAuthMethod.Biometric &&
            platform.supportsSecureBiometricAuthentication
        ) {
            platform.requireBiometric(airportAuthTitle, airportAuthSubtitle, onSuccess = openAirport)
        } else {
            pendingAirportOpen = openAirport
            airportPasswordDialogShown = true
        }
    }

    val discoverySurveySeen by deps.settings.discoverySurveySeenFlow.collectAsStateWithLifecycle(false)
    val discoverySurveyPendingSource by deps.settings.discoverySurveyPendingSourceFlow.collectAsStateWithLifecycle("")
    val discoverySurveyPendingLink by deps.settings.discoverySurveyPendingLinkFlow.collectAsStateWithLifecycle("")
    val discoverySurveyPendingId by deps.settings.discoverySurveyPendingIdFlow.collectAsStateWithLifecycle("")
    var discoverySurveyShownThisRun by remember { mutableStateOf(false) }
    var discoverySurveyCompleting by remember { mutableStateOf(false) }
    val discoverySurveyThanks = stringResource(Res.string.discovery_survey_thanks)
    val finishDiscoverySurvey = { source: String, link: String ->
        if (!discoverySurveyCompleting) {
            discoverySurveyCompleting = true
            val id = DiscoverySurveyStore.newSubmissionId()
            coroutineScope.launch {
                if (deps.settings.setDiscoverySurveyAnswer(source, link, id)) {
                    discoverySurveyShownThisRun = false
                    if (source != "skipped") platform.showMessage(discoverySurveyThanks)
                } else {
                    discoverySurveyCompleting = false
                }
            }
        }
    }

    // A saved answer is retried after the next launch until D1 confirms it. The payload stores no
    // account or device identifier, only the answer and an opaque id for idempotent retries.
    LaunchedEffect(discoverySurveyPendingSource, discoverySurveyPendingLink, discoverySurveyPendingId) {
        if (discoverySurveyPendingSource.isBlank() || discoverySurveyPendingId.isBlank()) return@LaunchedEffect
        if (discoverySurveyStore.submit(discoverySurveyPendingSource, discoverySurveyPendingLink, discoverySurveyPendingId)) {
            deps.settings.clearDiscoverySurveyPending()
        }
    }

    LaunchedEffect(discoverySurveySeen, currentRoute) {
        if (!discoverySurveySeen && currentRoute == Screen.Main.route) {
            delay(1_200)
            discoverySurveyShownThisRun = true
        }
    }

    // First-run spotlight tours: both live at the app root so the dim layer covers the bottom bar.
    val mainGuideSeen by settingsViewModel.mainGuideSeen.collectAsStateWithLifecycle()
    val planGuideSeen by settingsViewModel.planGuideSeen.collectAsStateWithLifecycle()
    val disabledTabSeen by settingsViewModel.disabledTabNoticeSeen.collectAsStateWithLifecycle()
    val disabledTabIndex = AppsTab.entries.indexOf(AppsTab.DISABLED)
    val guideAnchors = remember { MainGuideAnchors() }
    val planAnchors = remember { PlanGuideAnchors() }
    var guideStep by rememberSaveable { mutableIntStateOf(0) }
    var guideActive by rememberSaveable { mutableStateOf(false) }
    var planGuideStep by rememberSaveable { mutableIntStateOf(0) }
    var planGuideActive by rememberSaveable { mutableStateOf(false) }
    var disabledGuideActive by remember { mutableStateOf(false) }
    var disabledGuideSeconds by remember { mutableIntStateOf(3) }
    var fabDialogSeen by remember { mutableStateOf(false) }
    var tabPageAtGuide by remember { mutableIntStateOf(-1) }
    val hasSelection = appListViewModel.selectedApps.isNotEmpty()
    val currentDialog = mainViewModel.dialog
    val finishMainGuide = {
        guideActive = false
        settingsViewModel.saveMainGuideSeen(true)
    }
    val finishPlanGuide = {
        planGuideActive = false
        settingsViewModel.savePlanGuideSeen(true)
    }
    LaunchedEffect(mainGuideSeen, currentRoute) {
        if (!mainGuideSeen && currentRoute == Screen.Main.route) {
            // Wait one beat so the first layout has reported the anchors before the overlay opens.
            delay(700)
            guideActive = true
        } else if (currentRoute != Screen.Main.route) {
            guideActive = false
        }
    }
    LaunchedEffect(planGuideSeen, currentRoute) {
        if (!planGuideSeen && currentRoute == Screen.Rules.route) {
            delay(700)
            planGuideActive = true
        } else if (currentRoute != Screen.Rules.route) {
            planGuideActive = false
        }
    }
    // The tours advance when the user actually uses the highlighted control.
    guideAnchors.onSearchClicked = {
        if (guideActive && guideStep == 0) guideStep = 1
    }
    planAnchors.onDeviceClicked = {
        if (planGuideActive && planGuideStep == 0) planGuideStep = 1
    }
    LaunchedEffect(guideActive, guideStep, hasSelection) {
        if (guideActive && guideStep == 1 && hasSelection) guideStep = 2
    }
    LaunchedEffect(guideActive, guideStep, currentDialog) {
        if (guideActive && guideStep == 2) {
            if (currentDialog != null) {
                fabDialogSeen = true
            } else if (fabDialogSeen) {
                // The confirmation dialog (uninstall / disable) was opened and closed; move on.
                fabDialogSeen = false
                guideStep = 3
            }
        } else if (guideStep != 2) {
            fabDialogSeen = false
        }
    }
    LaunchedEffect(guideActive, guideStep, pagerState.currentPage) {
        if (guideActive && guideStep == 3) {
            if (tabPageAtGuide < 0) {
                tabPageAtGuide = pagerState.currentPage
            } else if (pagerState.currentPage != tabPageAtGuide) {
                tabPageAtGuide = -1
                finishMainGuide()
            }
        } else if (guideStep != 3) {
            tabPageAtGuide = -1
        }
    }
    // 「已停用」页的说明：等用户真的切到那一格再出现，用聚光高亮那一格；不再用弹窗挡住列表。
    LaunchedEffect(currentRoute, pagerState.currentPage, disabledTabSeen) {
        if (currentRoute == Screen.Main.route &&
            pagerState.currentPage == disabledTabIndex &&
            !disabledTabSeen
        ) {
            delay(350)
            disabledGuideActive = true
        } else {
            disabledGuideActive = false
        }
    }
    LaunchedEffect(disabledGuideActive) {
        if (!disabledGuideActive) return@LaunchedEffect
        disabledGuideSeconds = 3
        while (disabledGuideSeconds > 0) {
            delay(1_000)
            disabledGuideSeconds -= 1
        }
    }

    // ── 底栏那几页的左右滑动切换 ─────────────────────────────────────────────
    // 顺序照底栏真实的样子排：设置里调过顺序、工具/帖子两格有没有点亮都算进来，跟 [bottomBarItems]
    // 用的是同一份 [AppBarSlotOrder.litFirst]。滑动只认这一份顺序，不另立一套说法。
    val tabSwipeRoutes = remember(showTweaksTab, showPostsTab, bottomBarOrder) {
        bottomBarRoutes(showTweaks = showTweaksTab, showPosts = showPostsTab, savedOrder = bottomBarOrder)
    }
    // 拖动时整页跟着挪的一小段位移。旁边那一页此刻还没被 NavHost 组合出来，跟满会露出空白底，
    // 所以只给两成、封顶 28dp：够让人看出「这一下在换页」，又不至于看见底下什么都没有。
    var tabSwipeOffset by remember { mutableFloatStateOf(0f) }
    // 这一跳是滑出来的：即便主题里「选项卡动画」选的是淡入，滑动也该是滑动——手指的方向已经
    // 说明人要看的是旁边那一页，用淡入交待这件事像画面闪了一下。过渡跑完就清掉。
    // 记的是「从哪一页、到哪一页、往哪边」一整跳：只记目标页的话，340 ms 内点按恰好落到同一页
    // 时会被误认成刚才那一下滑动，方向跟着错（见 [TabSwipeSlide]）。
    var tabSwipeSlide by remember { mutableStateOf<TabSwipeSlide?>(null) }
    LaunchedEffect(tabSwipeSlide) {
        if (tabSwipeSlide != null) {
            delay(TAB_SLIDE_MS.toLong() + 80L)
            tabSwipeSlide = null
        }
    }

    // The inbox: everything that happened to what this install wrote, counted for the red dot on
    // the app list's bar and in Settings. That is no longer "replies" alone — a heart on a comment
    // and a comment under a plan this install uploaded are the same news to the person reading it
    // — so the count comes from `inbox_summary`, one call that answers four numbers instead of
    // pulling the rows back to count them here.
    //
    // "Unread" means *since the inbox was last opened*, and the cursor for that is an instant the
    // backend stamped on that visit: this count is asked for with it, so a list that has been read
    // answers 0 and the dot stays off — after a restart, and on the way back to the app list. A dot
    // that comes back the moment you leave the page is not a notification, it is a tally.
    //
    // A backend older than that function still answers `comments_replies_to`, so the fallback counts
    // one page of replies and keeps the dot's old meaning instead of never lighting up.
    val identityUserId = myOwner
    var inboxSeenAt by remember { mutableStateOf("") }
    var inboxSummary by remember(identityUserId, inboxSeenAt) { mutableStateOf<InboxSummary?>(null) }
    var inboxSummaryError by remember(identityUserId, inboxSeenAt) { mutableStateOf(false) }
    var inboxSummaryRetry by remember { mutableIntStateOf(0) }
    val unreadReplies = inboxSummary?.total ?: 0
    // Unread direct messages and group messages, counted apart from the news above: the bar entry
    // wears one number for both, the way a chat app's messages tab does, and the page itself splits
    // them again.
    //
    // 这个数只存在 [ChatUnread] 一处：消息页刷新完、聊天页读完某一条、本机标已读，都会直接把新数字
    // 推到那里；这里只在「底栏看得见数字的那几个页面」顺手问一次后端做校准。以前它是本地的一个
    // `remember`，两边各算一份，读完消息退出聊天页时还会拿十秒前那份列表把数字画回去。
    //
    // 上一次真的去问「有多少条未读聊天」的时间。
    //
    // 这个数字由一个**完整会话列表**算出来（`conversationsFor(owner).sumOf { it.unread }`），
    // 而下面那段 effect 跟着切页和每分钟一拍跑：在底栏那五个页面上来回点，每点一次就拉一份全量会话。
    // 线上实测这正是 conversations_for 的主要来源之一（切页比轮询密）。同一个页面上十秒内再来沿用
    // 上一次的数字：红点晚十秒不算错，一份全量列表却是实打实的几百毫秒与几 KB。**换页不算重算的理由**
    // ——从一个页面切过来时看到的是新页面，那一次要用真数据。
    var chatsCountedAt by remember { mutableStateOf(0L) }
    // 上一次那一趟计数是在哪个页面上跑的：切页之后不能因为「十秒内」就沿用上一页那份。
    var chatsCountedOn by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        deps.notes.ensureReady()
        inboxSeenAt = deps.notes.inboxSeenAt.value
    }
    // Counting again when the app comes back is what keeps the dot honest: replies arriving while
    // the phone was in a pocket would otherwise wait for a page change that may never come.
    var countTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { countTick++ }
    // 一直停在这一页也要跟上：别的手机在这期间发来消息，红点和底栏的数字不该等到切页才动。
    // 三分钟一次（原来一分钟），只在带着这几个数字的页面上跑（下面那个 effect 会自己筛）。
    //
    // 为什么放到三分钟还能接受：这一拍每跑一次都要拉一份**完整会话列表**才能算出未读数
    // （`conversationsFor(owner).sumOf { it.unread }`），是所有轮询里单价最高的一趟。
    // 而红点本身不是通知——晚两三分钟亮起来，没人会以为消息丢了；切页、回前台、读完消息
    // 这三个动作都会立刻把它推准（`countTick` 与 `ChatUnread` 那几条路）。反过来，若真要
    // 「秒级红点」，就得给每个用户常开一条 WebSocket，那比轮询更容易压垮免费档实例。
    LaunchedEffect(Unit) {
        while (true) {
            delay(180_000L)
            countTick++
        }
    }

    // 聊天图片只留 10 天：启动时清一次就够了（一天开几次也只多问几次，后端限 10 次/分钟）。
    // 清不掉不打扰任何人——它只是"顺手把旧图删掉"，失败不影响任何页面。
    LaunchedEffect(Unit) {
        runCatching { socialRepository.purgeOldImages(10) }
    }
    // `inboxSeenAt` 也在这里：读完互动消息、游标往前推之后要**立刻**重算一次。
    // 只挂在当前页面和那一拍上时，人从互动页退回来看到的还是读之前那个数——要等三分钟那一拍
    // 或者再切一次页才消失，这正是「点进去返回了，红点还挂着」。
    // 重新装过应用 / 刚换新 token 时 `identify()` 还在跑：`identityUserId` 从 0 变成真号的那一刻
    // 必须再算一次。否则这一趟 `inboxSummary()` 带的 token 还没登记，边缘回 401，而 effect 的键
    // 里没有它 —— 消息页就一直挂着「CF inbox refresh failed」直到三分钟那一拍。
    // `identity.known` 为假时这一趟干脆不请求：未登记的 token 必然 401，等 identityUserId
    // 写下来这个 effect 自己会重跑；请求本身也留了重试，冷启动的网络抖动不会立刻变成报错。
    // 互动消息的已读游标：账号名下存了一份（D1 `inbox_seen_kinds`），本机也存一份。
    // 身份确定后对一次账：先把服务端的四栏游标并进本机（只前进），本机更新过位置后再推回服务端
    // （升级前没同步过的本地游标、别的设备读到的位置靠这一下补齐）。重装 / 清数据后本机是空的，
    // 靠这一步把历史通知标回已读，而不是从头再亮一遍红点。
    LaunchedEffect(identityUserId) {
        if (identityUserId <= 0L) return@LaunchedEffect
        deps.notes.ensureReady()
        val identity = DeviceIdentity.current(deps.settings)
        if (!identity.known) return@LaunchedEffect
        val owner = identity.owner
        val remote = communityRepository.inboxSeen(identity.token)
        // 换了账号（恢复码认回别的号）时把上一个身份的本地游标清掉，再把服务端的并进来；
        // 同一账号、这次没取到服务端游标就不动本地那份（等下次成功了再对）。
        val sameOwner = deps.notes.inboxSeenOwner.value.let { it.isEmpty() || it == owner }
        if (!sameOwner || !remote.isNullOrBlank()) {
            deps.notes.markInboxSeen(remote.orEmpty(), owner)
        }
        val local = deps.notes.inboxSeenAt.value
        inboxSeenAt = local
        countTick++
        if (local.isNotBlank() && local != remote) {
            communityRepository.inboxSeenMark(identity.token, local)
        }
    }
    LaunchedEffect(currentRoute, countTick, inboxSeenAt, inboxSummaryRetry, identityUserId) {
        // The three pages that carry the count: the app list (top bar bell), the messages page
        // (its own row and the bar entry) and the interactions list. Anywhere else the number is
        // not on screen, so counting there would be a call for nothing.
        val countsHere = currentRoute == Screen.Main.route ||
            currentRoute == Screen.Messages.route ||
            currentRoute == Screen.Interactions.route ||
            currentRoute == Screen.MyComments.route ||
            // "我的"把未读数写进了"我的评论"那一行的副标题，所以它也得算一份。
            currentRoute == Screen.Mine.route
        if (!countsHere) return@LaunchedEffect
        deps.notes.ensureReady()
        val identity = DeviceIdentity.current(deps.settings)
        if (!identity.known || identity.userId != identityUserId) return@LaunchedEffect
        val owner = identity.owner
        val seenAt = deps.notes.inboxSeenAt.value
        if (inboxSeenAt != seenAt) {
            inboxSeenAt = seenAt
            return@LaunchedEffect // 游标更新后由新 effect 恢复对应快照。
        }
        if (inboxSummary == null) {
            inboxSummary = deps.inboxSummaryStore?.read(identityUserId, seenAt)
        }
        inboxSummaryError = false
        var freshSummary: InboxSummary? = null
        var attempt = 0
        while (freshSummary == null && attempt < INBOX_SUMMARY_ATTEMPTS) {
            if (attempt > 0) delay(INBOX_SUMMARY_RETRY_GAP_MILLIS * attempt)
            freshSummary = communityRepository.inboxSummary(owner, identity.token, seenAt)
            attempt++
        }
        if (freshSummary != null) {
            inboxSummary = freshSummary
            inboxSummaryError = false
            deps.inboxSummaryStore?.save(identityUserId, seenAt, freshSummary)
        } else {
            // 拉不到不抹掉上一份摘要（有的话）：一次失败不改已经显示的数字，只把错误挂出来。
            inboxSummaryError = true
        }
        // The chats are their own count on the backend, and they are read on the same three pages:
        // one more call, where the summary above is already being asked for.
        if (owner.isEmpty()) {
            ChatUnread.set(0)
        } else {
            val now = currentTimeMillis()
            val samePage = chatsCountedOn == currentRoute
            if (samePage && now - chatsCountedAt < CHAT_UNREAD_TTL_MILLIS) {
                // 同一页上十秒内刚问过：沿用那一次的数字，不再为同一个红点拉一份全量会话列表。
                Unit
            } else {
                chatsCountedAt = now
                chatsCountedOn = currentRoute
                socialRepository.conversationsForOrNull(owner)?.let { rows -> ChatUnread.from(rows) }
            }
        }
    }

    // 红点只代表一件事：**与我有关的东西进精选了**——我提的那条，或我投过票的那条
    // （见 `SuggestedApp.concernsMe`）。别人提、别人投的东西上榜跟我无关，提醒我一次我就得
    // 点进去确认一次，等于把红点变成常亮。
    //
    // 队列在这里也拉一次，是因为点必须在页面打开之前就在：要先进去看才知道有东西可看的提示，
    // 不算提示。一次 resume 一趟调用，拉失败就保持原样。
    //
    // 只留"几条"：那一枚点现在画在推荐页自己的「投票」格上（见 [RecommendationsScreen] 的
    // `newApplied`）。底栏不再有推荐那一格，所以原来那个"有没有"的布尔值没有读者了。
    var newVoteCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(countTick) {
        val identity = DeviceIdentity.current(deps.settings)
        val voter = identity.owner.ifEmpty { identity.token }
        val queue = communityRepository.suggestedApps(voter) ?: return@LaunchedEffect
        val seen = deps.settings.votesSeenFlow.first()
        newVoteCount = newAppliedSince(seen, queue, voter)
    }

    // A newer build than the one installed, for the marker that leads the way to it: the Settings
    // entry in the bar, the 关于 row on that page, and the check card inside it. Same release page
    // as the poll above (no API quota), read once per resume — and again on every channel switch,
    // because this answer belongs to the channel rather than to the app.
    //
    // 这里**不能**因为「自动下载更新」开着就整段跳过（以前就是这样，`autoInstallUpdates` 是提前
    // return 的条件之一）。那条早退的后果不是"少一个点"，而是"红点永远停在别的通道的结论上"：
    // 自动下载开着时没有任何人再重算它，于是装着最新开发版、通道也选了开发版的人，红点照旧亮着
    // （红点还会落盘，重启也不掉）。红点说的是事实——有没有比手上这份新的发布——与谁去下无关。
    var updateAvailable by remember { mutableStateOf(false) }
    // 红点跨进程保持：冷启动先读上次记住的「有更新」，别让一次失败的检测把它抹掉——
    // 「不更新到最新版就不取消」靠的是它，而不是每次 resume 都得检测成功才亮。
    LaunchedEffect(Unit) { updateAvailable = deps.settings.updateDotVisibleFlow.first() }
    LaunchedEffect(updateChannel, countTick) {
        if (updateChannel == null) return@LaunchedEffect
        if (platform.isInstalledFromFdroid()) return@LaunchedEffect
        val channel = if (updateChannel == "dev") UpdateChannel.DEVELOPMENT else UpdateChannel.STABLE
        val release = try {
            latestReleaseFromPage(deps.httpClient, channel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing to report: the about page is where a failed check is named, and the next
            // resume is the retry.
            null
        }
        if (release != null) {
            val newer = release.isNewerThanInstalled()
            LogUtils.i(
                LogUtils.UPDATE_TAG,
                "红点：${if (channel == UpdateChannel.DEVELOPMENT) "dev" else "stable"} " +
                    "${updateLabel(release)} → ${if (newer) "有更新" else "已是最新"}",
            )
            updateAvailable = newer
            deps.settings.setUpdateDotVisible(newer)
        }
    }

    // 收藏的内容（方案 / 帖子 / 分享集）有更新时，在「我的 → 收藏」那一行点一个红点。
    // 跟着 countTick（启动、回前台、每三分钟一拍）跑，但自己限流：一趟要读方案/帖子整表快照
    // 和分享集榜，比只看未读数贵；红点不是聊天消息，晚几分钟不算错。
    // 基线落盘在 FavoriteUpdateStore，检查失败不动已有红点，第一次看到只建基线不误报。
    // 机场跨页快照要在这里之前：收藏同步要从列表里取机场名。
    val airportTabState = remember(research) { AirportTabState() }
    val favoriteRevision by deps.favoriteUpdates.revision.collectAsStateWithLifecycle()
    val favoritesUpdated = remember(favoriteRevision) { deps.favoriteUpdates.hasUpdates() }
    // 账号邮箱（个人资料里绑定）与收藏应用同步：服务端靠这两样发新评论邮件。
    val userEmailStore = remember {
        UserEmailStore(
            deps.httpClient,
            identityToken = { DeviceIdentity.ensure(deps.settings) },
            deviceKey = { platform.deviceKey() },
        )
    }
    val favoriteAppsApi = remember {
        FavoriteAppsApi(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    val favoriteAirportsApi = remember {
        FavoriteAirportsApi(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    val favoriteAppsSyncLock = remember { Mutex() }
    val favoriteAirportsSyncLock = remember { Mutex() }
    val favoritesSyncApi = remember {
        FavoritesSyncApi(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
    }
    val favoritesSyncLock = remember { Mutex() }
    var appsFavoritesReady by remember { mutableStateOf(false) }
    var appsFavoritesRestoredFor by remember { mutableStateOf(0L) }
    val syncSavedApps: () -> Unit = {
        if (appsFavoritesReady) {
            val apps = deps.savedApps.savedPackages()
            val names = appListViewModel.apps.associate { it.packageName to it.name }
            val prefs = deps.favoriteMailPrefs
            coroutineScope.launch {
                favoriteAppsSyncLock.withLock {
                    favoriteAppsApi.sync(
                        apps = apps.map { pkg -> pkg to names[pkg].orEmpty() },
                        emailEnabled = { pkg -> prefs.isEnabled("$MAIL_PREF_APP_PREFIX$pkg") },
                    )
                }
            }
        }
    }
    var airportFavoritesReady by remember { mutableStateOf(false) }
    var airportFavoritesRestoredFor by remember { mutableStateOf(0L) }
    var itemsFavoritesReady by remember { mutableStateOf(false) }
    var itemsFavoritesRestoredFor by remember { mutableStateOf(0L) }
    val pushLocalFavorites: () -> Unit = {
        if (itemsFavoritesReady) {
            val planIds = deps.savedPlans.savedIds()
            val postIds = deps.postReads.savedIds()
            val sharedIds = deps.savedSharedPlans.savedIds()
            coroutineScope.launch {
                favoritesSyncLock.withLock {
                    favoritesSyncApi.sync(planIds, postIds, sharedIds)
                }
            }
        }
    }
    // 清数据 / 重装后本机应用收藏文件是空的：先从服务端把同一身份的名单拉回来，成功之前不许
    // 把空名单 POST 上去（身份可能还是临时的，也会把线上收藏整份替换成空）。
    LaunchedEffect(identityUserId, countTick) {
        if (identityUserId <= 0L || appsFavoritesRestoredFor == identityUserId) return@LaunchedEffect
        appsFavoritesReady = false
        val localPackages = deps.savedApps.savedPackages()
        val remote = favoriteAppsApi.load()
        if (remote != null) {
            if (localPackages.isEmpty() && remote.isNotEmpty()) {
                // 拉取期间用户可能刚手动收藏了一个，把它和远端名单并起来，别互相覆盖。
                val current = deps.savedApps.savedPackages()
                val merged = (current + remote.map { it.first })
                    .map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(200)
                deps.savedApps.replaceSaved(merged)
                val prefs = deps.favoriteMailPrefs
                remote.forEach { (pkg, emailNotify) ->
                    prefs.setEnabled("$MAIL_PREF_APP_PREFIX$pkg", emailNotify)
                }
            }
            appsFavoritesRestoredFor = identityUserId
            appsFavoritesReady = true
            syncSavedApps()
        } else if (localPackages.isNotEmpty()) {
            appsFavoritesRestoredFor = identityUserId
            appsFavoritesReady = true
            syncSavedApps()
        }
    }
    // 方案 / 帖子 / 分享集：同样先拉回再允许整份同步，空名单不会覆盖服务端。
    LaunchedEffect(identityUserId, countTick) {
        if (identityUserId <= 0L || itemsFavoritesRestoredFor == identityUserId) return@LaunchedEffect
        itemsFavoritesReady = false
        val localPlans = deps.savedPlans.savedIds()
        val localPosts = deps.postReads.savedIds()
        val localShared = deps.savedSharedPlans.savedIds()
        val remote = favoritesSyncApi.load()
        if (remote != null) {
            val remotePlans = remote.plans.mapNotNull { it.toLongOrNull() }
            val remotePosts = remote.posts.mapNotNull { it.toLongOrNull() }
            val remoteShared = remote.sharedPlans.mapNotNull { it.toLongOrNull() }
            if (localPlans.isEmpty() && remotePlans.isNotEmpty()) {
                val merged = (deps.savedPlans.savedIds() + remotePlans).filter { it > 0L }.distinct().take(200)
                deps.savedPlans.replaceSaved(merged)
            }
            if (localPosts.isEmpty() && remotePosts.isNotEmpty()) {
                val merged = (deps.postReads.savedIds() + remotePosts).filter { it > 0L }.distinct().take(300)
                deps.postReads.replaceSaved(merged)
            }
            if (localShared.isEmpty() && remoteShared.isNotEmpty()) {
                val merged = (deps.savedSharedPlans.savedIds() + remoteShared).filter { it > 0L }.distinct().take(200)
                deps.savedSharedPlans.replaceSaved(merged)
            }
            itemsFavoritesRestoredFor = identityUserId
            itemsFavoritesReady = true
            pushLocalFavorites()
        } else if (localPlans.isNotEmpty() || localPosts.isNotEmpty() || localShared.isNotEmpty()) {
            itemsFavoritesRestoredFor = identityUserId
            itemsFavoritesReady = true
            pushLocalFavorites()
        }
    }
    val syncSavedAirports: () -> Unit = {
        if (airportFavoritesReady) {
            val ids = deps.savedAirports.savedIds()
            val names = airportTabState.airports.associate { it.id to it.name }
            val prefs = deps.favoriteMailPrefs
            coroutineScope.launch {
                favoriteAirportsSyncLock.withLock {
                    favoriteAirportsApi.sync(
                        airports = ids.map { id -> id to names[id].orEmpty() },
                        emailEnabled = { id -> prefs.isEnabled("$MAIL_PREF_AIRPORT_PREFIX$id") },
                    )
                }
            }
        }
    }
    // 清数据 / 重装后本机收藏文件是空的：先从服务端把同一身份的名单拉回来，成功之前不许
    // 把空名单 POST 上去（身份可能还是临时的，也会把线上收藏整份替换成空）。
    LaunchedEffect(identityUserId, countTick) {
        if (identityUserId <= 0L || airportFavoritesRestoredFor == identityUserId) return@LaunchedEffect
        airportFavoritesReady = false
        val localIds = deps.savedAirports.savedIds()
        val remote = favoriteAirportsApi.load()
        if (remote != null) {
            if (localIds.isEmpty() && remote.isNotEmpty()) {
                // 拉取期间用户可能刚手动收藏了一条，把它和远端名单并起来，别互相覆盖。
                val currentIds = deps.savedAirports.savedIds()
                val merged = (currentIds + remote.map { it.first })
                    .filter { it > 0L }.distinct().take(200)
                deps.savedAirports.replaceSaved(merged)
                val prefs = deps.favoriteMailPrefs
                remote.forEach { (id, emailNotify) ->
                    prefs.setEnabled("$MAIL_PREF_AIRPORT_PREFIX$id", emailNotify)
                }
            }
            airportFavoritesRestoredFor = identityUserId
            airportFavoritesReady = true
            syncSavedAirports()
        } else if (localIds.isNotEmpty()) {
            // 远端这一次读不到但本机本来有数据：本机是有效的一份，照常同步。
            airportFavoritesRestoredFor = identityUserId
            airportFavoritesReady = true
            syncSavedAirports()
        }
    }
    LaunchedEffect(Unit) {
        syncSavedApps()
        syncSavedAirports()
    }
    var favoriteCheckedAt by remember { mutableStateOf(0L) }
    var favoriteAppsCheckedAt by remember { mutableStateOf(0L) }
    val refreshFavoriteAppsForMine: suspend () -> Unit = {
        val now = currentTimeMillis()
        if (favoriteAppsCheckedAt == 0L || now - favoriteAppsCheckedAt >= FAVORITE_APP_MINE_CHECK_INTERVAL_MS) {
            val identity = DeviceIdentity.current(deps.settings)
            if (identity.known) {
                favoriteAppsCheckedAt = now
                val viewer = identity.owner.ifEmpty { identity.token }
                refreshFavoriteAppUpdates(
                    savedApps = deps.savedApps,
                    updates = deps.favoriteUpdates,
                    plans = communityRepository,
                    viewer = viewer,
                )
                refreshFavoriteAirportUpdates(
                    savedAirports = deps.savedAirports,
                    updates = deps.favoriteUpdates,
                    plans = communityRepository,
                    viewer = viewer,
                )
            }
        }
    }
    // “我的”页可见时独立监听收藏应用评论：进入页面立即查，停留期间每三分钟再查；
    // 从应用详情返回也会立刻启动这一趟，无需先进入收藏页的「应用」栏。
    LaunchedEffect(currentRoute, countTick) {
        if (currentRoute != Screen.Mine.route) return@LaunchedEffect
        while (true) {
            refreshFavoriteAppsForMine()
            delay(180_000L)
        }
    }
    LaunchedEffect(countTick) {
        val now = currentTimeMillis()
        if (favoriteCheckedAt != 0L && now - favoriteCheckedAt < FAVORITE_UPDATE_CHECK_INTERVAL_MS) {
            return@LaunchedEffect
        }
        favoriteCheckedAt = now
        val identity = DeviceIdentity.current(deps.settings)
        refreshFavoriteUpdates(
            savedPlans = deps.savedPlans,
            postReads = deps.postReads,
            savedSharedPlans = deps.savedSharedPlans,
            savedApps = deps.savedApps,
            savedAirports = deps.savedAirports,
            updates = deps.favoriteUpdates,
            plans = communityRepository,
            posts = postStore,
            sharedPlans = sharedPlanStore,
            viewer = identity.owner.ifEmpty { identity.token },
        )
        syncSavedApps()
        syncSavedAirports()
        pushLocalFavorites()
    }

    // A share code pasted into the clipboard before the app was opened: read it once, then open
    // that plan as soon as the app itself is on screen (not over onboarding).
    //
    // "Once" is the whole point, and it has to outlive the process. The clipboard keeps the code
    // until something replaces it, so a read on every cold start opened the same plan again and
    // again — that is what "它识别无数次" was. The text that was acted on is remembered in the
    // settings now (see `AppSettingsProto.consumedShareCode`), so a restart, a return from the
    // background and a recomposition all open nothing.
    // 判据见 [ShareCode.alreadyConsumed]：只比正文——同一段文字只打开一次。
    var sharedPlan by remember { mutableStateOf<Long?>(null) }
    /** 本次运行里已经打开过的剪贴板文本：进程内的第二道防线。 */
    val openedShareCodes = remember { mutableSetOf<String>() }
    LaunchedEffect(Unit) {
        val text = platform.readClipboard() ?: return@LaunchedEffect
        val found = ShareCode.parse(text) ?: return@LaunchedEffect
        val stamp = platform.clipboardStamp()
        val stored = deps.settings.consumedShareCodeFlow.first()
        // 已经处理过就不再打开。
        if (ShareCode.alreadyConsumed(stored, text)) {
            LogUtils.i(SHARE_TAG, "剪贴板里的分享码 #$found 已经打开过，不再重复")
            return@LaunchedEffect
        }
        if (!openedShareCodes.add(text)) {
            LogUtils.i(SHARE_TAG, "本次运行已经打开过分享码 #$found，不再重复")
            return@LaunchedEffect
        }
        // **先落盘，再打开**：写入不能等导航。导航会改 `currentRoute`，下面那个 effect 随之重启，
        // 挂在它里面的挂起写入会在那一刻被取消 —— 那正是"打开三次、识别三次"的现场（4.3.18）。
        // `NonCancellable` 再兜一层：这一笔即使界面随即被拆掉也要写完。
        val written = withContext(NonCancellable) {
            deps.settings.setConsumedShareCode(ShareCode.consumedRecord(stamp, text))
        }
        LogUtils.i(SHARE_TAG, "识别到分享码 #$found（stamp=$stamp），已记下=$written，准备打开")
        sharedPlan = found
    }
    LaunchedEffect(sharedPlan, currentRoute) {
        val planId = sharedPlan ?: return@LaunchedEffect
        if (currentRoute != Screen.Main.route) return@LaunchedEffect
        sharedPlan = null
        platform.showMessage(txtShareOpening.replace("%1\$d", planId.toString()))
        navController.navigate(Screen.PlanDetail.routeFor(planId))
    }

    // 机场那一块的跨页快照：机场独立页（推荐 / 投票 / 众筹）与机场详情页共用这一个实例。
    // 详情页里投的票、取到的订阅要写回列表那一份，返回时才不是旧票数（见 AirportTabState）。
    // 声明放在收藏同步之前：同步机场收藏时要从这份列表里取机场名。

    // 所有下拉 / 长按菜单共用同一个玻璃宿主：菜单在页面层之外、底栏之上画玻璃。
    val glassMenuHost = remember { GlassMenuHostState() }
    // 页面层只为菜单、玻璃底栏和按压时的镜片采样；底栏本体不进入采样范围。
    val dockBackdropActive = remember { mutableStateOf(false) }
    val dockBackdrop = rememberLayerBackdrop()

    // 停靠形态照 FlClash 的做法（`home.dart` 里那一条普通 `NavigationBar`）：它占据屏幕底部
    // 一条、参与布局，页面内容让出这块高度；悬浮胶囊才是盖在内容上的浮层。
    // 以前两种形态都用浮层，停靠时底栏直接压在页面底部内容上——屏幕上看着就是"底栏上面
    // 多出一块内容。停靠形态会随滚动收起，隐藏时释放底部空间，让最下面的内容完整露出。
    val dockRouteShown = currentRoute != null && currentRoute in tabSwipeRoutes
    // 主页面向上浏览列表时收起底栏，反向滚动时再显示。
    val (dockVisibility, dockScrollConnection) = rememberDockVisibility()
    LaunchedEffect(currentRoute, dockRouteShown) {
        if (dockRouteShown) dockVisibility.show()
    }
    val dockedBarSpace = if (dockedNavBar && dockRouteShown && dockVisibility.visible) dockedBarInset() else 0.dp
    // Keep the departing tab selected throughout the slide to a detail page.
    var lastDockRoute by remember { mutableStateOf(currentRoute) }
    if (dockRouteShown) SideEffect { lastDockRoute = currentRoute }

    // 底栏页面服从「选项卡动画」。其它导航页面的进栈和返回统一服从「返回切换」，
    // 这样选「滑动」后，从打开二级页到返回都能清楚看到整组页面过渡。
    //
    // 滑动切换（手指划出来的那一跳）例外：它总走滑动，不看这一格设的是什么。手指往左一划
    // 却看到画面淡出淡入，像点错了地方——方向本身就是那句话。`tabSwipeSlide` 只在那一次
    // 过渡期间有值，见上面的清理。
    // 这次过渡是不是手指划出来的（两头都对上才算，别条路恰好落在同一页时不算）。
    val isSwipeSlide: (NavBackStackEntry, NavBackStackEntry) -> Boolean = { initial, target ->
        val slide = tabSwipeSlide
        slide != null &&
            slide.from == initial.destination.route &&
            slide.to == target.destination.route
    }
    // 往哪边滑：0 = 不是滑出来的。-1 = 回左边那一格，该从左边推进来；1 = 去右边那一格。
    val swipeStep: (NavBackStackEntry, NavBackStackEntry) -> Int = { initial, target ->
        if (isSwipeSlide(initial, target)) tabSwipeSlide?.step ?: 0 else 0
    }
    val isTabSlide: (NavBackStackEntry, NavBackStackEntry) -> Boolean = { initial, target ->
        isTabSwitch(initial, target) &&
            (tabAnimation == FlTabAnimation.Slide.stored || isSwipeSlide(initial, target))
    }
    val backAnimationStyle = FlBackAnimation.ofStored(backAnimation)
    val isBackSlide = backAnimationStyle == FlBackAnimation.Slide
    val isBackCard = backAnimationStyle == FlBackAnimation.Card
    val isBackOff = backAnimationStyle == FlBackAnimation.Off
    val previousEntry = navController.previousBackStackEntry
    val canPreviewCardBack = isBackCard && currentEntry != null && previousEntry != null &&
        !isTabSwitch(currentEntry, previousEntry) && !glassMenuHost.isOpen

    PredictiveBackGesture(
        enabled = canPreviewCardBack,
        preview = backPreview,
        canHandleBack = {
            val current = navController.currentBackStackEntry
            val previous = navController.previousBackStackEntry
            current != null && previous != null && !isTabSwitch(current, previous) &&
                !glassMenuHost.isOpen
        },
        onPreviewStart = {
            backPreview.foregroundEntry = navController.currentBackStackEntry
            backPreview.backgroundEntry = navController.previousBackStackEntry
        },
    )

    // Keep the committed card transform until NavHost has actually removed its outgoing entry.
    // Clearing after a fixed two frames can reveal that entry at its untransformed position for
    // one frame, which looks like the destination flashes when predictive Back finishes.
    LaunchedEffect(backPreview.hasCommitted, backPreview.foregroundEntry) {
        if (!backPreview.hasCommitted) return@LaunchedEffect
        val outgoingEntry = backPreview.foregroundEntry ?: return@LaunchedEffect
        navController.visibleEntries.first { entries -> entries.none { it === outgoingEntry } }
        backPreview.clear()
    }

    val txtReportSubmitted = stringResource(Res.string.ct_report_submitted)
    val txtReportFailed = stringResource(Res.string.ct_report_failed)
    Box(modifier = Modifier.fillMaxSize().backPreviewBounds(backPreview).clipToBounds()) {
        CompositionLocalProvider(
            LocalDockAppearance provides dockAppearance,
            LocalGlassMenuHost provides glassMenuHost,
            LocalReportComment provides { kind, target, comment ->
                val result = communityRepository.reportComment(kind, target, comment.id)
                if (result != null) ScreenCache.removeWithPrefix("screen:comment_jury:")
                platform.showMessage(
                    if (result != null) txtReportSubmitted else (communityRepository.lastError ?: txtReportFailed),
                )
                result
            },
            LocalOpenCommentJury provides {
                navController.navigate(Screen.CommentJury.route) { launchSingleTop = true }
            },
        ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .fillMaxSize()
                .then(if (dockRouteShown) Modifier.dockScroll(dockScrollConnection) else Modifier)
                // 手指横向拖动时整页跟着挪一小段（见 [tabSwipe]）；松手后要么回位、要么整页送走。
                .graphicsLayer { translationX = tabSwipeOffset }
                .tabSwipe(
                    routes = tabSwipeRoutes,
                    currentRoute = currentRoute,
                    onOffset = { tabSwipeOffset = it },
                    onSwitch = { route, step ->
                        // 记下这一跳：从哪到哪、往哪边，让过渡走滑动并从对的边推进来。
                        val from = currentRoute
                        if (from != null) {
                            tabSwipeSlide = TabSwipeSlide(from = from, to = route, step = step)
                        }
                        navController.navigateSingleTop(route)
                    },
                )
                .then(if (dockBackdropActive.value || glassMenuHost.isOpen) Modifier.layerBackdrop(dockBackdrop) else Modifier)
                .padding(bottom = dockedBarSpace),
            // Independent pages, so the transition is the one a platform uses between pages:
            // the new page fades in while the old one fades out. No page is treated as a drawer
            // sliding in over another, and none of them moves sideways.
            //
            // 例外是主题页「选项卡动画」选成滑动时：**底栏那几页之间**的切换改成横向推入，
            // 也就是 FlClash 的 slide。判断只看两头的路由在不在 [BOTTOM_BAR_ROUTES] 里——
            // 详情页、设置里点进去的二级页仍然是淡入，那些页本来就没有"选项卡"可言。
            enterTransition = {
                when {
                    // 手指往右划：左边那一页从左边推进来。
                    isTabSlide(initialState, targetState) && swipeStep(initialState, targetState) < 0 ->
                        slideInHorizontally(tween(TAB_SLIDE_MS)) { -it } + fadeIn(tween(TAB_SLIDE_MS))
                    isTabSlide(initialState, targetState) ->
                        slideInHorizontally(tween(TAB_SLIDE_MS)) { it } + fadeIn(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> EnterTransition.None
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideInHorizontally(tween(BACK_SLIDE_MS)) { -it / 3 } + fadeIn(tween(BACK_SLIDE_MS))
                    else -> fadeIn(tween(PAGE_FADE_MS))
                }
            },
            exitTransition = {
                when {
                    isTabSlide(initialState, targetState) && swipeStep(initialState, targetState) < 0 ->
                        slideOutHorizontally(tween(TAB_SLIDE_MS)) { it / 6 } + fadeOut(tween(TAB_SLIDE_MS))
                    isTabSlide(initialState, targetState) ->
                        slideOutHorizontally(tween(TAB_SLIDE_MS)) { -it / 6 } + fadeOut(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> ExitTransition.None
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideOutHorizontally(tween(BACK_SLIDE_MS)) { -it / 8 } + fadeOut(tween(BACK_SLIDE_MS))
                    else -> fadeOut(tween(PAGE_FADE_MS))
                }
            },
            popEnterTransition = {
                when {
                    isTabSwitch(initialState, targetState) && tabAnimation == FlTabAnimation.Slide.stored ->
                        slideInHorizontally(tween(TAB_SLIDE_MS)) { -it / 6 } +
                            fadeIn(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> EnterTransition.None
                    !isTabSwitch(initialState, targetState) && isBackCard ->
                        EnterTransition.None
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideInHorizontally(tween(BACK_SLIDE_MS)) { -it / 3 } +
                            fadeIn(tween(BACK_SLIDE_MS))
                    else -> fadeIn(tween(PAGE_FADE_MS))
                }
            },
            popExitTransition = {
                when {
                    isTabSwitch(initialState, targetState) && tabAnimation == FlTabAnimation.Slide.stored ->
                        slideOutHorizontally(tween(TAB_SLIDE_MS)) { it } + fadeOut(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> ExitTransition.None
                    !isTabSwitch(initialState, targetState) && isBackCard && backPreview.hasCommitted ->
                        ExitTransition.None
                    !isTabSwitch(initialState, targetState) && isBackCard ->
                        scaleOut(tween(BACK_SLIDE_MS), targetScale = 0.85f) +
                            slideOutHorizontally(tween(BACK_SLIDE_MS)) { it / 4 }
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideOutHorizontally(tween(BACK_SLIDE_MS)) { it } + fadeOut(tween(BACK_SLIDE_MS))
                    else -> fadeOut(tween(PAGE_FADE_MS))
                }
            },
            // The card preview is driven by the real system touch coordinates in
            // PredictiveBackGesture and applied to each outgoing destination below.
            // Keep the NavHost predictive card transition empty so it cannot double-transform it.
            predictivePopEnterTransition = { _ ->
                when {
                    isTabSwitch(initialState, targetState) && tabAnimation == FlTabAnimation.Slide.stored ->
                        slideInHorizontally(tween(TAB_SLIDE_MS)) { -it / 6 } +
                            fadeIn(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> EnterTransition.None
                    !isTabSwitch(initialState, targetState) && isBackCard ->
                        EnterTransition.None
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideInHorizontally(tween(BACK_SLIDE_MS)) { -it / 3 } +
                            fadeIn(tween(BACK_SLIDE_MS))
                    else -> fadeIn(tween(PAGE_FADE_MS))
                }
            },
            predictivePopExitTransition = { _ ->
                when {
                    isTabSwitch(initialState, targetState) && tabAnimation == FlTabAnimation.Slide.stored ->
                        slideOutHorizontally(tween(TAB_SLIDE_MS)) { it } + fadeOut(tween(TAB_SLIDE_MS))
                    !isTabSwitch(initialState, targetState) && isBackOff -> ExitTransition.None
                    !isTabSwitch(initialState, targetState) && isBackCard -> ExitTransition.None
                    !isTabSwitch(initialState, targetState) && isBackSlide ->
                        slideOutHorizontally(tween(BACK_SLIDE_MS)) { it } + fadeOut(tween(BACK_SLIDE_MS))
                    else -> fadeOut(tween(PAGE_FADE_MS))
                }
            },
        ) {
            fun NavGraphBuilder.backPreviewComposable(
                route: String,
                content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
            ) {
                composable(route) { entry ->
                    BackPreviewDestination(entry, backPreview) { content(entry) }
                }
            }

            backPreviewComposable(Screen.Onboarding.route) {
                OnboardingScreen(
                    platform = platform,
                    handler = handler,
                    checkReachable = { communityRepository.isReachable() },
                    closeApp = closeApp,
                    onFinish = { contribute ->
                        settingsViewModel.completeOnboarding(contribute)
                        navController.navigate(Screen.Main.route) {
                            popUpTo(Screen.Onboarding.route) { inclusive = true }
                        }
                    },
                )
            }
            backPreviewComposable(Screen.Main.route) {
                // 应用列表「搜不到这个包」那一屏要上报时用的署名：与评论、方案同一份身份。
                // 这里现取而不是从别处传：主界面是第一个页面，那时身份往往还没被读过一次。
                var listAuthor by remember { mutableStateOf("") }
                var listIdentity by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    listAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    listIdentity = identity.owner.ifEmpty { identity.token }
                }
                MainScreen(
                    handler = handler,
                    platform = platform,
                    pagerState = pagerState,
                    mainViewModel = mainViewModel,
                    appListViewModel = appListViewModel,
                    settingsViewModel = settingsViewModel,
                    history = deps.history,
                    navigateToPage = { navController.navigate(it) },
                    closeApp = closeApp,
                    // 全选不再藏在「连点版本号」后面：它默认隐藏，勾了一个应用才出现（见 AppList）。
                    enableSelectAll = true,
                    repository = communityRepository,
                    author = listAuthor,
                    authorId = listIdentity,
                    guideAnchors = guideAnchors,
                )
            }
            backPreviewComposable(route = Screen.Rules.route) {
                SafetyRulesScreen(
                    handler = handler,
                    appListViewModel = appListViewModel,
                    settings = deps.settings,
                    telemetry = deps.packageTelemetry,
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    // The shared client, and the list this phone saw last time, so a page opened
                    // right after a reboot is not empty while the request is in flight.
                    repository = communityRepository,
                    httpClient = deps.httpClient,
                    planCache = deps.planCache,
                    // 记住「选择机型」挑的那台：这一页是二级页，返回再进来不该变回全部机型。
                    onScopeRemember = { value -> settingsViewModel.savePlanScope(value) },
                    // 这个值是 App 级 `StateFlow`：页面重新进入时首帧读到的就是上次那台，
                    // 不会先画一遍「全部机型」再跳回来（页面自己订阅存储就会有那一帧）。
                    storedScopeFlow = settingsViewModel.planScope,
                    // 方案卡右上那颗星：收藏只写本机（见 PlanSavedStore）。
                    savedPlans = deps.savedPlans,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                    guideAnchors = planAnchors,
                )
            }
            backPreviewComposable(route = Screen.LauncherApps.route) {
                LauncherAppsScreen(
                    handler = handler,
                    onNavigateBack = { navController.navigateUp() },
                    onMessage = platform::showMessage,
                )
            }
            backPreviewComposable(route = Screen.Tweaks.route) {
                val filterTweaksToDevice by settingsViewModel.filterTweaksToDevice.collectAsStateWithLifecycle()
                TweaksScreen(
                    handler = handler,
                    onOpenAudioScene = { navController.navigate(Screen.Audio.routeFor("scene")) },
                    onOpenAudioLowPower = { navController.navigate(Screen.Audio.routeFor("lowpower")) },
                    onOpenSimCountry = { navController.navigate(Screen.SimCountry.route) },
                    onOpenPartitionBackup = { navController.navigate(Screen.PartitionBackup.route) },
                    onOpenDebugSwitch = { navController.navigate(Screen.DebugSwitch.route) },
                    onOpenVioletTools = { navController.navigate(Screen.VioletTools.route) },
                    onOpenLauncherApps = { navController.navigate(Screen.LauncherApps.route) },
                    filterToDevice = filterTweaksToDevice,
                    onFilterToDeviceChange = settingsViewModel::saveFilterTweaksToDevice,
                )
            }
            backPreviewComposable(route = Screen.VioletTools.route) {
                VioletToolsScreen(
                    onNavigateBack = { navController.navigateUp() },
                    onOpenSelinux = { navController.navigate(Screen.VioletSelinux.route) },
                    onOpenAndroidId = { navController.navigate(Screen.VioletAndroidId.route) },
                    onOpenDeviceSpoof = { navController.navigate(Screen.VioletDeviceSpoof.route) },
                    onOpenSensorGuard = { navController.navigate(Screen.VioletSensorGuard.route) },
                    onOpenPartitionManager = { navController.navigate(Screen.VioletPartitionManager.route) },
                    onOpenModuleManager = { navController.navigate(Screen.VioletModuleManager.route) },
                )
            }
            backPreviewComposable(route = Screen.VioletSelinux.route) {
                VioletSelinuxScreen(
                    handler = handler,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.VioletAndroidId.route) {
                VioletAndroidIdScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.VioletDeviceSpoof.route) {
                VioletDeviceSpoofScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.VioletSensorGuard.route) {
                VioletSensorGuardScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.VioletPartitionManager.route) {
                VioletPartitionManagerScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.VioletModuleManager.route) {
                VioletModuleManagerScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.DebugSwitch.route) {
                DebugSwitchScreen(
                    handler = handler,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.PartitionBackup.route) {
                PartitionBackupScreen(
                    handler = handler,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.SimCountry.route) {
                SimCountryScreen(
                    onNavigateBack = { navController.navigateUp() },
                    platform = platform,
                )
            }
            backPreviewComposable(route = Screen.Audio.route) { backStackEntry ->
                val mode = backStackEntry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("mode")) getString("mode") else null }
                        }.getOrNull()
                    }
                    ?: "auto"
                AudioWhitelistScreen(
                    handler = handler,
                    telemetry = deps.packageTelemetry,
                    cantaVersion = BuildInfo.VERSION_NAME,
                    onNavigateBack = { navController.navigateUp() },
                    mode = mode,
                )
            }
            backPreviewComposable(route = Screen.Recommendations.route) {
                // The proposed half is written under this install's identity, the same way the
                // description corrections and the comments are; the arrangement is a stored setting,
                // so the page opens the way it was left rather than resetting to the grid.
                var recommendAuthor by remember { mutableStateOf("") }
                var recommendIdentity by remember(writtenIdentity) { mutableStateOf(writtenIdentity.owner.ifEmpty { writtenIdentity.token }) }
                // 分享方案要写机型与 ROM：读的人靠这两个字段判断这份清单能不能照抄。
                var recommendModel by remember { mutableStateOf("") }
                var recommendRom by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    recommendAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    recommendIdentity = identity.owner.ifEmpty { identity.token }
                    runCatching { handler.deviceProfile() }.getOrNull()?.let { profile ->
                        recommendModel = profile.displayModel
                        recommendRom = listOf(profile.rom, profile.romBuild)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                    }
                }
                val listMode by settingsViewModel.recommendationsListMode.collectAsStateWithLifecycle()
                RecommendationsScreen(
                    platform = platform,
                    repository = communityRepository,
                    // 这一页从设置页那张格子进来，是二级页：顶栏带返回箭头。
                    onNavigateBack = { navController.navigateUp() },
                    author = recommendAuthor,
                    authorId = recommendIdentity,
                    asGrid = !listMode,
                    onToggleLayout = { settingsViewModel.saveRecommendationsListMode(!listMode) },
                    onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    // 点条目 → 整页详情。四格共用这两个回调：来源（app / suggestion）本来就是
                    // 目标路由的一段路径参数（见 [Screen.RecommendDetail]），机场那条是另一条路由。
                    onOpenDetail = { source, key ->
                        navController.navigate(Screen.RecommendDetail.routeFor(source, key)) {
                            launchSingleTop = true
                        }
                    },
                    onDownloadApp = { source, key ->
                        navController.navigate(Screen.RecommendDetail.routeFor(source, key, download = true)) {
                            launchSingleTop = true
                        }
                    },
                    // 机场那一整块（推荐 / 投票 / 众筹）已经搬到设置页进去的独立页，
                    // 这一页不再画它，所以这里也没有 onOpenAirport。
                    // 新上榜的条数：那一个点画在投票那一格上（页内）。底栏不再有推荐那一格，
                    // 所以这个计数只有一个读者。
                    newApplied = newVoteCount,
                    // 投票那一格看完：把此刻上榜的 id 列表存下来，点熄灭。
                    // 存进设置而不只是内存清零，重启之后没有新上榜也保持安静。
                    onVoteQueueSeen = { fingerprint ->
                        coroutineScope.launch {
                            deps.settings.setVotesSeen(fingerprint)
                            newVoteCount = 0
                        }
                    },
                    // 名字/头像没设完：推荐能看能投，但提交不了新条目。
                    setupGate = setupGate,
                    // 第三格「分享方案」：撮在这条底栏上（目录 / 投票 / 分享三格一件事）。
                    shareStore = sharedPlanStore,
                    pickShareImage = { platform.pickImage() },
                    uploadShareCover = { owner, bytes -> sharedPlanStore.uploadCover(owner, bytes) },
                    shareModel = recommendModel,
                    shareRom = recommendRom,
                    loadApps = { handler.loadApps() },
                    loadIcons = {
                        handler.loadIcons().toList().associate { (packageName, icon) -> packageName to icon }
                    },
                    // 点开一份应用集：整页看清单、评论与点赞；作者管理动作留在详情页。
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    canManageSharedPlan = { id ->
                        sharedPlanStore.cachedList()?.any { it.id == id && it.authorId == recommendIdentity } == true
                    },
                    onManageSharedPlan = { id -> navController.navigate(Screen.SharedPlanEdit.routeFor(id)) },
                    onDeleteSharedPlan = { id -> sharedPlanStore.delete(id) },
                    onCreateSharedPlan = { navController.navigate(Screen.SharedPlanCreate.route) },
                    onSharePlan = { plan -> platform.openUrl("https://303562915.github.io/unicanta/#share/${plan.id}") },
                )
            }
            backPreviewComposable(route = Screen.SharedPlanCreate.route) {
                var owner by remember { mutableStateOf("") }
                var displayName by remember { mutableStateOf("") }
                var model by remember { mutableStateOf("") }
                var rom by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    val identity = DeviceIdentity.current(deps.settings)
                    owner = identity.owner
                    displayName = DeviceIdentity.displayName(deps.settings)
                    handler.deviceProfile()?.let { profile ->
                        model = profile.displayModel
                        rom = profile.rom
                    }
                }
                SharedPlanEditScreen(
                    plan = null,
                    store = sharedPlanStore,
                    platform = platform,
                    loadApps = { handler.loadApps() },
                    loadIcons = { handler.loadIcons().toList().associate { (pkg, icon) -> pkg to icon } },
                    pickImage = { platform.pickImage() },
                    uploadCover = { bytes -> if (owner.isBlank()) null else sharedPlanStore.uploadCover(owner, bytes) },
                    onBack = { navController.navigateUp() },
                    onSavePlan = { _, title, summary, visibility, cover, apps ->
                        owner.isNotBlank() && sharedPlanStore.addCollection(
                            title = title,
                            summary = summary,
                            apps = apps,
                            author = displayName,
                            authorId = owner,
                            model = model,
                            rom = rom,
                            visibility = visibility,
                            coverImage = cover,
                        ) != null
                    },
                    onSubmitRecommendation = { app ->
                        val identity = DeviceIdentity.current(deps.settings)
                        val author = DeviceIdentity.displayName(deps.settings)
                        val link = app.url.trim()
                        if (link.startsWith("https://")) {
                            communityRepository.addSuggestedApp(
                                name = app.name.ifBlank { app.packageName },
                                url = link,
                                summary = app.note.take(300).ifBlank { "来自分享集" },
                                category = "tools",
                                author = author,
                                authorId = identity.owner.ifEmpty { identity.token },
                            ) != null
                        } else false
                    },
                )
            }
            backPreviewComposable(route = Screen.SharedPlanEdit.route) { entry ->
                val editId = entry.arguments?.let { args ->
                    runCatching { args.read { if (contains("planId")) getString("planId").toLongOrNull() else null } }.getOrNull()
                } ?: 0L
                var editPlan by remember(editId) { mutableStateOf(sharedPlanStore.cachedList()?.firstOrNull { it.id == editId }) }
                var editOwner by remember(editId) { mutableStateOf("") }
                LaunchedEffect(editId) {
                    val identity = DeviceIdentity.current(deps.settings)
                    editOwner = identity.owner
                    if (editPlan == null) editPlan = sharedPlanStore.list(identity.owner)?.firstOrNull { it.id == editId }
                }
                val planToEdit = editPlan
                if (planToEdit == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(Res.string.share_empty)) }
                } else {
                    SharedPlanEditScreen(
                        plan = planToEdit,
                        store = sharedPlanStore,
                        platform = platform,
                        loadApps = { handler.loadApps() },
                        loadIcons = { handler.loadIcons().toList().associate { (packageName, icon) -> packageName to icon } },
                        pickImage = { platform.pickImage() },
                        uploadCover = { bytes ->
                            val identity = DeviceIdentity.current(deps.settings)
                            if (identity.owner.isBlank()) null else sharedPlanStore.uploadCover(identity.owner, bytes)
                        },
                        onBack = { navController.navigateUp() },
                        onSavePlan = { old, title, summary, visibility, cover, apps ->
                            if (old == null) false else sharedPlanStore.update(
                                id = old.id,
                                owner = editOwner,
                                title = title,
                                summary = summary,
                                visibility = visibility,
                                coverImage = cover,
                                apps = apps,
                            )
                        },
                        onSubmitRecommendation = { app ->
                            val identity = DeviceIdentity.current(deps.settings)
                            val author = DeviceIdentity.displayName(deps.settings)
                            val link = app.url.trim()
                            if (link.startsWith("https://")) {
                                communityRepository.addSuggestedApp(
                                    name = app.name.ifBlank { app.packageName },
                                    url = link,
                                    summary = app.note.take(300).ifBlank { "来自分享集" },
                                    category = "tools",
                                    author = author,
                                    authorId = identity.owner.ifEmpty { identity.token },
                                ) != null
                            } else false
                        },
                    )
                }
            }
            backPreviewComposable(route = Screen.SharedPlan.route) { entry ->
                // 一份分享方案的整页：id 是路径参数，读法与其它二级页一致。
                val sharedPlanId = entry.arguments?.let { a ->
                    runCatching { a.read { if (contains("planId")) getString("planId") else null } }.getOrNull()
                }?.toLongOrNull() ?: 0L
                var planAuthor by remember { mutableStateOf("") }
                var planIdentity by remember(writtenIdentity) { mutableStateOf(writtenIdentity.owner.ifEmpty { writtenIdentity.token }) }
                LaunchedEffect(Unit) {
                    planAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    planIdentity = identity.owner.ifEmpty { identity.token }
                }
                SharedPlanDetailScreen(
                    planId = sharedPlanId,
                    store = sharedPlanStore,
                    savedPlans = deps.savedSharedPlans,
                    platform = platform,
                    author = planAuthor,
                    authorId = planIdentity,
                    onNavigateBack = { navController.navigateUp() },
                    onManagePlan = { id -> navController.navigate(Screen.SharedPlanEdit.routeFor(id)) },
                    onDeletePlan = { id -> sharedPlanStore.delete(id) },
                    onSharePlan = { plan -> platform.openUrl("https://303562915.github.io/unicanta/#share/${plan.id}") },
                    onOpenCatalogApp = { source, key ->
                        navController.navigate(Screen.RecommendDetail.routeFor(source, key)) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            backPreviewComposable(route = Screen.RecommendDetail.route) { entry ->
                // 一个推荐条目的整页：来源（app / suggestion）和那一条的 id 都是路径参数，
                // 读法与其它二级页一致（Navigation 2.10 给的是 SavedState，不是 Bundle）。
                val args = entry.arguments
                val detailSource = args?.let { a ->
                    runCatching { a.read { if (contains("source")) getString("source") else null } }.getOrNull()
                }.orEmpty()
                val detailKey = args?.let { a ->
                    runCatching { a.read { if (contains("key")) getString("key") else null } }.getOrNull()
                }.orEmpty()
                val autoDownload = args?.let { a ->
                    runCatching { a.read { if (contains("download")) getString("download")?.toBoolean() else null } }.getOrNull()
                } ?: false
                // 身份与推荐页那一份取法完全相同：署名 + 身份号（评论、点赞、删除都按它算）+
                // 证明身份号的 token（删除自己写的评论要它）。
                var detailAuthor by remember { mutableStateOf("") }
                var detailIdentity by remember { mutableStateOf(Identity("")) }
                // 机型与系统：评论挂在这一页上，评论行前面那一列（「Redmi K70 · HyperOS 2」）就是
                // 从这里去的。取法与方案详情、应用详情完全一样，拿不到时留 null、评论就不带这一列。
                var detailProfile by remember { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(Unit) {
                    detailAuthor = DeviceIdentity.displayName(deps.settings)
                    detailIdentity = DeviceIdentity.current(deps.settings)
                    detailProfile = handler.deviceProfile()
                }
                RecommendDetailScreen(
                    source = detailSource,
                    key = detailKey,
                    platform = platform,
                    repository = communityRepository,
                    // 分享（私聊 / 群 / 复制链接）走社交后端：消息那条路在 SocialRepository 上。
                    social = socialRepository,
                    author = detailAuthor,
                    authorId = detailIdentity.owner.ifEmpty { detailIdentity.token },
                    token = detailIdentity.token,
                    // 评论里带上机型 / 系统：这一格问的是「这条在自己手机上好不好用」，没有机型就答不了。
                    profile = detailProfile,
                    onNavigateBack = { navController.navigateUp() },
                    // 认同 / 不认同：与推荐页那半用的是同一个后端调用，身份也取同一份
                    // （认出来的号码，认不出来时是 token）。
                    onVoteSuggestion = { id, agree ->
                        communityRepository.voteSuggestedApp(
                            id = id,
                            voter = detailIdentity.owner.ifEmpty { detailIdentity.token },
                            agree = agree,
                        )
                    },
                    // 没登记包名的条目（Via、社区投稿）靠名字在本机应用列表里对一次：列表已经在
                    // 内存里，不必再扫一遍全机。
                    resolvePackageByName = { name ->
                        val wanted = name.trim()
                        appListViewModel.apps.firstOrNull { info ->
                            val label = info.name.trim()
                            label.equals(wanted, ignoreCase = true) ||
                                label.replace(" ", "").equals(wanted.replace(" ", ""), ignoreCase = true) ||
                                // 目录里写的是全名、系统 label 可能只留前半截（"Via 浏览器" / "Via"）：
                                // 只允许"长的一方以前面这段开头"，且要求至少 3 个字符，避免单字乱撞。
                                (label.length >= 3 && wanted.startsWith(label, ignoreCase = true))
                        }?.packageName
                    },
                    setupGate = setupGate,
                    telemetry = deps.packageTelemetry,
                    autoDownload = autoDownload,
                )
            }
            backPreviewComposable(route = Screen.RecommendComment.route) { entry ->
                // 一条推荐评论：社区条目 + 评论号，进页后滚到写它的那一行上。
                // 参数读法与 [Screen.RecommendDetail] 那一块同源，只是 key 换成 suggestionId、
                // 多一个 commentId 交给页面去滚与闪。
                val args = entry.arguments
                // 评论的落点只可能是社区条目（`recommend_suggestions.id`）：目录条目没有评论线程。
                val detailSource = "suggestion"
                val detailKey = args?.let { a ->
                    runCatching {
                        a.read { if (contains("suggestionId")) getString("suggestionId") else null }
                    }.getOrNull()
                }.orEmpty()
                val commentId = args?.let { a ->
                    runCatching {
                        a.read { if (contains("commentId")) getString("commentId").toLongOrNull() else null }
                    }.getOrNull()
                } ?: 0L
                // 身份与推荐页那一份取法完全相同：署名 + 身份号（评论、点赞、删除都按它算）+
                // 证明身份号的 token（删除自己写的评论要它）。
                var detailAuthor by remember { mutableStateOf("") }
                var detailIdentity by remember { mutableStateOf(Identity("")) }
                // 机型与系统：评论挂在这一页上，评论行前面那一列（「Redmi K70 · HyperOS 2」）就是
                // 从这里去的。取法与方案详情、应用详情完全一样，拿不到时留 null、评论就不带这一列。
                var detailProfile by remember { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(Unit) {
                    detailAuthor = DeviceIdentity.displayName(deps.settings)
                    detailIdentity = DeviceIdentity.current(deps.settings)
                    detailProfile = handler.deviceProfile()
                }
                RecommendDetailScreen(
                    source = detailSource,
                    key = detailKey,
                    platform = platform,
                    repository = communityRepository,
                    // 分享（私聊 / 群 / 复制链接）走社交后端：消息那条路在 SocialRepository 上。
                    social = socialRepository,
                    author = detailAuthor,
                    authorId = detailIdentity.owner.ifEmpty { detailIdentity.token },
                    token = detailIdentity.token,
                    // 评论里带上机型 / 系统：这一格问的是「这条在自己手机上好不好用」，没有机型就答不了。
                    profile = detailProfile,
                    onNavigateBack = { navController.navigateUp() },
                    // 认同 / 不认同：与推荐页那半用的是同一个后端调用，身份也取同一份
                    // （认出来的号码，认不出来时是 token）。
                    onVoteSuggestion = { id, agree ->
                        communityRepository.voteSuggestedApp(
                            id = id,
                            voter = detailIdentity.owner.ifEmpty { detailIdentity.token },
                            agree = agree,
                        )
                    },
                    // 没登记包名的条目（Via、社区投稿）靠名字在本机应用列表里对一次：列表已经在
                    // 内存里，不必再扫一遍全机。
                    resolvePackageByName = { name ->
                        val wanted = name.trim()
                        appListViewModel.apps.firstOrNull { info ->
                            val label = info.name.trim()
                            label.equals(wanted, ignoreCase = true) ||
                                label.replace(" ", "").equals(wanted.replace(" ", ""), ignoreCase = true) ||
                                // 目录里写的是全名、系统 label 可能只留前半截（"Via 浏览器" / "Via"）：
                                // 只允许"长的一方以前面这段开头"，且要求至少 3 个字符，避免单字乱撞。
                                (label.length >= 3 && wanted.startsWith(label, ignoreCase = true))
                        }?.packageName
                    },
                    setupGate = setupGate,
                    telemetry = deps.packageTelemetry,
                    focusCommentId = commentId,
                )
            }
            // Saved links, comment links and restored routes must pass the same check as the hub.
            fun NavGraphBuilder.researchDestination(
                route: String,
                content: @Composable (NavBackStackEntry) -> Unit,
            ) {
                backPreviewComposable(route) { entry ->
                    key(research) {
                        if (research.hasAccess) {
                            content(entry)
                        } else {
                            ResearchApplicationScreen(
                                platform = platform,
                                status = research.status,
                                onSubmit = research::submit,
                                onBack = { navController.navigateUp() },
                                onRetry = if (research.loadFailed || research.emailLoadFailed) research::retry else null,
                                onOpenInvitation = { navController.navigate(Screen.ResearchInvitation.route) { launchSingleTop = true } },
                                emailBound = research.emailBound,
                                onOpenEmail = { navController.navigate(AccountRoute) { launchSingleTop = true } },
                            )
                        }
                    }
                }
            }
            researchDestination(Screen.ResearchApplication.route) { entry ->
                LaunchedEffect(entry) {
                    if (navController.currentBackStackEntry == entry) {
                        navController.popBackStack()
                        openResearchAirport()
                    }
                }
            }
            backPreviewComposable(Screen.ResearchInvitation.route) {
                key(research) {
                    ResearchInvitationScreen(
                        data = research.invitation,
                        loading = research.invitationLoading,
                        error = research.invitationLoadFailed,
                        onRefresh = { coroutineScope.launch { research.refreshInvitation() } },
                        onRedeem = { code ->
                            val redeemed = research.redeemInvitation(code)
                            if (redeemed) {
                                if (!navController.popBackStack(Screen.ResearchApplication.route, inclusive = true)) {
                                    navController.popBackStack()
                                }
                                openResearchAirport()
                            }
                            redeemed
                        },
                        onBack = { navController.navigateUp() },
                    )
                }
            }
            researchDestination(Screen.AirportDetail.route) { entry ->
                // 一条机场的整页：id 是路径参数。
                val airportId = entry.arguments?.let { a ->
                    runCatching {
                        a.read { if (contains("airportId")) getString("airportId").toLongOrNull() else null }
                    }.getOrNull()
                } ?: 0L
                var airportAuthor by remember { mutableStateOf("") }
                var airportIdentity by remember { mutableStateOf(Identity("")) }
                // 身份还没读出来时先别让详情页发请求（见 AirportDetailScreen 的 identityReady）。
                var airportIdentityReady by remember { mutableStateOf(false) }
                // 机型与系统：评论行前面那一列，取法与推荐详情、应用详情同一份。
                var airportProfile by remember { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(airportId) {
                    airportAuthor = DeviceIdentity.displayName(deps.settings)
                    airportIdentity = DeviceIdentity.current(deps.settings)
                    airportProfile = handler.deviceProfile()
                    airportIdentityReady = true
                }
                AirportDetailScreen(
                    airportId = airportId,
                    repository = communityRepository,
                    platform = platform,
                    // 与推荐页那两格共用同一份快照：进页先摆上它，投票 / 打分 / 取订阅写回它。
                    state = airportTabState,
                    author = airportAuthor,
                    authorId = airportIdentity.owner.ifEmpty { airportIdentity.token },
                    token = airportIdentity.token,
                    identityReady = airportIdentityReady,
                    // 机型 / 系统同上：这一格说的是「哪条线路在什么机器上掉了」，不带机型就只是抱怨。
                    profile = airportProfile,
                    onNavigateBack = { navController.navigateUp() },
                    // 点「由 X 分享」去他的主页：与方案详情页点上传者是同一个页面，看他还分享过什么。
                    onOpenUploader = { owner ->
                        if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
                    },
                    onOpenProfile = { owner ->
                        if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
                    },
                    setupGate = setupGate,
                    savedAirports = deps.savedAirports,
                    favoriteUpdates = deps.favoriteUpdates,
                    onSavedAirportsChanged = syncSavedAirports,
                )
            }
            researchDestination(Screen.AirportComment.route) { entry ->
                // 一条机场评论：「我的评论 / 最近评论」点进来，落在写它的那一行上。
                // 参数与上面那一块同源，只是多一个 commentId 交给页面去滚与闪。
                val airportId = entry.arguments?.let { a ->
                    runCatching {
                        a.read { if (contains("airportId")) getString("airportId").toLongOrNull() else null }
                    }.getOrNull()
                } ?: 0L
                val commentId = entry.arguments?.let { a ->
                    runCatching {
                        a.read { if (contains("commentId")) getString("commentId").toLongOrNull() else null }
                    }.getOrNull()
                } ?: 0L
                var targetAuthor by remember { mutableStateOf("") }
                var targetIdentity by remember { mutableStateOf(Identity("")) }
                var targetIdentityReady by remember { mutableStateOf(false) }
                var targetProfile by remember { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(airportId) {
                    targetAuthor = DeviceIdentity.displayName(deps.settings)
                    targetIdentity = DeviceIdentity.current(deps.settings)
                    targetProfile = handler.deviceProfile()
                    targetIdentityReady = true
                }
                AirportDetailScreen(
                    airportId = airportId,
                    repository = communityRepository,
                    platform = platform,
                    state = airportTabState,
                    author = targetAuthor,
                    authorId = targetIdentity.owner.ifEmpty { targetIdentity.token },
                    token = targetIdentity.token,
                    identityReady = targetIdentityReady,
                    profile = targetProfile,
                    onNavigateBack = { navController.navigateUp() },
                    onOpenUploader = { owner ->
                        if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
                    },
                    onOpenProfile = { owner ->
                        if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
                    },
                    setupGate = setupGate,
                    focusCommentId = commentId,
                    savedAirports = deps.savedAirports,
                    favoriteUpdates = deps.favoriteUpdates,
                    onSavedAirportsChanged = syncSavedAirports,
                )
            }
            researchDestination(Screen.Airports.route) { entry ->
                // 机场独立页（排行 / 众筹）：从设置页那一行进来，不再占底栏，所以顶栏带返回箭头。
                // 快照与机场详情页共用同一个实例，详情里投的票 / 取到的订阅回来直接是新的。
                var hubAuthor by remember { mutableStateOf("") }
                var hubIdentity by remember { mutableStateOf(Identity("")) }
                // 身份是挂起读的：读出来之前 `who` 是空串。以前那一趟请求照样发出去，
                // 随后 `who` 一变真值 effect 重启、把那一趟取消，取消被记成"没答上"，
                // 页面就先闪一句"机场列表没拉到"。这一个标记让那趟请求干脆别发。
                var hubIdentityReady by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    hubAuthor = DeviceIdentity.displayName(deps.settings)
                    hubIdentity = DeviceIdentity.current(deps.settings)
                    hubIdentityReady = true
                }
                AirportHubScreen(
                    platform = platform,
                    repository = communityRepository,
                    onNavigateBack = { navController.navigateUp() },
                    author = hubAuthor,
                    authorId = hubIdentity.owner.ifEmpty { hubIdentity.token },
                    state = airportTabState,
                    savedAirports = deps.savedAirports,
                    scrollResetKey = entry.id,
                    identityReady = hubIdentityReady,
                    onOpenAirport = { airport ->
                        navController.navigate(Screen.AirportDetail.routeFor(airport.id)) {
                            launchSingleTop = true
                        }
                    },
                    // 众筹「进群」：群也是我们自己的会话（Screen.ChatGroup），不跳任何外部链接。
                    onOpenGroup = { group ->
                        navController.navigate(Screen.ChatGroup.routeFor(group)) {
                            launchSingleTop = true
                        }
                    },
                    setupGate = setupGate,
                    dockedNavBar = dockedNavBar,
                    liquidGlass = liquidGlass,
                    lensSeeThrough = lensSeeThrough,
                )
            }
            backPreviewComposable(route = Screen.Posts.route) {
                // 帖子是独立一页：列表、编辑器、草稿都在里面。草稿走 deps.postDrafts
                // （按身份分开存本机），身份与推荐页那一半取的是同一套。
                var postsAuthor by remember { mutableStateOf("") }
                var postsIdentity by remember { mutableStateOf("") }
                var postsOwner by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    postsAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    postsOwner = identity.owner
                    postsIdentity = identity.owner.ifEmpty { identity.token }
                }
                PostsScreen(
                    platform = platform,
                    store = postStore,
                    drafts = deps.postDrafts,
                    replyDrafts = deps.postReplyDrafts,
                    uploadPostImage = { bytes -> communityRepository.uploadCommentImage(bytes) },
                    reads = deps.postReads,
                    // 详情页"上次读到哪儿"的本机记录（见 [PostPositionStore]）：
                    // 与已读痕迹同一个注入口径，三处 PostsScreen（列表 / 详情 / 编辑器）都传。
                    positions = deps.postPositions,
                    author = postsAuthor,
                    authorId = postsIdentity,
                    // 「分享方案」那一格：先列自己传过的方案，一份都没有才把最近的一批端上来，
                    // 免得一个刚装上的人点开只看到"还没有可分享的方案"。
                    loadPlans = {
                        val mine = if (postsOwner.isNotBlank()) {
                            communityRepository.plansByOwner(postsOwner)
                        } else {
                            emptyList()
                        }
                        if (mine.isNotEmpty()) mine else communityRepository.plansAll(limit = 50).orEmpty()
                    },
                    loadAirports = {
                        if (research.canReadMaterials()) communityRepository.airports(postsOwner) else emptyList()
                    },
                    loadSharedPlans = { sharedPlanStore.list(postsOwner) },
                    installedPackages = {
                        handler.loadApps().map { app -> app.packageName to app.name }
                    },
                    social = socialRepository,
                    shareOwner = postsOwner.ifBlank { postsIdentity },
                    onOpenProfile = { owner -> navController.navigate(Screen.Uploader.routeFor(owner)) },
                    // 列表顶上那张「GitHub AI 开源周榜」卡片：数据现拉 GitHub，点开是榜单详情。
                    weeklyRank = deps.weeklyRank,
                    onOpenWeeklyRank = { navController.navigate(Screen.WeeklyRank.route) },
                    // 底栏一级页面：不给返回箭头，离开靠点底栏别的格。
                    // 名字/头像没设完：帖子能写能存草稿，但发不出去（按钮灰掉 + 说一句为什么）。
                    setupGate = setupGate,
                    // 「创建话题」不再在列表页里原地换 pane：交给独立路由，那一页不挂底栏。
                    // 草稿 id 随独立编辑路由参数传递，再从同一 PostDraftStore 恢复。
                    onOpenCompose = { draft ->
                        navController.navigate(Screen.PostEditor.routeFor(draft?.id.orEmpty())) {
                            launchSingleTop = true
                        }
                    },
                    onOpenDrafts = { navController.navigate(Screen.PostDrafts.route) },
                    // 点一条帖子也不在列表页里原地换 pane：交给独立路由 `posts/detail/{id}`，
                    // 那一页不挂底栏（它不在 BOTTOM_BAR_ROUTES 里）。读帖时底下那排 Tab
                    // 与这条帖子无关，fluxdo 的 TopicDetailPage 同样是独立全屏页。
                    onOpenThread = { post -> navController.navigate(Screen.PostDetail.of(post.id)) },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenPackage = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    onOpenAirport = { id -> navController.navigate(Screen.AirportDetail.routeFor(id)) },
                )
            }
            backPreviewComposable(route = Screen.PostDrafts.route) {
                var draftsAuthor by remember { mutableStateOf("") }
                var draftsIdentity by remember { mutableStateOf("") }
                var draftsOwner by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    draftsAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    draftsOwner = identity.owner
                    draftsIdentity = identity.owner.ifEmpty { identity.token }
                }
                PostsScreen(
                    platform = platform,
                    store = postStore,
                    drafts = deps.postDrafts,
                    replyDrafts = deps.postReplyDrafts,
                    uploadPostImage = { bytes -> communityRepository.uploadCommentImage(bytes) },
                    reads = deps.postReads,
                    positions = deps.postPositions,
                    author = draftsAuthor,
                    authorId = draftsIdentity,
                    loadPlans = {
                        val mine = if (draftsOwner.isNotBlank()) communityRepository.plansByOwner(draftsOwner) else emptyList()
                        if (mine.isNotEmpty()) mine else communityRepository.plansAll(limit = 50).orEmpty()
                    },
                    loadAirports = {
                        if (research.canReadMaterials()) communityRepository.airports(draftsOwner) else emptyList()
                    },
                    weeklyRank = deps.weeklyRank,
                    onOpenWeeklyRank = null,
                    setupGate = setupGate,
                    draftsOnly = true,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenCompose = { draft -> navController.navigate(Screen.PostEditor.routeFor(draft?.id.orEmpty())) },
                    onOpenDrafts = null,
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenPackage = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    onOpenAirport = { id -> navController.navigate(Screen.AirportDetail.routeFor(id)) },
                )
            }
            backPreviewComposable(route = Screen.PostEditor.route) { entry ->
                val editorDraftId = entry.arguments?.let { args ->
                    runCatching { args.read { if (contains("draftId")) getString("draftId") else null } }.getOrNull()
                }.orEmpty()
                // 写新话题：**独立一页，不挂底栏**（见 BOTTOM_BAR_ROUTES —— 它不在那张表里）。
                // 编辑器、草稿、发布仍走 PostsScreen 那一份实现，这里只改变「起步停在哪一格」：
                // openEditorOnEnter 让它一进来就是编辑态，onEditorClosed 在取消/发布成功后
                // 把这一页弹回去。写东西时底栏那一排图标既没用又容易误触走掉，所以这里不要它。
                var editorAuthor by remember { mutableStateOf("") }
                var editorIdentity by remember { mutableStateOf("") }
                var editorOwner by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    editorAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    editorOwner = identity.owner
                    editorIdentity = identity.owner.ifEmpty { identity.token }
                }
                PostsScreen(
                    platform = platform,
                    store = postStore,
                    drafts = deps.postDrafts,
                    replyDrafts = deps.postReplyDrafts,
                    uploadPostImage = { bytes -> communityRepository.uploadCommentImage(bytes) },
                    reads = deps.postReads,
                    // 详情页"上次读到哪儿"的本机记录（见 [PostPositionStore]）：
                    // 与已读痕迹同一个注入口径，三处 PostsScreen（列表 / 详情 / 编辑器）都传。
                    positions = deps.postPositions,
                    author = editorAuthor,
                    authorId = editorIdentity,
                    loadPlans = {
                        val mine = if (editorOwner.isNotBlank()) {
                            communityRepository.plansByOwner(editorOwner)
                        } else {
                            emptyList()
                        }
                        if (mine.isNotEmpty()) mine else communityRepository.plansAll(limit = 50).orEmpty()
                    },
                    loadAirports = {
                        if (research.canReadMaterials()) communityRepository.airports(editorOwner) else emptyList()
                    },
                    loadSharedPlans = { sharedPlanStore.list(editorOwner) },
                    installedPackages = {
                        handler.loadApps().map { app -> app.packageName to app.name }
                    },
                    weeklyRank = deps.weeklyRank,
                    onOpenWeeklyRank = null,
                    setupGate = setupGate,
                    openEditorOnEnter = true,
                    initialDraftId = editorDraftId,
                    onEditorClosed = { navController.popBackStack() },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenPackage = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    onOpenAirport = { id -> navController.navigate(Screen.AirportDetail.routeFor(id)) },
                )
            }
            backPreviewComposable(route = Screen.PostDetail.route) { entry ->
                // 读一条帖子：**独立一页，不挂底栏**（它不在 BOTTOM_BAR_ROUTES 里）。
                // 详情、回帖、点赞、收藏、引用、跳楼仍然全走 PostsScreen 那一份实现，
                // 这里只把「起步停在哪一格」告诉它（openThreadOnEnter），并在它把详情关掉时
                // 把这一页弹回去（onThreadClosed）—— 这一页没有列表可退，退回列表才是对的。
                // 参数要从 `SavedState` 里 `read { }` 出来（多平台导航里 arguments 不是 Bundle，
                // 直接 `getString` 解析不到）；与本文件其它路由同一个写法。
                val detailPostId = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains(ARG_POST_ID)) getString(ARG_POST_ID) else null }
                        }.getOrNull()
                    }
                    ?.toLongOrNull() ?: 0L
                var detailAuthor by remember { mutableStateOf("") }
                var detailIdentity by remember { mutableStateOf("") }
                var detailOwner by remember { mutableStateOf("") }
                LaunchedEffect(detailPostId) {
                    detailAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    detailOwner = identity.owner
                    detailIdentity = identity.owner.ifEmpty { identity.token }
                }
                PostsScreen(
                    platform = platform,
                    store = postStore,
                    drafts = deps.postDrafts,
                    replyDrafts = deps.postReplyDrafts,
                    uploadPostImage = { bytes -> communityRepository.uploadCommentImage(bytes) },
                    reads = deps.postReads,
                    // 详情页"上次读到哪儿"的本机记录（见 [PostPositionStore]）：
                    // 与已读痕迹同一个注入口径，三处 PostsScreen（列表 / 详情 / 编辑器）都传。
                    positions = deps.postPositions,
                    author = detailAuthor,
                    authorId = detailIdentity,
                    loadPlans = {
                        val mine = if (detailOwner.isNotBlank()) {
                            communityRepository.plansByOwner(detailOwner)
                        } else {
                            emptyList()
                        }
                        if (mine.isNotEmpty()) mine else communityRepository.plansAll(limit = 50).orEmpty()
                    },
                    loadAirports = {
                        if (research.canReadMaterials()) communityRepository.airports(detailOwner) else emptyList()
                    },
                    loadSharedPlans = { sharedPlanStore.list(detailOwner) },
                    installedPackages = {
                        handler.loadApps().map { app -> app.packageName to app.name }
                    },
                    social = socialRepository,
                    shareOwner = detailOwner.ifBlank { detailIdentity },
                    onOpenProfile = { owner -> navController.navigate(Screen.Uploader.routeFor(owner)) },
                    weeklyRank = deps.weeklyRank,
                    onOpenWeeklyRank = null,
                    setupGate = setupGate,
                    // 起步就停在详情；返回箭头由详情那条顶栏自己画。
                    openThreadOnEnter = detailPostId,
                    onThreadClosed = { navController.popBackStack() },
                    // 相关帖子/别的帖子里点开另一条：在本页导航到新的详情，而不是页内切换，
                    // 否则人按返回会直接回到列表，中间那条帖子的位置就丢了。
                    onOpenThread = { post -> navController.navigate(Screen.PostDetail.of(post.id)) },
                    onOpenCompose = { draft -> navController.navigate(Screen.PostEditor.routeFor(draft?.id.orEmpty())) },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenPackage = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    onOpenAirport = { id -> navController.navigate(Screen.AirportDetail.routeFor(id)) },
                )
            }
            backPreviewComposable(route = Screen.WeeklyRank.route) {
                // 周榜是「帖子」页顶上那张卡片点进来的二级页：进页面就去 GitHub 拉一次。
                WeeklyRankScreen(
                    repository = deps.weeklyRank,
                    onNavigateBack = { navController.navigateUp() },
                    // 点一行就打开那个仓库的 GitHub 页面；地址来自 Search 返回的 html_url。
                    onOpenRepo = { url -> if (url.isNotBlank()) platform.openUrl(url) },
                )
            }
            backPreviewComposable(route = Screen.Store.route) {
                // 商城：积分、积分商城、兑换中心（CDK 码池）。机场页只管投票，钱的事都在这。
                //
                // 身份用启动时预热过的那一份做初值：这一页按身份查快照，`LaunchedEffect` 读完设置
                // 之前 `authorId` 一直是空串，那一帧就只能是加载圈（缓存明明就在盘上）。
                val bootIdentity = DeviceIdentity.remembered()
                var storeAuthor by remember { mutableStateOf("") }
                var storeIdentity by remember {
                    mutableStateOf(bootIdentity?.let { it.owner.ifEmpty { it.token } }.orEmpty())
                }
                LaunchedEffect(Unit) {
                    storeAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    storeIdentity = identity.owner.ifEmpty { identity.token }
                }
                StoreScreen(
                    platform = platform,
                    cdk = cdkStore,
                    author = storeAuthor,
                    authorId = storeIdentity,
                    // 名字/头像没设完：能看能买能兑换，但上不了架。
                    setupGate = setupGate,
                    // 从设置页那一行进来的二级页：顶栏要能回去。
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.CommentJury.route) {
                CommentJuryScreen(
                    repository = communityRepository,
                    viewer = writtenIdentity.owner,
                    onNavigateBack = { navController.navigateUp() },
                    onMessage = { line -> platform.showMessage(line) },
                    onPendingSeen = { reportId -> settingsViewModel.saveCommentJurySeenReportId(reportId) },
                    onOpenComment = { case ->
                        when (case.kind) {
                            COMMENT_KIND_APP -> navController.navigate(
                                Screen.AppComment.routeFor(case.target, case.commentId),
                            )
                            COMMENT_KIND_PLAN -> case.target.toLongOrNull()?.let { id ->
                                navController.navigate(Screen.PlanComment.routeFor(id, case.commentId))
                            }
                            COMMENT_KIND_AIRPORT -> case.target.toLongOrNull()?.let { id ->
                                navController.navigate(Screen.AirportComment.routeFor(id, case.commentId))
                            }
                            COMMENT_KIND_RECOMMEND -> navController.navigate(Screen.Recommendations.route)
                            else -> Unit
                        }
                    },
                )
            }
            backPreviewComposable(route = Screen.Logs.route) {
                LogsScreen(
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.About.route) {
                AboutScreen(
                    platform = platform,
                    settingsViewModel = settingsViewModel,
                    onNavigateBack = { navController.navigateUp() },
                    // What the start-up read already knows, so the row can say "there is one" before
                    // the tap that checks: the dot is the guide, the check is what confirms it.
                    updateAvailable = updateAvailable,
                    // 连点版本号那个隐藏手势已经不需要了：全选现在默认隐藏、勾一个应用就出现，
                    // 所以这里不再传 onVersionTap（默认空实现），关于页照样只画版本号。
                    // 更新的那份实现与状态：这一页只画它，不再自己发请求，所以自动下载也有动画。
                    updateCenter = updateCenter,
                    // 「贡献者」那一行现在是赞助榜：点开就地展开（与「最近更新」同一个做法）。
                    // 只在展开时才去拉榜，折叠时不发请求。
                    sponsors = sponsorStore,
                    onOpenProfile = { person -> navController.navigate(Screen.Uploader.routeFor(person)) },
                    // Android 打开嵌入的 TelemetryCleaner 原版完整页面；其他平台保留共享版指南。
                    onOpenTelemetryGuide = {
                        if (!platform.openTelemetryCleaner()) navController.navigate(Screen.TelemetryGuide.route)
                    },
                    onOpenHaoka = { navController.navigate(Screen.Haoka.route) },
                    onOpenBugFeedback = { navController.navigate(Screen.BugFeedback.route) { launchSingleTop = true } },
                )
            }
            backPreviewComposable(route = Screen.BugFeedback.route) {
                val store = remember(deps.httpClient, deps.settings) {
                    BugFeedbackStore(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
                }
                BugFeedbackScreen(
                    platform = platform,
                    store = store,
                    identityUserId = writtenIdentity.userId,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Haoka.route) {
                HaokaScreen(
                    platform = platform,
                    repository = deps.haoka,
                    watchStore = deps.haokaWatches,
                    onOpenUpdates = { navController.navigate(Screen.HaokaUpdates.route) },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.HaokaUpdates.route) {
                HaokaUpdatesScreen(
                    store = deps.haokaWatches,
                    repository = deps.haoka,
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.TelemetryGuide.route) {
                var telemetryUsers by remember { mutableStateOf(emptyList<DeviceUser>()) }
                var telemetryUserId by remember(handler.privilegeKind) { mutableStateOf(handler.selectedUserId) }
                val telemetryPermissionProbe = rememberTelemetryPermissionProbe(telemetryUserId)
                LaunchedEffect(handler.privilegeKind) {
                    telemetryUsers = handler.availableUsers()
                    telemetryUserId = handler.selectedUserId
                }
                TelemetryGuideScreen(
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                    loadApps = { handler.loadApps() },
                    onUninstall = { pkg -> handler.uninstallApps(listOf(pkg)).toList() },
                    onRestore = { pkg -> handler.reinstallApps(listOf(pkg)).toList() },
                    isAuthorized = handler.isAuthorized,
                    listRestricted = handler.appListRestricted,
                    userId = telemetryUserId,
                    users = telemetryUsers,
                    onUserSelected = { id ->
                        coroutineScope.launch {
                            handler.selectUser(id)
                            telemetryUserId = handler.selectedUserId
                            appListViewModel.selectedApps.clear()
                        }
                    },
                    permissionProbe = telemetryPermissionProbe,
                    permissionProbeSupported = true,
                )
            }
            backPreviewComposable(route = Screen.FrozenPool.route) {
                // 冻结池：网格 + 标签页，点一下启动、长按出菜单。它不占底栏，
                // 从应用页右上角菜单或「我的」页进，所以顶栏画返回箭头。
                FrozenPoolScreen(
                    handler = handler,
                    platform = platform,
                    appListViewModel = appListViewModel,
                    settingsViewModel = settingsViewModel,
                    onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Theme.route) {
                ThemeScreen(
                    settingsViewModel = settingsViewModel,
                    onNavigateBack = { navController.navigateUp() },
                    // 色板第一格「跟随系统」要读 Android 12+ 的动态色；桌面 / 网页那边是 0。
                    systemAccentArgb = platform.systemAccentArgb(),
                )
            }
            backPreviewComposable(route = Screen.DeletionList.route) {                // 同步云端要带身份：异步读，读到之前 owner 空，开关点下去后端会拒，再点一下就有。
                var deletionIdentity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { deletionIdentity = DeviceIdentity.current(deps.settings) }
                DeletionListScreen(
                    deletionList = deps.deletionList,
                    platform = platform,
                    repository = communityRepository,
                    owner = deletionIdentity.owner,
                    token = deletionIdentity.token,
                    // 同步时把机型一起传：别人点进这份记录，标记才是按这台机的规则算的。
                    deviceProfile = { deps.handler.deviceProfile() },
                    onNavigateBack = { navController.navigateUp() },
                    // 恢复走「未安装 / 冻结」页那同一条路：一个包装回来是 REINSTALL，冻回去的启用是 ENABLE。
                    onRestore = { packageName, kind ->
                        appListViewModel.applyPackages(
                            packageNames = listOf(packageName),
                            kind = kind,
                        )
                    },
                    // 点备份那一刻的两份名单，口径与「未安装」「停用」两格完全一致：都读应用列表同一份扫描结果
                    // （`MATCH_UNINSTALLED_PACKAGES` 扫回来、`installed` 为假的就是未安装）。
                    currentSnapshot = {
                        val frozen = appListViewModel.apps
                            .filter { it.isDisabledByUser && !it.isUninstalled }
                            .map { it.toBackupApp() }
                        // 卸载那一格：整个应用列表里现在算"未安装"的包，不按 Canta 自己的记录算——
                        // 按记录算会漏掉卸载失败的、别的工具删掉的、记录被清过的，于是只有一两个。
                        val gone = appListViewModel.apps
                            .filter { it.isUninstalled }
                            .map { it.toBackupApp() }
                        deps.deletionList.snapshotFrom(gone.map { it to true }, frozen)
                    },
                    deviceLabel = { appListViewModel.deviceLabel() },
                    // 救急用的文件：删掉的包还在系统分区里，恢复命令得在电脑上跑。
                    // 生成的批处理交给分享面板（发到电脑），打不开面板的构建就留在下载目录。
                    // 入口在这一页（原来是设置页里并排的一格），因为它要恢复的正是这一页记下的东西。
                    onExportRestoreScript = { mode ->
                        coroutineScope.launch {
                            val exported = deps.history.shareRestoreScript(mode)
                            platform.showMessage(
            restoreExportMessage(
                exported,
                txtRxDoneAll,
                txtRxDoneN,
                txtRxDoneEmpty,
                txtRxSaved,
                txtRxUnsupported,
            ),
        )
                        }
                    },
                )
            }
            backPreviewComposable(route = Screen.Mine.route) {
                val mineIdentity = writtenIdentity
                MineScreen(
                    settingsViewModel = settingsViewModel,
                    onOpenSettings = { navController.navigate(Screen.Settings.route) },
                    onOpenMyComments = { navController.navigate(Screen.MyComments.route) },
                    onOpenAbout = { navController.navigate(Screen.About.route) },
                    // 身份卡上的**头像**与**右边那支笔**才进改资料那一页：改名与换头像都在那儿。
                    onOpenProfile = { navController.navigate(Screen.Profile.route) },
                    onOpenAccount = { navController.navigate(AccountRoute) },
                    // 身份卡正文（名字那一片）去**我自己的个人主页**：别人点我名字看到的就是那一页
                    // （作品、收藏、关注、留言）。
                    //
                    // **不要拿 token 兜底**：还没绑号时（首启没走完 bind、绑定失败、离线）`owner` 是空的，
                    // 而 `token` 一定有值——它落到 `user/<token>` 上就是把这个安装的私钥当昵称画在
                    // 封面上（看图床推地址、进导航路由、进 ScreenCache 键），而且那一页连人都查不到。
                    // 号还没到就什么都不做，点第二下就有了（和 `CantaApp` 里别的「看某人主页」同一个写法）。
                    onOpenMyHome = {
                        val me = mineIdentity.owner
                        if (me.isNotEmpty()) {
                            navController.navigate(Screen.Uploader.routeFor(me)) { launchSingleTop = true }
                        }
                    },
                    // 商城入口在这一页（底栏那一格已经撤掉）：积分、积分商城、兑换中心都在那一页。
                    onOpenStore = { navController.navigate(Screen.Store.route) { launchSingleTop = true } },
                    onOpenCommentJury = {
                        navController.navigate(Screen.CommentJury.route) { launchSingleTop = true }
                    },
                    // 应用推荐 / 机场：两页都整页搬出底栏，入口和商城一样在这一页（二级页，顶栏带返回箭头）。
                    onOpenRecommendations = {
                        navController.navigate(Screen.Recommendations.route) { launchSingleTop = true }
                    },
                    researchStatus = research.status,
                    researchHasAccess = research.hasAccess,
                    onOpenResearchInvitation = {
                        navController.navigate(Screen.ResearchInvitation.route) { launchSingleTop = true }
                    },
                    onOpenResearch = openResearch@{
                        if (research.hasAccess) {
                            openResearchAirport()
                        } else {
                            navController.navigate(Screen.ResearchApplication.route) { launchSingleTop = true }
                        }
                    },
                    onOpenHyperOSCatalog = {
                        navController.navigate(Screen.HyperOSCatalog.route) { launchSingleTop = true }
                    },
                    onOpenTelemetryGuide = {
                        if (!platform.openTelemetryCleaner()) navController.navigate(Screen.TelemetryGuide.route)
                    },
                    // 兜底过的地址（存着为空就按身份号推），清完应用数据这张卡也不会退回首字。
                    avatarUrl = shownAvatarUrl,
                    unreadReplies = unreadReplies,
                    // Same dot as the bar's: the about page behind this row is where updates live.
                    updateAvailable = updateAvailable,
                    communityRepository = communityRepository,
                    owner = mineIdentity.owner,
                    // 收藏页里有内容更新：在「收藏」这一行点一个红点，和「关于」那行的更新点一个道理。
                    favoritesUpdated = favoritesUpdated,
                    // 收藏页：方案与帖子两栏，都只在本机（见 PlanSavedStore / PostReadStore）。
                    onOpenFavorites = { navController.navigate(Screen.Favorites.route) },
                    // 冻结池：和 Hail 首页一样，池子里与设备上冻着的应用都在那一页，
                    // 点一下冻结/解冻。「其他冻结」已并入这一页，不再有第二个入口。
                    onOpenFrozen = { navController.navigate(Screen.FrozenPool.route) },
                    // 称号页：所有称号与条件；带自己的身份号进，页面直接画自己的进度。
                    onOpenTitles = {
                        navController.navigate(Screen.Titles.routeFor(mineIdentity.owner)) {
                            launchSingleTop = true
                        }
                    },
                    onOpenBatteryHealth = {
                        navController.navigate(Screen.BatteryHealth.route) { launchSingleTop = true }
                    },
                )
            }
            backPreviewComposable(route = Screen.HyperOSCatalog.route) {
                val hyperOSReviewStore = remember {
                    HyperOSReviewStore(deps.httpClient, identityToken = { DeviceIdentity.ensure(deps.settings) })
                }
                var hyperOSProfile by remember { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(Unit) { hyperOSProfile = runCatching { handler.deviceProfile() }.getOrNull() }
                HyperOSCatalogScreen(
                    store = hyperOSCatalogStore,
                    repository = communityRepository,
                    postStore = postStore,
                    reviewStore = hyperOSReviewStore,
                    profile = hyperOSProfile,
                    onOpenPost = { id -> navController.navigate(Screen.PostDetail.of(id)) },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.BatteryHealth.route) {
                BatteryHealthScreen(
                    platform = platform,
                    store = batteryHealthStore,
                    owner = writtenIdentity.owner,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Titles.route) { entry ->
                // 身份号是路径参数；空身份用 `-` 占位（页面把它当空串，只画介绍）。
                val raw = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("owner")) getString("owner") else null }
                        }.getOrNull()
                    }.orEmpty()
                TitlesScreen(
                    store = titleStore,
                    // 称号归路由中的用户；个人排行始终跟随当前登录账号。
                    owner = (if (raw == "-") "" else raw).ifEmpty { writtenIdentity.owner },
                    viewer = writtenIdentity.owner,
                    onNavigateBack = { navController.navigateUp() },
                    onOpenProfile = { profileOwner -> navController.navigate(Screen.Uploader.routeFor(profileOwner)) },
                    ambassadorStore = promotionAmbassadorStore,
                    platform = platform,
                )
            }
            backPreviewComposable(route = AccountRoute) {
                val devices = remember {
                    AccountDevices(deps.httpClient, { DeviceIdentity.ensure(deps.settings) }, { platform.deviceKey() })
                }
                AccountCenter(
                    owner = writtenIdentity.owner,
                    emailStore = userEmailStore,
                    devices = devices,
                    onEmailLogin = { email, password, userId ->
                        settingsViewModel.loginWithEmail(userEmailStore, email, password, userId)
                    },
                    onEmailCodeLogin = { email, code, userId ->
                        settingsViewModel.loginWithEmailCode(userEmailStore, email, code, userId)
                    },
                    onEmailSwitch = { email, userId ->
                        settingsViewModel.switchLinkedAccount(userEmailStore, email, userId)
                    },
                    onSet = { settingsViewModel.setRecoveryCode(it) },
                    onRestore = { settingsViewModel.restoreWithRecoveryCode(it) },
                    onBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Profile.route) {
                val profileIdentity = writtenIdentity
                var profilePlanCount by remember(profileIdentity) { mutableStateOf<Int?>(null) }
                var profileCommentCount by remember(profileIdentity) { mutableStateOf<Int?>(null) }
                var profileBio by remember(profileIdentity) { mutableStateOf("") }
                val myName by settingsViewModel.userName.collectAsStateWithLifecycle()
                LaunchedEffect(profileIdentity) {
                    val owner = profileIdentity.owner
                    if (owner.isNotEmpty()) {
                        // 简介从主页接口读：进「编辑资料」页时预填当前简介。
                        profileBio = runCatching {
                            socialRepository.userProfile(owner)?.bio.orEmpty()
                        }.getOrDefault("")
                        // 两次读各自成败：一次失败不该把另一个数字也变成 null。
                        profilePlanCount =
                            (communityRepository.plansByOwnerResult(owner) as? PlansByOwnerResult.Success)
                                ?.plans?.size
                        // 评论是分页的（第一页 + 有没有下一页）：这里只取第一页的条数，
                        // hasMore 不影响显示，页面那一行只是"大概写了多少"。
                        profileCommentCount = runCatching {
                            communityRepository.myCommentsPage(owner, profileIdentity.token).items.size
                        }.getOrNull()
                    }
                }
                ProfileScreen(
                    onOpenAccount = { navController.navigate(AccountRoute) },
                    // 头像上传走图床，那条路在 SocialRepository 上（PlanRepository 没有上传口）。
                    repository = socialRepository,
                    owner = profileIdentity.owner,
                    userName = myName,
                    // 这张照片在「我的」页和这个头像上是同一张，兜底也在同一处做：
                    // 存着的直链为空时按身份号推图床地址（理由见上面那道闸）。
                    avatarUrl = shownAvatarUrl,
                    planCount = profilePlanCount,
                    commentCount = profileCommentCount,
                    bio = profileBio,
                    onSaveName = { name -> settingsViewModel.saveUserName(name) },
                    // 上传成功就在这儿落盘：头像直链存进设置，两处头像一起换成新的。
                    onAvatarSaved = { url -> settingsViewModel.saveAvatarUrl(url) },
                    // 相册与压缩都来自平台层，和聊天发图那两处接的是同一个实现。
                    pickImage = { platform.pickImage() },
                    // 预览用的是聊天那套压缩（长边 ≤2048、≤400KB）：裁剪框摆在这张缩图上，原图太大会 OOM。
                    compressImage = { bytes -> platform.compressImage(bytes, ImageBed.AVATAR_PREVIEW_BYTES) },
                    // 真正落地的是头像专用那一条：裁方 + 缩到 256 + 压到 200KB 以内。
                    compressAvatar = { bytes, crop ->
                        platform.compressAvatar(bytes, crop, ImageBed.AVATAR_MAX_BYTES)
                    },
                    onNavigateBack = { navController.navigateUp() },
                    // 没设名字/头像就发不了言，这一页是设它们的地方。
                    setupGate = setupGate,
                )
            }
            backPreviewComposable(route = Screen.Settings.route) {
                val fakeScores by appListViewModel.fakeScoresEnabled.collectAsStateWithLifecycle()
                var deviceUsers by remember { mutableStateOf(emptyList<DeviceUser>()) }
                var selectedUserId by remember(handler.privilegeKind) { mutableStateOf(handler.selectedUserId) }
                // The chooser's own list, read when it opens and again after every action in it:
                // each action ends in another app (the root manager's prompt, Stellar's service),
                // so nothing here changes until the user comes back from it.
                var showPrivilegeChooser by remember { mutableStateOf(false) }
                var privilegeChoices by remember { mutableStateOf(emptyList<PrivilegeChoice>()) }
                val reloadPrivilegeChoices: () -> Unit = {
                    coroutineScope.launch { privilegeChoices = handler.privilegeChoices() }
                }
                // Said when the manager answers no: a press that changes nothing on screen reads as
                // a broken button, while the fix (allow it in the manager, or the phone is not
                // rooted) is somewhere else entirely.
                val privilegeRefused = stringResource(Res.string.privilege_root_refused)
                val privilegeOpened = stringResource(Res.string.privilege_root_opened)
                LaunchedEffect(showPrivilegeChooser) {
                    if (showPrivilegeChooser) privilegeChoices = handler.privilegeChoices()
                }
                if (showPrivilegeChooser) {
                    PrivilegeChooserDialog(
                        choices = privilegeChoices,
                        onDismiss = { showPrivilegeChooser = false },
                        onRefresh = reloadPrivilegeChoices,
                        onGrantRoot = {
                            // The root manager's own prompt is the grant, and only the handler can
                            // raise it: the dialog gets out of its way and the answer is read back
                            // once it has been given. `authorize`, not `requestAuthorization`, because
                            // the chain settles once: a root grant given here has to take over from
                            // Shizuku now, not wait for the next launch.
                            showPrivilegeChooser = false
                            coroutineScope.launch {
                                val granted = handler.authorize(PrivilegeKind.ROOT)
                                if (!granted) {
                                    // The grant belongs to the manager, and it has no API to be
                                    // called into: opening its screen is the only way to help. The
                                    // message says which of the two happened, so "nothing changed"
                                    // never has to be guessed at.
                                    val opened = ROOT_MANAGER_PACKAGES.any { platform.openApp(it) }
                                    platform.showMessage(if (opened) privilegeOpened else privilegeRefused)
                                }
                                privilegeChoices = handler.privilegeChoices()
                                selectedUserId = handler.selectedUserId
                                deps.history.selectUser(selectedUserId)
                                appListViewModel.loadApps()
                            }
                        },
                        onOpenManager = { kind ->
                            if (kind == PrivilegeKind.DHIZUKU) {
                                // Dhizuku has no service to start: when it is up, the grant is given
                                // in its own approval screen, which the handler raises. When it is
                                // not up (never activated, or stopped), opening the app is the only
                                // step that helps, so that is the fallback.
                                coroutineScope.launch {
                                    showPrivilegeChooser = false
                                    val granted = handler.authorize(PrivilegeKind.DHIZUKU)
                                    if (!granted) {
                                        val opened = platform.openApp(DHIZUKU_PACKAGE)
                                        if (!opened) platform.openUrl(DHIZUKU_URL)
                                    }
                                    privilegeChoices = handler.privilegeChoices()
                                    if (granted) {
                                        selectedUserId = handler.selectedUserId
                                        deps.history.selectUser(selectedUserId)
                                        appListViewModel.loadApps()
                                    }
                                }
                            } else {
                                // The manager's own app is the only place its service can be started
                                // or Canta allowed, so open it; the releases page stays as the
                                // fallback for a phone that has neither manager installed.
                                val opened =
                                    platform.openApp(STELLAR_PACKAGE) || platform.openApp(SHIZUKU_PACKAGE)
                                if (!opened) platform.openUrl(STELLAR_URL)
                            }
                        },
                        onDownload = { kind ->
                            when (kind) {
                                PrivilegeKind.SHIZUKU -> platform.openUrl(STELLAR_URL)
                                PrivilegeKind.DHIZUKU -> platform.openUrl(DHIZUKU_URL)
                                // Root has nothing to download; its row never offers this.
                                else -> Unit
                            }
                        },
                        onSwitch = { kind ->
                            // A route that already holds its grant needs no screen of its own: the
                            // chain moves onto it, and the settings row names it from then on.
                            coroutineScope.launch {
                                showPrivilegeChooser = false
                                handler.authorize(kind)
                                privilegeChoices = handler.privilegeChoices()
                                selectedUserId = handler.selectedUserId
                                deps.history.selectUser(selectedUserId)
                                appListViewModel.loadApps()
                            }
                        },
                        onOpenDhizukuGuide = {
                            if (!platform.openTelemetryDhizukuGuide()) {
                                platform.openUrl("https://github.com/iamr0s/Dhizuku/discussions/16")
                            }
                        },
                    )
                }
                LaunchedEffect(handler.privilegeKind) {
                    deviceUsers = handler.availableUsers()
                    selectedUserId = handler.selectedUserId
                    deps.history.selectUser(selectedUserId)
                }
                SettingsScreen(
                    platform = platform,
                    onNavigateBack = { navController.navigateUp() },
                    settingsViewModel = settingsViewModel,
                    deviceUsers = deviceUsers,
                    selectedUserId = selectedUserId,
                    fakeScores = fakeScores,
                    onFakeScoresChange = appListViewModel::setFakeScores,
                    // What is granting the privilege right now, so the page can name it instead of
                    // leaving the user to guess between root and Stellar/Shizuku.
                    privilegeKind = handler.privilegeKind,
                    // Tapping the row opens the chooser, so the user decides between root and
                    // Stellar/Shizuku instead of being handed whichever the chain picked.
                    privilegeChoices = privilegeChoices,
                    onOpenPrivilegeChooser = { showPrivilegeChooser = true },
                    onUserSelected = { id ->
                        coroutineScope.launch {
                            handler.selectUser(id)
                            selectedUserId = handler.selectedUserId
                                    deps.history.selectUser(selectedUserId)
                            appListViewModel.selectedApps.clear()
                            appListViewModel.loadApps()
                        }
                    },
                    onOpenTheme = { navController.navigate(Screen.Theme.route) },
                    onOpenDeletionList = { navController.navigate(Screen.DeletionList.route) },
                    // 应用推荐 / 机场不从这里进：它们在「我的」页（见上面的 MineScreen 那一段）。
                )
            }
            backPreviewComposable(route = Screen.PlanComment.route) { entry ->
                // A plan opened on one of its comments: the same page, plus the thread to lead with.
                val args = entry.arguments
                val planId = args?.let { a ->
                    runCatching { a.read { if (contains("planId")) getString("planId").toLongOrNull() else null } }
                        .getOrNull()
                } ?: 0L
                val commentId = args?.let { a ->
                    runCatching { a.read { if (contains("commentId")) getString("commentId").toLongOrNull() else null } }
                        .getOrNull()
                } ?: 0L
                PlanDetailRoute(
                    planId = planId,
                    anchorCommentId = commentId,
                    navController = navController,
                    handler = handler,
                    deps = deps,
                    communityRepository = communityRepository,
                    socialRepository = socialRepository,
                    appListViewModel = appListViewModel,
                    platform = platform,
                    setupGate = setupGate,
                )
            }
            backPreviewComposable(route = Screen.PlanDetail.route) { entry ->
                // Navigation 2.10 hands out a SavedState, not a Bundle: read it the same way the
                // navigation library itself does. The id is an undeclared path argument, so it
                // arrives as a plain string.
                val planId = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("planId")) getString("planId").toLongOrNull() else null }
                        }.getOrNull()
                    } ?: 0L
                PlanDetailRoute(
                    planId = planId,
                    anchorCommentId = 0L,
                    navController = navController,
                    handler = handler,
                    deps = deps,
                    communityRepository = communityRepository,
                    socialRepository = socialRepository,
                    appListViewModel = appListViewModel,
                    platform = platform,
                    setupGate = setupGate,
                )
            }
            backPreviewComposable(route = Screen.AppComment.route) { entry ->
                // An app page opened on one of its comments: the same page plus the comment to lead
                // with. Both segments are undeclared path arguments, read the way navigation does.
                val args = entry.arguments
                val packageName = args?.let { a ->
                    runCatching { a.read { if (contains("package")) getString("package") else null } }.getOrNull()
                }.orEmpty()
                val commentId = args?.let { a ->
                    runCatching { a.read { if (contains("commentId")) getString("commentId").toLongOrNull() else null } }
                        .getOrNull()
                } ?: 0L
                AppDetailRoute(
                    packageName = packageName,
                    anchorCommentId = commentId,
                    navController = navController,
                    handler = handler,
                    deps = deps,
                    communityRepository = communityRepository,
                    socialRepository = socialRepository,
                    appListViewModel = appListViewModel,
                    platform = platform,
                    mainViewModel = mainViewModel,
                    settingsViewModel = settingsViewModel,
                    setupGate = setupGate,
                    onSavedAppsChanged = syncSavedApps,
                )
            }
            backPreviewComposable(route = Screen.AppDetail.route) { entry ->
                // The package name is an undeclared path argument, read the way navigation
                // itself reads it.
                val packageName = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("package")) getString("package") else null }
                        }.getOrNull()
                    }.orEmpty()
                AppDetailRoute(
                    packageName = packageName,
                    anchorCommentId = 0L,
                    navController = navController,
                    handler = handler,
                    deps = deps,
                    communityRepository = communityRepository,
                    socialRepository = socialRepository,
                    appListViewModel = appListViewModel,
                    platform = platform,
                    mainViewModel = mainViewModel,
                    settingsViewModel = settingsViewModel,
                    setupGate = setupGate,
                    onSavedAppsChanged = syncSavedApps,
                )
            }
            backPreviewComposable(route = Screen.Uploader.route) { entry ->
                // The identity number is an undeclared path argument, like every other page's key.
                val owner = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("owner")) getString("owner") else null }
                        }.getOrNull()
                    }.orEmpty()
                val profileIdentity = writtenIdentity
                UserProfileScreen(
                    repository = communityRepository,
                    social = socialRepository,
                    owner = owner,
                    viewer = profileIdentity.owner,
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenChat = { peer ->
                        // 从主页点私信：开一个会话再进去，dm_open 对已有会话是复用的。
                        coroutineScope.launch {
                            val self = profileIdentity.owner
                            val opened = if (self.isNotEmpty()) socialRepository.openDm(self, peer) else null
                            if (opened != null && opened > 0L) {
                                navController.navigate(Screen.Chat.routeFor(opened))
                            } else {
                                platform.showMessage(txtDmFailed)
                            }
                        }
                    },
                    onNavigateBack = { navController.navigateUp() },
                    // 看自己的主页时那一行是「编辑资料」而不是关注/私聊：落到改名换头像那一页。
                    onEditProfile = { navController.navigate(Screen.Profile.route) },
                    onOpenFollows = { followers ->
                        navController.navigate(Screen.FollowList.routeFor(owner, followers))
                    },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                    // 主页作品与收藏都用方案卡，星写在本机（见 PlanSavedStore）。
                    savedPlans = deps.savedPlans,
                    onOpenDeletion = { o -> navController.navigate(Screen.DeletionRecord.routeFor(o)) },
                    // 主页那一行称号：进称号页看他的全部称号与进度。
                    onOpenTitles = { o -> navController.navigate(Screen.Titles.routeFor(o)) },
                    // 点「赞助者」那枚称号查明细（金额 / 时间 / 留言）。
                    titleStore = titleStore,
                    // 「最近评论」点一条：落到那条评论所在的方案页 / 应用页，并停在这一条上。
                    onOpenPlanComment = { id, commentId ->
                        navController.navigate(Screen.PlanComment.routeFor(id, commentId))
                    },
                    onOpenAppComment = { pkg, commentId ->
                        navController.navigate(Screen.AppComment.routeFor(pkg, commentId))
                    },
                    // 机场 / 推荐那两种以前点了没反应（页面里只给了句提示），现在各有一条带评论号的
                    // 路由：进页后滚到那一行并闪两下（见 rememberCommentAnchorHighlight）。
                    onOpenAirportComment = { id, commentId ->
                        navController.navigate(Screen.AirportComment.routeFor(id, commentId))
                    },
                    onOpenRecommendComment = { id, commentId ->
                        navController.navigate(Screen.RecommendComment.routeFor(id, commentId))
                    },
                )
            }
            backPreviewComposable(route = Screen.DeletionRecord.route) { entry ->
                // 身份号与其它页一样是不声明的路径参数。
                val owner = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("owner")) getString("owner") else null }
                        }.getOrNull()
                    }.orEmpty()
                DeletionRecordScreen(
                    repository = communityRepository,
                    viewer = writtenIdentity.owner,
                    owner = owner,
                    onNavigateBack = { navController.navigateUp() },
                    // 图标与名称按本机应用列表查；本机没有的包退成包名。点进那个包的应用详情页。
                    apps = appListViewModel.apps,
                    onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    // 行上「推荐 / 进阶 / 专家 / 危险」级别徽标：按包名查精简名单，本机没装的包也有。
                    loadBadges = { deps.bloatRepository.local() },
                )
            }
            backPreviewComposable(route = Screen.DescriptionFix.route) { entry ->
                // The package name is the same undeclared path argument the app page reads.
                val packageName = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("package")) getString("package") else null }
                        }.getOrNull()
                    }.orEmpty()
                var fixAuthor by remember { mutableStateOf("") }
                var fixIdentity by remember { mutableStateOf("") }
                LaunchedEffect(packageName) {
                    fixAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    fixIdentity = identity.owner.ifEmpty { identity.token }
                }
                val fixedApp = appListViewModel.apps.firstOrNull { it.packageName == packageName }
                DescriptionFixScreen(
                    packageName = packageName,
                    appName = fixedApp?.name ?: packageName,
                    publishedDescription = fixedApp?.description.orEmpty(),
                    repository = communityRepository,
                    author = fixAuthor,
                    authorId = fixIdentity,
                    // 没设名字/头像就发不了新修正：页面据此把发送键灰掉。
                    setupGate = setupGate,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.LevelFix.route) { entry ->
                val packageName = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("package")) getString("package") else null }
                        }.getOrNull()
                    }.orEmpty()
                var levelAuthor by remember { mutableStateOf("") }
                var levelIdentity by remember(writtenIdentity) { mutableStateOf(writtenIdentity.owner.ifEmpty { writtenIdentity.token }) }
                LaunchedEffect(packageName) {
                    levelAuthor = DeviceIdentity.displayName(deps.settings)
                    val identity = DeviceIdentity.current(deps.settings)
                    levelIdentity = identity.owner.ifEmpty { identity.token }
                }
                val levelApp = appListViewModel.apps.firstOrNull { it.packageName == packageName }
                LevelFixScreen(
                    packageName = packageName,
                    appName = levelApp?.name ?: packageName,
                    // 名单现在给的级别：从列表里那份已经叠好修正的徽标读，界面和列表页一致。
                    publishedBadge = levelApp?.badgeInfo,
                    // 列表里这个包身上的第二枚标签（系统应用 / 已停用）也照过来：
                    // 一页最多两枚，和列表那边同一个口径。
                    systemApp = levelApp?.isSystemApp == true,
                    disabled = levelApp?.isDisabled == true,
                    repository = LevelFixRepository(communityRepository),
                    author = levelAuthor,
                    authorId = levelIdentity,
                    // 没设名字/头像就提不了新修正（投票仍然可以）：发送键据此灰掉。
                    setupGate = setupGate,
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.MyComments.route) {
                // 这一页现在是「我的方案」：只问身份（上传记录按身份挂着），不写评论、不收消息——
                // 评论和互动都在「消息 → 互动消息」里，这一页只剩「我上传过什么」。
                // 身份绑定是异步的：首帧可能还没有号码。只把已经写进设置的十进制身份号
                // 传给 plans_by_owner，绝不能把 32 位 token 当 owner，否则必然查不到。
                var myProfile by remember(writtenIdentity) { mutableStateOf<DeviceProfile?>(null) }
                LaunchedEffect(writtenIdentity) {
                    myProfile = handler.deviceProfile()
                }
                MyPlansScreen(
                    repository = communityRepository,
                    owner = writtenIdentity.owner,
                    token = writtenIdentity.token,
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    profile = myProfile,
                    onRetryIdentity = { settingsViewModel.retryIdentitySync() },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Favorites.route) {
                FavoritesScreen(
                    repository = communityRepository,
                    posts = postStore,
                    savedPlans = deps.savedPlans,
                    postReads = deps.postReads,
                    savedSharedPlans = deps.savedSharedPlans,
                    favoriteUpdates = deps.favoriteUpdates,
                    savedApps = deps.savedApps,
                    savedAirports = deps.savedAirports,
                    mailPrefs = deps.favoriteMailPrefs,
                    loadAppCommentCount = { pkg ->
                        val identity = DeviceIdentity.current(deps.settings)
                        communityRepository.appCommentCount(
                            pkg,
                            identity.owner.ifEmpty { identity.token },
                            fresh = true,
                        )
                    },
                    loadAirportCommentCount = { id ->
                        val identity = DeviceIdentity.current(deps.settings)
                        communityRepository.airportCommentCount(
                            id,
                            identity.owner.ifEmpty { identity.token },
                            fresh = true,
                        )
                    },
                    lookupApp = { pkg ->
                        appListViewModel.apps.firstOrNull { it.packageName == pkg }
                    },
                    lookupAirportName = { id ->
                        airportTabState.airports.firstOrNull { it.id == id }?.name
                    },
                    canReadAirportMaterials = research.hasAccess,
                    loadAirportDetails = { ids ->
                        if (research.canReadMaterials()) {
                            val identity = DeviceIdentity.current(deps.settings)
                            communityRepository.airportsByIds(
                                ids,
                                identity.owner.ifEmpty { identity.token },
                            )
                        } else {
                            emptyMap()
                        }
                    },
                    onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
                    onSavedAppsChanged = syncSavedApps,
                    onOpenAirport = { id -> navController.navigate(Screen.AirportDetail.routeFor(id)) },
                    onSavedAirportsChanged = syncSavedAirports,
                    onLocalFavoritesChanged = pushLocalFavorites,
                    loadSharedPlans = { ids ->
                        val identity = DeviceIdentity.current(deps.settings)
                        sharedPlanStore.list(identity.owner.ifEmpty { identity.token })?.filter { it.id in ids }
                    },
                    onOpenSharedPlan = { id -> navController.navigate(Screen.SharedPlan.routeFor(id)) },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
                    onOpenPost = { id -> navController.navigate(Screen.PostDetail.of(id)) },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            backPreviewComposable(route = Screen.Messages.route) {
                // 通知权限**现在**给没给：这是此刻的事实，不是一次性的判断。
                //
                // 以前这里直接把 `platform.canNotify()` 写进参数（`noticesBlocked = ... &&
                // !platform.canNotify()`）：那是生成这一屏参数时求一次的普通布尔值，不是 Compose
                // 观察的 state。人点了「打开提醒」、在系统对话框里点允许，权限真的开了，可没有任何
                // state 变化触发重组，于是页顶那条「当前无法接收朋友的消息提醒」留在原地，非得退出
                // 这一页再进来才消失——看起来就是"点了没用"。
                //
                // 现在结论放在 state 里：申请回来刷新一次，从系统设置里授权回来（ON_RESUME）也刷新。
                var noticesAllowed by remember { mutableStateOf(platform.canNotify()) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    noticesAllowed = platform.canNotify()
                }
                // The messages page is about one identity: the name an outgoing message is signed
                // with, and the number plus token that prove it to the backend.
                var messagesName by remember { mutableStateOf("") }
                var messagesIdentity by remember { mutableStateOf(Identity("")) }
                // 身份号由 SettingsViewModel 的 identify 异步刷新；这里必须观察它而不是只在
                // 进页面时读一次，否则旧缓存里的号会让聊天请求带上过期 owner，边缘回 403
                // identity_mismatch，消息页就显示「请求里的身份与登录身份不一致」。
                val messagesUserId by settingsViewModel.identityUserId.collectAsStateWithLifecycle()
                val messagesOwner = messagesUserId.takeIf { it > 0L }?.toString()
                    ?: messagesIdentity.token
                // 拉黑名单是本机记录（后端没有这个接口），来源只有设置里那一份；消息页据此把
                // 这些人的私聊从列表里滤掉。用 StateFlow，所以在别处改了这一页也会跟着刷新。
                val blockedPeers by settingsViewModel.blockedPeers.collectAsStateWithLifecycle()
                // 消息页上本人删掉的那几行（官方群名 / 会话号）：落盘，所以断网、重进、重启都一样不显示。
                val hiddenMessageRows by settingsViewModel.hiddenMessageRows.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    messagesName = DeviceIdentity.displayName(deps.settings)
                    messagesIdentity = DeviceIdentity.current(deps.settings)
                }
                MessagesScreen(
                    repository = socialRepository,
                    chatListLive = chatListLive,
                    owner = messagesOwner,
                    userName = messagesName,
                    // The same count the bar and the top bar carry: the page repeats it on the
                    // interactions row, and none of it is a second source of truth.
                    inboxUnread = unreadReplies,
                    inboxSummary = inboxSummary,
                    inboxSummaryError = inboxSummaryError,
                    onRetryInboxSummary = { inboxSummaryRetry++ },
                    inboxPreview = "",
                    onOpenInteractions = {
                        navController.navigate(Screen.Interactions.route) { launchSingleTop = true }
                    },
                    // 消息页已经把这一行是群还是私聊告诉我们了：群走 `chat-group` 那条路由，
                    // 聊天页开门那一刻就按群画（别人的头像、名字、群名都在），不用再等一趟
                    // `conversations_for`。私聊照旧走 `chat/{id}`。
                    onOpenChat = { id, isGroup ->
                        navController.navigate(
                            if (isGroup) Screen.ChatGroup.routeFor(id) else Screen.Chat.routeFor(id),
                        )
                    },
                    onOpenCreateGroup = { navController.navigate(Screen.CreateGroup.route) },
                    onOpenGroups = { navController.navigate(Screen.Groups.route) },
                    onOpenDm = { peer ->
                        // 点一个只有关注关系的人：先开一个私聊再进去，dm_open 本身复用已有会话。
                        coroutineScope.launch {
                            val self = messagesOwner
                            val opened = socialRepository.openDm(self, peer)
                            if (opened != null && opened > 0L) {
                                navController.navigate(Screen.Chat.routeFor(opened))
                            } else {
                                platform.showMessage(txtDmFailed)
                            }
                        }
                    },
                    // 拉黑：本机名单 + 藏掉那一行；落盘交给 view model，这一页不碰设置文件。
                    blockedPeers = blockedPeers,
                    onBlockPeer = { peer, blocked ->
                        settingsViewModel.saveBlockedPeer(peer, blocked)
                    },
                    hiddenRows = hiddenMessageRows,
                    onHideRow = { key, hidden -> settingsViewModel.saveMessageRowHidden(key, hidden) },
                    // 系统没给通知权限时，页顶摆一条「当前无法接收朋友的消息提醒」，点它申请权限。
                    // 只在真能申请通知的平台上摆（Android）；桌面端 `canRequestNotify` 为 false，
                    // 摆一条点不开的提示等于骗人。
                    noticesBlocked = platform.canRequestNotify && !noticesAllowed,
                    onEnableNotices = {
                        coroutineScope.launch {
                            val granted = platform.requestNotifyPermission()
                            // 系统对话框一关就把结论换上来：这条提示是"现在收不到提醒"，权限一给
                            // 就不再成立，该立刻走开，不该等人退出去再进来。
                            noticesAllowed = platform.canNotify()
                            // 后台提醒由 WorkManager 定期检查；这里不启动前台服务。
                            // 成功也说一句：说了"打开提醒"，屏幕上得有一句"开了"。
                            platform.showMessage(
                                if (granted) txtNotifyOn else txtNotifyOff,
                            )
                        }
                    },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                )
            }
            backPreviewComposable(route = Screen.Interactions.route) {
                // 身份初值用**进程内记住的那一份**：`DeviceIdentity.current` 是 suspend，
                // 让它从空串开始的话，这一屏第一帧的缓存键就是空的（见 `interactionsCacheKey`），
                // 于是缓存明明在内存里也命中不了 —— 用户看到的就是"进去一片空白，等它转"。
                // 商城页、消息页早就是这么做的，这里补上同一条；`writtenIdentity` 是 App 启动时
                // 预热出来的那一份，`remembered()` 还没填上时拿它兜底。
                var interactionsIdentity by remember {
                    mutableStateOf(
                        DeviceIdentity.remembered()
                            ?: writtenIdentity.takeIf { it.owner.isNotEmpty() || it.token.isNotEmpty() }
                            ?: Identity(""),
                    )
                }
                // 「我的评论」那一栏的头像首字：这台设备的显示名。
                var interactionsName by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    interactionsIdentity = DeviceIdentity.current(deps.settings)
                    interactionsName = DeviceIdentity.displayName(deps.settings)
                }
                InteractionsScreen(
                    repository = communityRepository,
                    social = socialRepository,
                    owner = interactionsIdentity.owner.ifEmpty { interactionsIdentity.token },
                    token = interactionsIdentity.token,
                    author = interactionsName,
                    seenAt = inboxSeenAt,
                    unreadCount = unreadReplies,
                    onInboxSeen = { _, cursors ->
                        coroutineScope.launch {
                            deps.notes.markInboxSeen(cursors, interactionsIdentity.owner)
                            val seenNow = deps.notes.inboxSeenAt.value
                            inboxSeenAt = seenNow
                            countTick++
                            // 读到的新位置同步回账号名下：卸载重装后靠它恢复，不再把历史当新消息。
                            communityRepository.inboxSeenMark(interactionsIdentity.token, seenNow)
                        }
                    },
                    onOpenPlanComment = { id, commentId ->
                        navController.navigate(Screen.PlanComment.routeFor(id, commentId))
                    },
                    onOpenAppComment = { pkg, commentId ->
                        navController.navigate(Screen.AppComment.routeFor(pkg, commentId))
                    },
                    // 「我的评论」里机场 / 推荐那两种的落点（以前这一栏点它们没有任何反应）。
                    onOpenAirportComment = { id, commentId ->
                        navController.navigate(Screen.AirportComment.routeFor(id, commentId))
                    },
                    onOpenRecommendComment = { id, commentId ->
                        navController.navigate(Screen.RecommendComment.routeFor(id, commentId))
                    },
                    // 点互动行上的头像，看那个人：InboxItem 里带着 actor 的身份号。
                    onOpenProfile = { person ->
                        navController.navigate(Screen.Uploader.routeFor(person))
                    },
                    onNavigateBack = { navController.navigateUp() },
                )
            }
            // 同一套聊天页挂两条路由（见 [Screen.ChatGroup]）：`chat/{id}` 是「不知道是不是群」的老入口，
            // `chat-group/{id}` 是消息页/折叠群页/官方群把「这是群」这个结论一起带进来的入口。
            // 两条共用下面这一整段，只有 `knownGroup` 一个初值不同——群身份一旦定下就不再等第二个请求。
            val chatActionKey = "chat.settingsAction"
            val directChatKey = "chat.directInfo"
            fun chatRoute(route: String, knownGroup: Boolean) = backPreviewComposable(
                route = route,
                // 两条路由共用这一个 builder：`popUpTo` / `launchSingleTop` 之类是按条目算的，
                // 不在这里额外声明，行为和原来那条 `backPreviewComposable(route = Screen.Chat.route)` 一致。
            ) { entry ->
                val conversationId = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("conversationId")) getString("conversationId") else null }
                        }.getOrNull()
                    }
                    ?.toLongOrNull() ?: 0L
                var chatName by remember(conversationId) { mutableStateOf("") }
                var chatIdentity by remember(conversationId) {
                    mutableStateOf(DeviceIdentity.remembered() ?: writtenIdentity)
                }
                // identify 可能在进入聊天页之后才把新号写回设置；这里跟着它变，
                // 不能把旧号一直留在 owner 里，否则边缘会回 403 identity_mismatch。
                val chatUserId by settingsViewModel.identityUserId.collectAsStateWithLifecycle()
                val chatOwner = chatUserId.takeIf { it > 0L }?.toString() ?: chatIdentity.token
                val cachedChat = remember(chatOwner, conversationId) {
                    // 冷启动时身份还没读出来，owner 是空串；这时用上一份快照兜首帧，
                    // 否则群聊会先按"私聊"画一帧，等网络回来才换成群名和群头像。
                    (if (chatOwner.isBlank()) ConversationCache.getRecent() else ConversationCache.get(chatOwner))
                        ?.conversations?.firstOrNull { it.id == conversationId }
                }
                var fetchedChat by remember(chatOwner, conversationId) {
                    mutableStateOf<io.github.samolego.canta.data.community.Conversation?>(null)
                }
                val chatRow = fetchedChat ?: cachedChat
                // 路由只提供初值；列表明确为私聊时，不沿用旧的群聊标记。
                val chatIsGroup = resolvedChatIsGroup(knownGroup, chatRow?.kind)
                val chatPeer = chatRow?.peer.orEmpty()
                // 草稿按会话存：离开这一页再回来，上次没说完的话还在。读取用 StateFlow，
                // 所以在别处改了草稿这里也会跟着刷新。
                val chatDrafts by settingsViewModel.chatDrafts.collectAsStateWithLifecycle()
                val pendingChatImage = remember(conversationId) {
                    PendingChatImageCache.read(conversationId)
                }
                // 本机收藏的聊天消息：这个会话的那几条在下面按会话号筛出来（收藏只对自己可见）。
                val chatSaved by settingsViewModel.chatSaved.collectAsStateWithLifecycle()
                // 已确认过的群公告：指纹相同就不再挂公告横幅。
                val noticeSeen by settingsViewModel.noticeSeen.collectAsStateWithLifecycle()
                val chatBlockedPeers by settingsViewModel.blockedPeers.collectAsStateWithLifecycle()
                LaunchedEffect(conversationId) {
                    chatName = DeviceIdentity.displayName(deps.settings)
                    chatIdentity = DeviceIdentity.current(deps.settings)
                }
                LaunchedEffect(chatOwner, conversationId) {
                    if (chatOwner.isNotEmpty() && conversationId > 0L) {
                        // 有缓存也照问一次：群名、群头像、群/私聊身份都可能被别人改过，
                        // 但只用来顶掉缓存里那一份，拉不到就保持缓存。
                        socialRepository.conversationsFor(chatOwner)
                            .firstOrNull { it.id == conversationId }
                            ?.let { fetchedChat = it }
                    }
                }
                val actionName by entry.savedStateHandle.getStateFlow(chatActionKey, "").collectAsStateWithLifecycle()
                ChatScreen(
                    settingsAction = ChatSettingsAction.entries.firstOrNull { it.name == actionName },
                    onSettingsActionHandled = { entry.savedStateHandle[chatActionKey] = "" },
                    repository = socialRepository,
                    owner = chatOwner,
                    userName = chatName,
                    conversationId = conversationId,
                    title = if (chatIsGroup) chatRow?.title.orEmpty() else chatRow?.peerName.orEmpty(),
                    initialPeer = chatPeer,
                    initialGroupAvatar = chatRow?.avatar.orEmpty(),
                    // 缓存里还没有这个会话这一屏时，先把它摆在消息区：消息页那一行上已经写着
                    // 「最后一条说了什么」，点进来不该先给一片空白再等网络。
                    initialLastBody = chatRow?.lastBody.orEmpty(),
                    isGroup = chatIsGroup,
                    onNavigateBack = { navController.navigateUp() },
                    onMembershipLost = { platform.showMessage(txtRemovedFromGroup) },
                    onOpenChatInfo = { isGroup ->
                        entry.savedStateHandle[directChatKey] = !isGroup
                        navController.navigate(Screen.GroupInfo.routeFor(conversationId))
                    },
                    // 成员列表只从群设置的「更多」进，聊天顶栏不再单独放一格。
                    // 点分享卡片：方案进方案详情，应用进应用详情；以前没接线，卡片点了没反应。
                    onOpenShare = { card ->
                        when (card.kind) {
                            "plan" -> card.planId?.let { id ->
                                navController.navigate(Screen.PlanDetail.routeFor(id))
                            }
                            "post" -> card.target.toLongOrNull()?.takeIf { it > 0L }?.let { id ->
                                navController.navigate(Screen.PostDetail.of(id))
                            }
                            "app" -> if (card.target.isNotBlank()) {
                                navController.navigate(Screen.AppDetail.routeForApp(card.target))
                            }
                            // 推荐条目：目标就是推荐详情页路由的两段（`app:<id>` / `suggestion:<id>`）。
                            "recommend" -> card.recommendPair?.let { (source, key) ->
                                navController.navigate(Screen.RecommendDetail.routeFor(source, key))
                            }
                            // 卸载记录卡片：目标就是身份号，点进那个人的卸载记录详情页。
                            "deletion" -> card.deletionOwner?.let { o ->
                                navController.navigate(Screen.DeletionRecord.routeFor(o))
                            }
                        }
                    },
                    // 「+」面板点「卸载记录」：没同步/设私密就直接跳到「备份与恢复」页引导上传，已公开才发卡片。
                    requestShareDeletion = {
                        val me = chatOwner
                        if (me.isEmpty()) {
                            platform.showMessage(txtIdentityMissing)
                            false
                        } else {
                            val record = communityRepository.deletionGet(me)
                            if (record == null || !record.isPublic) {
                                platform.showMessage(txtRecordUnsynced)
                                navController.navigate(Screen.DeletionList.route)
                                false
                            } else {
                                val ok = socialRepository.sendShare(
                                    owner = me,
                                    conversation = conversationId,
                                    kind = "deletion",
                                    target = me,
                                    title = txtMyRecords,
                                    note = record.counts,
                                ) != null
                                platform.showMessage(if (ok) txtRecordsSent else txtSendFailed)
                                ok
                            }
                        }
                    },
                    // 点头像看那个人的主页：私聊的对端，或群里发言的那个人。
                    onOpenProfile = { person ->
                        navController.navigate(Screen.Uploader.routeFor(person))
                    },
                    // 群公告里的链接：直接交给系统浏览器，不在应用内再套一层 WebView。
                    onOpenUrl = { url -> platform.openUrl(url) },
                    // 正文里贴的包名（com.example.app）：点一下进那个应用的详情页。
                    onOpenPackage = { pkg ->
                        navController.navigate(Screen.AppDetail.routeForApp(pkg))
                    },
                    // 群主点头像 →「拉黑」：只写本机名单，私聊里对方的消息会被折叠。`n                    onBlockMember = { peer -> settingsViewModel.saveBlockedPeer(peer, true) },
                    // 发图片：相册由平台层拉起来，桌面/网页没有相册就回答 null，页面静默放弃。
                    pickImage = {
                        platform.pickImage()?.let { bytes ->
                            // 线内、且各种客户端都认得（JPEG/PNG/GIF/WebP）就原字节直传：
                            // 截图（PNG）只要过一次 JPEG 重编码，字边就全是毛刺。
                            // HEIC 这类 nobody 都解不开的格式必须转一次 JPEG。
                            if (bytes.size <= ImageBed.MAX_BYTES && ImageBed.isWebReadable(bytes)) {
                                bytes
                            } else {
                                withContext(Dispatchers.Default) {
                                    platform.compressImage(bytes, ImageBed.MAX_BYTES)
                                }
                            }
                        }
                    },
                    compressImage = { bytes -> platform.compressImage(bytes, ImageBed.MAX_BYTES) },
                    recentChatPhotos = { platform.recentChatPhotos() },
                    readChatPhoto = { id -> platform.readChatPhoto(id) },
                    saveChatImage = { name, bytes -> platform.saveChatImage(name, bytes) },
                    // 草稿：进来时把这一条上次没发完的话填回去，改动由页面防抖后写回。
                    initialDraft = chatDrafts.firstOrNull { it.first == conversationId }?.second.orEmpty(),
                    onDraftPersist = { text -> settingsViewModel.saveChatDraft(conversationId, text) },
                    initialPendingImage = pendingChatImage,
                    onPendingImagePersist = { bytes ->
                        PendingChatImageCache.write(conversationId, bytes)
                    },
                    // 收藏只在本机：存的是收藏那一刻的正文，原消息后来被撤回也还在。
                    savedMessages = chatSaved
                        .filter { it.conversationId == conversationId }
                        .map { entry ->
                            ChatMessage(
                                id = entry.id,
                                sender = entry.sender,
                                senderName = entry.senderName,
                                body = entry.body,
                                createdAt = entry.createdAt,
                            )
                        },
                    onToggleSaved = { message, keep ->
                        settingsViewModel.saveChatSaved(
                            SavedChat(
                                conversationId = conversationId,
                                id = message.id,
                                sender = message.sender,
                                senderName = message.senderName,
                                body = message.body,
                                createdAt = message.createdAt,
                            ),
                            keep,
                        )
                    },
                    // 公告确认过就不再挂横幅：本机记一条指纹，换新公告（指纹变了）才再出现。
                    noticeSeen = noticeSeen[conversationId].orEmpty(),
                    onNoticeSeen = { fingerprint ->
                        settingsViewModel.saveNoticeSeen(conversationId, fingerprint)
                    },
                    // 拉黑只对私聊有意义：群里没有"那个人"，群不受本机名单影响。
                    blocked = !chatIsGroup && chatPeer.isNotEmpty() && chatPeer in chatBlockedPeers,
                    // 名字/头像没设过：发不了言，输入栏整条换成一行说明。
                    setupGate = setupGate,
                    // 实时：对方一发就到，不再等轮询那一下。
                    liveSource = chatLive,
                )
            }
            // 两条路由共用上面那一段（见 [Screen.ChatGroup]）：`chat/{id}` 是「不知道是不是群」的老入口，
            // `chat-group/{id}` 是消息页/折叠群页/官方群把「这是群」这个结论一起带进来的入口。
            chatRoute(route = Screen.Chat.route, knownGroup = false)
            chatRoute(route = Screen.ChatGroup.route, knownGroup = true)
            backPreviewComposable(route = Screen.CreateGroup.route) {
                var groupIdentity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { groupIdentity = DeviceIdentity.current(deps.settings) }
                CreateGroupScreen(
                    repository = socialRepository,
                    owner = groupIdentity.owner.ifEmpty { groupIdentity.token },
                    onCreated = { id ->
                        // 建完直接进去说话：建一个空群站在原地，人还得自己再找一遍。
                        navController.navigate(Screen.Chat.routeFor(id)) {
                            popUpTo(Screen.CreateGroup.route) { inclusive = true }
                        }
                    },
                    onNavigateBack = { navController.navigateUp() },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                )
            }
            backPreviewComposable(route = Screen.GroupInfo.route) { entry ->
                val groupId = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("conversationId")) getString("conversationId") else null }
                        }.getOrNull()
                    }
                    ?.toLongOrNull() ?: 0L
                var infoIdentity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { infoIdentity = DeviceIdentity.current(deps.settings) }
                val initialDirectChat = remember(entry) {
                    navController.previousBackStackEntry?.savedStateHandle?.get<Boolean>(directChatKey) == true
                }
                GroupSettingsScreen(
                    initialDirectChat = initialDirectChat,
                    repository = socialRepository,
                    owner = infoIdentity.owner.ifEmpty { infoIdentity.token },
                    conversationId = groupId,
                    onNavigateBack = { navController.navigateUp() },
                    // 群成员网格里点谁的头像就看谁的主页。
                    onOpenProfile = { person ->
                        navController.navigate(Screen.Uploader.routeFor(person))
                    },
                    onOpenMembers = { navController.navigate(Screen.GroupMembers.routeFor(groupId)) },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                    // 私聊从聊天信息返回原会话，操作只交给这个返回栈条目消费一次。
                    onDirectChatAction = { action ->
                        if (navController.currentBackStackEntry == entry) {
                            navController.previousBackStackEntry?.savedStateHandle?.set(chatActionKey, action.name)
                            navController.navigateUp()
                        }
                    },
                    // 群聊「查找聊天内容」：回到消息页，那里有搜索框（会话 / 联系人 / 消息三段）。
                    // 不把搜索词带过去——从群资料页出发时还没有词，人是要去**开始**找。
                    onOpenSearch = {
                        navController.navigate(Screen.Messages.route) { launchSingleTop = true }
                    },
                    // 换群头像：和个人主页接的是同一套平台能力（相册、预览压缩、按裁剪框裁方并压到 200KB 内）。
                    pickImage = { platform.pickImage() },
                    compressPreview = { bytes -> platform.compressImage(bytes, ImageBed.AVATAR_PREVIEW_BYTES) },
                    compressAvatar = { bytes, crop ->
                        platform.compressAvatar(bytes, crop, ImageBed.AVATAR_MAX_BYTES)
                    },
                )
            }
            backPreviewComposable(route = Screen.GroupMembers.route) { entry ->
                val groupId = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("conversationId")) getString("conversationId") else null }
                        }.getOrNull()
                    }
                    ?.toLongOrNull() ?: 0L
                var identity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { identity = DeviceIdentity.current(deps.settings) }
                GroupMembersScreen(
                    repository = socialRepository,
                    owner = identity.owner.ifEmpty { identity.token },
                    conversationId = groupId,
                    onNavigateBack = { navController.navigateUp() },
                    onOpenProfile = { person -> navController.navigate(Screen.Uploader.routeFor(person)) },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                )
            }
            backPreviewComposable(route = Screen.Groups.route) {
                var groupsIdentity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { groupsIdentity = DeviceIdentity.current(deps.settings) }
                GroupsScreen(
                    repository = socialRepository,
                    owner = groupsIdentity.owner.ifEmpty { groupsIdentity.token },
                    // 「折叠的群聊」页里全是群：走同一条带群身份的路由。
                    onOpenChat = { id, isGroup ->
                        navController.navigate(
                            if (isGroup) Screen.ChatGroup.routeFor(id) else Screen.Chat.routeFor(id),
                        )
                    },
                    onOpenCreateGroup = { navController.navigate(Screen.CreateGroup.route) },
                    onNavigateBack = { navController.navigateUp() },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                )
            }
            backPreviewComposable(route = Screen.FollowList.route) { entry ->
                val followOwner = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("owner")) getString("owner") else null }
                        }.getOrNull()
                    }.orEmpty()
                val followTab = entry.arguments
                    ?.let { args ->
                        runCatching {
                            args.read { if (contains("tab")) getString("tab") else null }
                        }.getOrNull()
                    }.orEmpty()
                var followIdentity by remember { mutableStateOf(Identity("")) }
                LaunchedEffect(Unit) { followIdentity = DeviceIdentity.current(deps.settings) }
                FollowListScreen(
                    repository = socialRepository,
                    owner = followOwner,
                    startOnFollowers = followTab == "followers",
                    onOpenProfile = { person -> navController.navigate(Screen.Uploader.routeFor(person)) },
                    onOpenChat = { peer ->
                        coroutineScope.launch {
                            val self = followIdentity.owner.ifEmpty { followIdentity.token }
                            val opened = socialRepository.openDm(self, peer)
                            if (opened != null && opened > 0L) {
                                navController.navigate(Screen.Chat.routeFor(opened))
                            } else {
                                platform.showMessage(txtDmFailed)
                            }
                        }
                    },
                    onNavigateBack = { navController.navigateUp() },
                    onMessage = { line -> coroutineScope.launch { platform.showMessage(line) } },
                )
            }
        }
        }

        if (airportPasswordDialogShown) {
            AirportPasswordDialog(
                setup = false,
                verifier = airportAuthPasswordVerifier,
                onDismiss = {
                    airportPasswordDialogShown = false
                    pendingAirportOpen = null
                },
                onAuthenticated = {
                    pendingAirportOpen?.invoke()
                    pendingAirportOpen = null
                },
            )
        }

        if (discoverySurveyShownThisRun && !discoverySurveySeen) {
            DiscoverySurveyDialog(
                onSubmit = { source, link -> finishDiscoverySurvey(source, link) },
                onSkip = { finishDiscoverySurvey("skipped", "") },
            )
        }

        // Read once at launch; shown only after onboarding, never on top of it.
        var crashReport by remember { mutableStateOf(crashReports?.read()) }
        // 先把现场报到后端，再问人要不要去开 issue：发成功才删那份文件（见 `recordCrash`），
        // 离线就先留着，下次启动再发。这样「装上就闪退」在后台有数，不用再靠问人。
        LaunchedEffect(crashReport) {
            val report = crashReport ?: return@LaunchedEffect
            if (deps.packageTelemetry.recordCrash(report)) crashReports?.delete()
        }
        crashReport?.let { report ->
            if (currentRoute != null && currentRoute != Screen.Onboarding.route) {
                CrashReportDialog(
                    report = report,
                    platform = platform,
                    onClose = {
                        crashReports?.delete()
                        crashReport = null
                    },
                )
            }
        }

        // FlClash keeps the home dock in place while the list scrolls and slides it out on drill-down.
        CollapsingBottomBar(
            visible = dockRouteShown && dockVisibility.visible,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FloatingPillBar(
                items = bottomBarItems(
                    route = if (dockRouteShown) currentRoute else lastDockRoute,
                    showTweaks = showTweaksTab,
                    showPosts = showPostsTab,
                    savedOrder = bottomBarOrder,
                    showUpdateDot = updateAvailable,
                    showMessageCount = unreadReplies + ChatUnread.total,
                ),
                onSelect = { key -> if (dockRouteShown) onBottomBarSelect(key, navController) },
                onReselect = { if (dockRouteShown) ScrollToTop.ping() },
                style = if (dockedNavBar) FlNavBarStyle.Docked else FlNavBarStyle.Floating,
                glass = dockAppearance.glass,
                lensSeeThrough = dockAppearance.lensSeeThrough,
                backdrop = dockBackdrop,
                barAlpha = dockAppearance.barAlpha,
                onBackdropActiveChange = { dockBackdropActive.value = it },
            )
        }

        CompositionLocalProvider(LocalGlassMenuHost provides glassMenuHost) {
            GlassMenuHost(
                host = glassMenuHost,
                backdrop = dockBackdrop,
                glass = dockAppearance.glass,
            )
        }

        ThemeToastHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
        )

        if (guideActive && !mainGuideSeen && currentRoute == Screen.Main.route) {
            val stepAnchor = when (guideStep) {
                0 -> guideAnchors.search
                1 -> guideAnchors.checkbox
                2 -> guideAnchors.fab
                else -> guideAnchors.tabs
            }
            val stepTitle = stringResource(
                when (guideStep) {
                    0 -> Res.string.main_guide_search_title
                    1 -> Res.string.main_guide_list_title
                    2 -> Res.string.main_guide_action_title
                    else -> Res.string.main_guide_tabs_title
                },
            )
            val stepBody = stringResource(
                when (guideStep) {
                    0 -> Res.string.main_guide_search_body
                    1 -> Res.string.main_guide_list_body
                    2 -> Res.string.main_guide_action_body
                    else -> Res.string.main_guide_tabs_body
                },
            )
            val lastStep = guideStep >= 3
            CoachMarkOverlay(
                anchor = stepAnchor,
                title = stepTitle,
                body = stepBody,
                stepLabel = stringResource(Res.string.main_guide_step, guideStep + 1, 4),
                nextLabel = stringResource(if (lastStep) Res.string.main_guide_done else Res.string.main_guide_next),
                skipLabel = stringResource(Res.string.main_guide_skip),
                step = guideStep,
                total = 4,
                onNext = {
                    when {
                        lastStep -> finishMainGuide()
                        // Without a selection the FAB never appears; skip that step instead of
                        // pointing at nothing.
                        guideStep == 1 && !hasSelection -> guideStep = 3
                        else -> guideStep += 1
                    }
                },
                onSkip = { finishMainGuide() },
            )
        }

        if (planGuideActive && !planGuideSeen && currentRoute == Screen.Rules.route) {
            val lastStep = planGuideStep >= 1
            val stepAnchor = if (planGuideStep == 0) {
                planAnchors.deviceTitle
            } else {
                planAnchors.builds ?: planAnchors.switchRow
            }
            CoachMarkOverlay(
                anchor = stepAnchor,
                title = stringResource(
                    if (planGuideStep == 0) Res.string.plan_guide_device_title else Res.string.plan_guide_build_title,
                ),
                body = stringResource(
                    if (planGuideStep == 0) Res.string.plan_guide_device_body else Res.string.plan_guide_build_body,
                ),
                stepLabel = stringResource(Res.string.main_guide_step, planGuideStep + 1, 2),
                nextLabel = stringResource(if (lastStep) Res.string.main_guide_done else Res.string.main_guide_next),
                skipLabel = stringResource(Res.string.main_guide_skip),
                step = planGuideStep,
                total = 2,
                onNext = { if (lastStep) finishPlanGuide() else planGuideStep = 1 },
                onSkip = { finishPlanGuide() },
            )
        }

        if (disabledGuideActive && !disabledTabSeen && currentRoute == Screen.Main.route) {
            CoachMarkOverlay(
                anchor = guideAnchors.disabledTab,
                title = stringResource(Res.string.dt_title),
                body = stringResource(Res.string.dt_body),
                stepLabel = null,
                nextLabel = if (disabledGuideSeconds > 0) {
                    stringResource(Res.string.dt_ok_wait, disabledGuideSeconds)
                } else {
                    stringResource(Res.string.dt_ok)
                },
                skipLabel = null,
                nextEnabled = disabledGuideSeconds <= 0,
                onNext = {
                    if (disabledGuideSeconds <= 0) {
                        disabledGuideActive = false
                        settingsViewModel.saveDisabledTabNoticeSeen(true)
                    }
                },
                onSkip = {},
            )
        }
    }
}

/** Routes that show the floating bar. Onboarding deliberately has none. */
// Every destination the bar itself leads to, so tapping an entry never lands on a page without it.
// 「应用推荐」与「机场」不在表里：两页都整页搬出底栏，从设置页进去（设置页本身也不是底栏一格）。
private val BOTTOM_BAR_ROUTES = setOf(
    // 首页 = 应用列表，是底栏第一格。
    Screen.Main.route,
    // 「方案」（推荐方案 / 卸载排行）是底栏第二格。
    Screen.Rules.route,
    Screen.Tweaks.route,
    // 帖子是底栏上的一格，跟上面几页一样：点进来底栏还在，顶栏也不画返回箭头。
    Screen.Posts.route,
    // 商城**不在**这里：它从设置页那一行进，是二级页，顶栏带返回箭头。
    Screen.Messages.route,
    // 底栏最后一格是「我的」；设置页从它里面进，设置页本身不是底栏的一格。
    Screen.Mine.route,
)

/** Stable keys of the bar entries. */
private object BarKey {
    const val HOME = "home"
    const val PLANS = "plans"

    const val POSTS = "posts"
    const val TWEAKS = "tweaks"
    const val MESSAGES = "messages"
    const val SETTINGS = "settings"
}

/**
 * The bar's entries: the app list (installed/uninstalled are an in-page switch) and the device
 * safety page always, the ROM tweaks and the posts page only when the settings keep them
 * on, and the settings last. The dock centres itself below five entries, so hiding a page just
 * makes the bar narrower.
 *
 * 应用推荐、机场两页不在这一排里：它们从设置页那两张格子进（见 [SettingsScreen]）。
 */
@Composable
private fun bottomBarItems(
    route: String?,
    showTweaks: Boolean,
    /** 帖子页要不要占一格：出厂就在（见 [showPostsTab][io.github.samolego.canta.data.proto.AppSettingsProto]），设置里可以关掉。 */
    showPosts: Boolean = true,
    /** A newer build than this one is published: the Settings entry carries the dot to it. */
    showUpdateDot: Boolean = false,
    /** How much news and how many unread chats wait behind the messages entry. */
    showMessageCount: Int = 0,
    savedOrder: String = "",
): List<BottomBarItem> = buildList {
    // The same glyphs FlClash's own bar leads with — the grid of apps, the rules list,
    // the toolbox, the gear.
    // 第一格「首页」= 应用列表（就是打开 App 的第一屏）；第二格「方案」= 推荐方案 / 卸载排行那一页。
    // 冻结池不占底栏，它从首页右上角菜单进（见 [Screen.FrozenPool]）。
    add(BottomBarItem(BarKey.HOME, FlGlyphs.dashboard, stringResource(Res.string.tab_home), route == Screen.Main.route))
    add(BottomBarItem(BarKey.PLANS, FlGlyphs.rules, stringResource(Res.string.tab_rules), route == Screen.Rules.route))

    if (showTweaks) {
        add(BottomBarItem(BarKey.TWEAKS, FlGlyphs.tools, stringResource(Res.string.tab_tweaks), route == Screen.Tweaks.route))
    }
    if (showPosts) {
        // 帖子：自己的列表和自己的编辑器，和上面几页不是一类，所以默认不上底栏，
        // 设置里点亮那一格才出现（见 AppBarSlotsCard 的第二行）。
        add(
            BottomBarItem(
                BarKey.POSTS,
                FlGlyphs.resources,
                stringResource(Res.string.tab_posts),
                route == Screen.Posts.route,
            ),
        )
    }
    add(
        BottomBarItem(
            BarKey.MESSAGES,
            FlGlyphs.requests,
            // 底栏每一格都走资源：原来这几格写死中文，英文/其它语言下也照样是汉字。
            stringResource(Res.string.tab_messages),
            route == Screen.Messages.route,
            // The same number the top bar's bell wears: what arrived while this page was not the
            // one being looked at. On the page itself it is read, so it drops to nothing.
            badge = if (route == Screen.Messages.route) 0 else showMessageCount,
        ),
    )
    add(
        BottomBarItem(
            BarKey.SETTINGS,
            FlGlyphs.settings,
            // 这一格是「我的」：身份、我上传过的方案、以及进设置那一行。设置页本身**不**占底栏，
            // 从「我的」里进——用户要的是"别在右上角菜单里翻设置"，不是"设置顶掉我的"。
            stringResource(Res.string.tab_mine),
            route == Screen.Mine.route,
            dot = showUpdateDot,
        ),
    )
    val litSlots = barSlotKeys(showTweaks, showPosts)
    val rank = AppBarSlotOrder.litFirst(savedOrder, litSlots)
        .withIndex()
        .associate { it.value to it.index }
    sortBy { rank[it.key] ?: Int.MAX_VALUE }
}

private fun onBottomBarSelect(
    key: String,
    navController: NavHostController,
) {
    when (key) {
        BarKey.HOME -> navController.navigateSingleTop(Screen.Main.route)
        BarKey.PLANS -> navController.navigateSingleTop(Screen.Rules.route)
        BarKey.TWEAKS -> navController.navigateSingleTop(Screen.Tweaks.route)
        BarKey.POSTS -> navController.navigateSingleTop(Screen.Posts.route)
        BarKey.MESSAGES -> navController.navigateSingleTop(Screen.Messages.route)
        BarKey.SETTINGS -> navController.navigateSingleTop(Screen.Mine.route)
    }
}

/**
 * 底栏点亮的格子：首页、方案、消息、我的，外加点亮了的工具和帖子。
 *
 * 两个读者共用它——底栏自己（[bottomBarItems] 排格子）和左右滑动（[bottomBarRoutes] 排页）。
 * 分成两份的话，人改一次底栏顺序就会看到"划一下跳到第三格"。
 */
private fun barSlotKeys(showTweaks: Boolean, showPosts: Boolean): Set<String> = buildSet {
    add(BarKey.HOME)
    add(BarKey.PLANS)
    add(BarKey.MESSAGES)
    add(BarKey.SETTINGS)
    if (showTweaks) add(BarKey.TWEAKS)
    if (showPosts) add(BarKey.POSTS)
}

/** 底栏每一格对应的目的地。 */
private val BAR_SLOT_ROUTES = mapOf(
    BarKey.HOME to Screen.Main.route,
    BarKey.PLANS to Screen.Rules.route,
    BarKey.TWEAKS to Screen.Tweaks.route,
    BarKey.POSTS to Screen.Posts.route,
    BarKey.MESSAGES to Screen.Messages.route,
    BarKey.SETTINGS to Screen.Mine.route,
)

/**
 * 底栏那一排的页面，按底栏顺序排：左右滑动就照这条序列走。
 *
 * `litFirst` 只**排序不过滤**（没点亮的格子被挪到末尾），所以这里必须再按 [barSlotKeys] 过一遍：
 * 否则关掉「工具/帖子」之后，从「我的」往左一划会进到一个底栏上根本没有的页面。
 */
private fun bottomBarRoutes(
    showTweaks: Boolean,
    showPosts: Boolean,
    savedOrder: String,
): List<String> {
    val lit = barSlotKeys(showTweaks, showPosts)
    return AppBarSlotOrder.litFirst(savedOrder, lit)
        .filter { it in lit }
        .mapNotNull { BAR_SLOT_ROUTES[it] }
}

/** 划多远算一次「换页」：小于这个距离的多半只是手指抖了一下。 */
private val TAB_SWIPE_TRIGGER = 56.dp

/** 拖动时整页最多跟出去多少：只为给手感，不让旁边那片空白露出来。 */
private val TAB_SWIPE_PEEK = 28.dp

/**
 * 手指划出来的那一跳：从哪一页、到哪一页、往哪边（-1 = 上一格，1 = 下一格）。
 *
 * 三个都记下来，是因为过渡那条路只在「这一跳确实是刚才那一下滑动」时才该换成滑动：只记目标页的话，
 * 滑完 340 ms 内一次点按恰好落在同一页，它也会被当成滑动，从错的那一边进来。
 */
private data class TabSwipeSlide(val from: String, val to: String, val step: Int)

/**
 * 底栏那几页之间的左右滑动切换。
 *
 * 方向按底栏的排法：手指往左拖 = 去右边那一格（下一格），往右拖 = 回左边那一格（上一格）。
 * 顶到两头就没有动作，也不绕回另一端——底栏本来就是有头有尾的一排。
 *
 * 只处理**没被别人吃掉**的横向拖动。Compose 的手势先给下面的节点、再往上传，所以首页那两格、
 * 方案那两格、带抽屉的页面照旧先归它们自己：手指按在能横向翻页的内容上，人的意思是翻那一块，
 * 不是换一整页。页面其余地方（列表空白、顶栏底下这一块）左右拖一下才是换页。
 *
 * 位移只跟两成：旁边那一页在 NavHost 里还没被组合出来，跟满会露出空白底；两成足够让人看出
 * "这一下在换页"，松手后由 [isTabSlide] 那条过渡把整页送走。
 */
private fun Modifier.tabSwipe(
    routes: List<String>,
    currentRoute: String?,
    onOffset: (Float) -> Unit,
    /** 目标页 + 往哪边滑（-1 = 上一格，1 = 下一格）：过渡要按这个方向从对的边推进来。 */
    onSwitch: (route: String, step: Int) -> Unit,
): Modifier = pointerInput(routes, currentRoute) {
    // 二级页（计划详情、设置……）没有"相邻那一格"可言，一个都不接。
    if (currentRoute == null || currentRoute !in routes) return@pointerInput
    val trigger = TAB_SWIPE_TRIGGER.toPx()
    val peek = TAB_SWIPE_PEEK.toPx()
    var dragged = 0f
    try {
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onDragCancel = {
                dragged = 0f
                onOffset(0f)
            },
            onDragEnd = {
                val distance = dragged
                dragged = 0f
                onOffset(0f)
                val step = when {
                    distance <= -trigger -> 1
                    distance >= trigger -> -1
                    else -> 0
                }
                val from = routes.indexOf(currentRoute)
                val target = if (step == 0 || from < 0) null else routes.getOrNull(from + step)
                if (target != null) onSwitch(target, step)
            },
            onHorizontalDrag = { _, amount ->
                dragged += amount
                // 跟手两成、封顶 [TAB_SWIPE_PEEK]。
                onOffset((dragged * 0.18f).coerceIn(-peek, peek))
            },
        )
    } finally {
        // 拖到一半路由变了、或者这个节点被拆掉：上面两个回调一个都不会跑，位移得在这里收回来，
        // 否则整页会一直歪着那最多 28dp。
        onOffset(0f)
    }
}

/** Navigating to the route already shown would stack a second copy. */
private fun NavHostController.navigateSingleTop(route: String) {
    if (currentDestination?.route == route) return
    navigate(route) { launchSingleTop = true }
}

/**
 * The plan page itself, in one place: the plain plan route and the comment-anchored one are the same
 * page with one extra argument, so they share this rather than two copies of the wiring.
 *
 * @param anchorCommentId the comment to lead with, 0 for "top of the page".
 */
@Composable
private fun PlanDetailRoute(
    planId: Long,
    anchorCommentId: Long,
    navController: NavHostController,
    handler: CantaHandler,
    deps: CantaAppDependencies,
    communityRepository: PlanRepository,
    socialRepository: SocialRepository,
    appListViewModel: AppListViewModel,
    platform: CantaPlatform,
    /** 名字与头像设过了没有：没设过这一页的评论发不出去。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
) {
    val txtSkipped = stringResource(Res.string.ca_skipped)
    val txtShareCopied = stringResource(Res.string.ca_share_copied)
    var planProfile by remember { mutableStateOf<DeviceProfile?>(null) }
    // Comments are posted under this install's own code: no account, no login.
    var planAuthor by remember { mutableStateOf("") }
    // The identity number and its secret: what a comment of this install is deleted with.
    var planIdentity by remember { mutableStateOf(Identity("")) }
    // The plan's packages are shown with their icons and their device rules, the same way the app
    // list shows them.
    var planRules by remember { mutableStateOf<SafetyRules?>(null) }
    LaunchedEffect(Unit) {
        planProfile = handler.deviceProfile()
        // The name from the settings, or "#10000" while none was picked.
        planAuthor = DeviceIdentity.displayName(deps.settings)
        planIdentity = DeviceIdentity.current(deps.settings)
        planRules = SafetyRules.bundled()
    }
    // 本机没装的包只有包名：总库里带名字的那些（用户上报时填的，如「漩涡」）拿来当显示名。
    val libraryNames by produceState<Map<String, String>>(emptyMap(), planId) {
        value = runCatching {
            deps.bloatRepository.local()
                .mapNotNull { (pkg, data) -> data.name.takeIf { it.isNotBlank() }?.let { pkg to it } }
                .toMap()
        }.getOrDefault(emptyMap())
    }
    val routeScope = rememberCoroutineScope()
    PlanDetailScreen(
        planId = planId,
        libraryNames = libraryNames,
        onOpenOwnPlans = {
            // 新手指引的「去看本机方案」：范围切到本机，再回到「方案」页；不在返回栈里就新开一个。
            routeScope.launch {
                deps.settings.setPlanScope(PlanScope.ThisPhone.toStoredValue())
                if (!navController.popBackStack(Screen.Rules.route, inclusive = false)) {
                    navController.navigate(Screen.Rules.route) { launchSingleTop = true }
                }
            }
        },
        repository = communityRepository,
        profile = planProfile,
        onNavigateBack = { navController.navigateUp() },
        author = planAuthor,
        apps = appListViewModel.apps,
        rules = planRules,
        notes = deps.notes,
        owner = planIdentity.owner.ifEmpty { planIdentity.token },
        token = planIdentity.token,
        social = socialRepository,
        shareOwner = planIdentity.owner.ifEmpty { planIdentity.token },
        onSendShare = { plan, target ->
            socialRepository.sendShare(
                owner = planIdentity.owner.ifEmpty { planIdentity.token },
                conversation = target.id,
                kind = "plan",
                target = plan.id.toString(),
                title = plan.title,
                note = plan.deviceLabel,
            ) != null
        },
        onCopyShareLink = { plan ->
            // 不拼网页地址：方案没有可公开的静态页面，分享码才是接收方在应用里能打开的那一份。
            val code = ShareCode.of(plan.id)
            platform.copyToClipboard(ShareCode.message(plan.id, plan.title, plan.deviceLabel))
            platform.showMessage(txtShareCopied.replace("%1\$s", code))
        },
        onOpenApp = { pkg -> navController.navigate(Screen.AppDetail.routeForApp(pkg)) },
        // "Use this plan": select its packages on the app list and go there, so the uninstall action
        // is one tap away. 方案是别人那台手机上录的：本机没有的包直接跳过——对着不存在的包跑一遍，
        // 唯一的结果是一条「设备上已经找不到这个包了」的失败记录（OPPO 的清单用在这台小米上就是
        // 这样）。跳过的那几个只报个数，不在记录里留字。
        onUsePlan = { plan ->
            val packages = plan.packages
            val onDevice = appListViewModel.apps
                .filter { !it.isUninstalled }
                .mapTo(HashSet()) { it.packageName }
            // 列表还没扫完（或没权限、被系统裁过）时不筛：那时"没读到"不等于"本机没有"。
            val usable = if (onDevice.isEmpty() || appListViewModel.appListRestricted) {
                packages
            } else {
                packages.filter { it in onDevice }
            }
            val skipped = packages.size - usable.size
            appListViewModel.selectedApps.clear()
            appListViewModel.selectedApps.addAll(usable)
            navController.navigate(Screen.Main.route) { launchSingleTop = true }
            // Record only after the confirmation dialog, before the selection is actually applied.
            val proof = planIdentity.token
            if (proof.isNotBlank()) {
                routeScope.launch { communityRepository.recordPlanUse(plan.id, proof) }
            }
            if (skipped > 0) platform.showMessage(txtSkipped.replace("%1\$d", skipped.toString()))
        },
        // The callback receives the plan after the user confirms; the server identifies adopters by token.
        // Sharing hands the plan to the clipboard as a code; the receiver's app reads it at launch
        // and opens this same page. The device line rides along so the message says which phone the
        // plan was proven on, which is the part that makes the code worth opening.
        onShare = { plan ->
            val code = ShareCode.of(plan.id)
            platform.copyToClipboard(ShareCode.message(plan.id, plan.title, plan.deviceLabel))
            platform.showMessage(txtShareCopied.replace("%1\$s", code))
        },
        anchorCommentId = anchorCommentId,
        // The page knows whose plan it is; handing that back keeps this call from guessing that the
        // uploader is this install.
        onOpenUploader = { owner ->
            if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
        },
        // 方案详情里那些「点一下说一句」的小提示（比如卡片角上「卸得太多」的披带）：走平台的
        // toast，和别处的提示同一套。
        onMessage = { line -> platform.showMessage(line) },
        setupGate = setupGate,
    )
}

/**
 * The app page itself, in one place: the plain route and the comment-anchored one differ by one
 * argument, so the wiring lives here once.
 *
 * @param anchorCommentId the comment to lead with, 0 for "top of the page".
 */
@Composable
private fun AppDetailRoute(
    packageName: String,
    anchorCommentId: Long,
    navController: NavHostController,
    handler: CantaHandler,
    deps: CantaAppDependencies,
    communityRepository: PlanRepository,
    socialRepository: SocialRepository,
    appListViewModel: AppListViewModel,
    platform: CantaPlatform,
    mainViewModel: MainViewModel,
    settingsViewModel: SettingsViewModel,
    /** 名字与头像设过了没有：没设过这一页的评论发不出去。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /** 收藏 / 取消收藏应用之后同步到服务端（邮件提醒用）。 */
    onSavedAppsChanged: () -> Unit = {},
) {
    val txtCopied = stringResource(Res.string.ca_copied)
    var appProfile by remember { mutableStateOf<DeviceProfile?>(null) }
    var appAuthor by remember { mutableStateOf("") }
    // Who the vote and the comments are recorded under: the number this install owns, or the token
    // itself before the backend has given it one. The full token, not a slice: "my comments" is
    // looked up by the same value, and a slice matches nothing the backend stores.
    var appVoter by remember { mutableStateOf("") }
    // The secret that proves the number, needed to delete a comment of this install.
    var appToken by remember { mutableStateOf("") }
    // 本机扫不到这个包时的那条总库条目：方案里带着别的机型才有的包时，点进来仍然要有说明
    // （`com.qti.qcc` 这类高通组件在小米机上就是扫不到的）。
    val detailApp = appListViewModel.apps.firstOrNull { it.packageName == packageName }
    val appFallback by produceState<BloatData?>(initialValue = null, packageName, detailApp?.bloatData) {
        val local = runCatching { deps.bloatRepository.local()[packageName] }.getOrNull()
        if (local != null) {
            value = local
            return@produceState
        }
        // 本地总库里没有：可能是刚通过上报、还没轮到每周一次核对的新增包；当天补拉一次修正表再读。
        runCatching { deps.bloatRepository.refreshCorrectionsToday() }
        value = runCatching { deps.bloatRepository.local()[packageName] }.getOrNull()
            ?: detailApp?.bloatData
    }
    LaunchedEffect(Unit) {
        appProfile = handler.deviceProfile()
        appAuthor = DeviceIdentity.displayName(deps.settings)
        val identity = DeviceIdentity.current(deps.settings)
        appVoter = identity.owner.ifEmpty { identity.token }
        appToken = identity.token
    }
    AppDetailScreen(
        packageName = packageName,
        app = detailApp,
        profile = appProfile,
        notes = deps.notes,
        savedApps = deps.savedApps,
        favoriteUpdates = deps.favoriteUpdates,
        onSavedAppsChanged = onSavedAppsChanged,
        author = appAuthor,
        onOpenUrl = { platform.openUrl(it) },
        // 「推荐替换」那一行：条目本来就从我们自己的目录里取的，先在应用内打开它的详情页
        // （介绍 / 下载安装 / 评论都在那儿）；路由没接上或条目不在目录里，才照老样子开浏览器。
        onOpenRecommendDetail = { app ->
            runCatching {
                navController.navigate(Screen.RecommendDetail.routeFor("app", app.id)) {
                    launchSingleTop = true
                }
            }.isSuccess
        },
        onNavigateBack = { navController.navigateUp() },
        repository = communityRepository,
        social = socialRepository,
        owner = appVoter,
        onSendShare = { card, target ->
            socialRepository.sendShare(
                owner = appVoter,
                conversation = target.id,
                kind = card.kind,
                target = card.target,
                title = card.title,
                note = card.note,
            ) != null
        },
        // 分享面板里的「复制」：应用详情复制的是包名（本应用的用户粘进搜索框就能找到它），
        // 方案详情复制的是分享码（接收方在本应用里粘贴就打开这一份）。
        onCopyShareLink = { text ->
            platform.copyToClipboard(text)
            platform.showMessage(txtCopied)
        },
        onCopyDescription = { text ->
            platform.copyToClipboard(text)
            platform.showMessage(txtCopied)
        },
        voter = appVoter,
        token = appToken,
        onOpenDescriptionFixes = { pkg ->
            navController.navigate(Screen.DescriptionFix.routeForApp(pkg))
        },
        onOpenLevelFixes = { pkg ->
            navController.navigate(Screen.LevelFix.routeForApp(pkg))
        },
        // A plan opened from this page's drawer: the same page the plans list opens, so the reader
        // can go back to the app they were reading about.
        onOpenPlan = { id -> navController.navigate(Screen.PlanDetail.routeFor(id)) },
        // 点评论头像：看那个人的主页（作品＝他上传过的方案）。
        onOpenProfile = { owner ->
            if (owner.isNotEmpty()) navController.navigate(Screen.Uploader.routeFor(owner))
        },
        anchorCommentId = anchorCommentId,
        // 卸载与恢复交给主屏那一个 view model：确认框、设备规则、占用检查、生物识别和结果
        // 提示因此和列表页是同一套代码，而不是这一页自己另写一遍。
        onUninstall = { mainViewModel.uninstallPackage(packageName) },
        onReinstall = { mainViewModel.reinstallPackage(packageName) },
        // 只有 Android 的 Root 挂载模块能完成系统化；其他平台不显示这个入口。
        onSystemize = if (platform.supportsRootSystemize) {
            { pkg -> platform.systemizeApp(pkg) }
        } else {
            null
        },
        isSystemized = platform.isSystemizedByCanta(packageName),
        onRevertSystemize = if (platform.supportsRootSystemize) {
            { pkg -> platform.revertSystemize(pkg) }
        } else {
            null
        },
        onRebootSystem = if (platform.supportsRootSystemize) {
            { platform.rebootForSystemize() }
        } else {
            null
        },
        // 名字/头像没设过：这一页收不了评论，发送键灰掉并说一句为什么。
        setupGate = setupGate,
        fallback = appFallback,
        // 「这台机器能不能卸 / 能不能停用」那条判断要通道：同一台机器换通道结论不一样。
        privilege = handler.privilegeKind,
    )
    // 上面那两个动作的弹窗由主屏用的那份实现来画：同一个 dialog 状态，同样的措辞。
    MainDialogs(
        handler = handler,
        platform = platform,
        mainViewModel = mainViewModel,
        history = deps.history,
        settingsViewModel = settingsViewModel,
        capabilityBadgesOn = settingsViewModel.showCapabilityBadges.value,
    )
}

/**
 * 通知栏那一行的正文。
 *
 * 后端的 `last_body` 对图片消息存的是图片地址而不是一句话（`message_send_image` 把地址写进 `body`）：
 * 新消息是图床的 `https://.../file/<id>`，老消息是 `chat-images` 的对象路径。把它原样摆进通知栏
 * 等于糊一串谁也读不懂的字符，所以两种形状都按图片处理、只写「[图片]」：
 * "/" 开头又没有空格的老路径，以及 http(s) 且带 `/file/` 的图床直链（人发的一句裸链接不会长这样，
 * 所以这一条不会把分享的网址误判成图片）。
 */
private fun noticeBody(
    lastBody: String,
    newMessage: String,
    card: String,
    image: String,
): String {
    val text = lastBody.trim()
    val looksLikeImageUrl = (text.startsWith("https://") || text.startsWith("http://")) &&
        text.contains("/file/") && !text.contains(' ')
    return when {
        text.isEmpty() -> newMessage
        // 分享卡片/名片在库里是 JSON：通知栏不能大字报一串大括号。
        text.startsWith("{") && (text.contains("\"k\"") || text.contains("\"o\"")) -> card
        text.startsWith("/") && !text.contains(' ') -> image
        looksLikeImageUrl -> image
        // 通知栏正文两三行就是极限，长消息在通知里截断比撑成一大块更容易读；点进去是全文。
        text.length > 120 -> text.take(117) + "…"
        else -> text
    }
}
