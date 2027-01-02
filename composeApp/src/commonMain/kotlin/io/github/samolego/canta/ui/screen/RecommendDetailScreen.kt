package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.ApkFileInfo
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.INSTALL_PROGRESS_UNKNOWN
import io.github.samolego.canta.core.InstallStage
import io.github.samolego.canta.core.InstalledApp
import io.github.samolego.canta.core.RememberedApk
import io.github.samolego.canta.core.UpdateDownload
import io.github.samolego.canta.core.UpdateDownloadFailure
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.COMMENT_KIND_RECOMMEND
import io.github.samolego.canta.data.community.FIRST_REPLY_BATCH
import io.github.samolego.canta.data.community.NEXT_REPLY_BATCH
import io.github.samolego.canta.data.community.PlanComment
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.withAnchorFirst
import io.github.samolego.canta.data.community.recommendCommentTarget
import io.github.samolego.canta.data.community.threads
import io.github.samolego.canta.data.community.updatedComment
import io.github.samolego.canta.data.recommend.ApkChannel
import io.github.samolego.canta.data.recommend.AppMirror
import io.github.samolego.canta.data.recommend.GithubApk
import io.github.samolego.canta.data.recommend.GithubAsset
import io.github.samolego.canta.data.recommend.GithubRelease
import io.github.samolego.canta.data.recommend.MirrorApp
import io.github.samolego.canta.data.recommend.RecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.data.recommend.SuggestedApp
import io.github.samolego.canta.data.recommend.SuggestedAppVote
import io.github.samolego.canta.data.recommend.githubOwnerOf
import io.github.samolego.canta.data.recommend.githubProxyUrl
import io.github.samolego.canta.data.recommend.githubApkDownloadUrls
import io.github.samolego.canta.data.recommend.githubProjectUrl
import io.github.samolego.canta.data.recommend.githubRepoOf
import io.github.samolego.canta.data.recommend.githubReadmeFileTarget
import io.github.samolego.canta.data.recommend.mirrorSizeLabel
import io.github.samolego.canta.data.recommend.normalizeReadmeMarkdown
import io.github.samolego.canta.data.recommend.recommendProjectKey
import kotlinx.serialization.Serializable
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.about_check_update
import io.github.samolego.canta.generated.resources.about_up_to_date
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.about_download_failed
import io.github.samolego.canta.generated.resources.about_download_failed_network
import io.github.samolego.canta.generated.resources.about_download_failed_storage
import io.github.samolego.canta.generated.resources.about_download_failed_timeout
import io.github.samolego.canta.generated.resources.about_download_failed_unsupported
import io.github.samolego.canta.generated.resources.about_install_apk_missing
import io.github.samolego.canta.generated.resources.plan_comment_send
import io.github.samolego.canta.generated.resources.recommend_apk_almost
import io.github.samolego.canta.generated.resources.recommend_apk_asset_compatible
import io.github.samolego.canta.generated.resources.recommend_apk_asset_selected
import io.github.samolego.canta.generated.resources.recommend_apk_assets_hint
import io.github.samolego.canta.generated.resources.recommend_apk_cached_hint
import io.github.samolego.canta.generated.resources.recommend_apk_cancel
import io.github.samolego.canta.generated.resources.recommend_apk_confirm_download
import io.github.samolego.canta.generated.resources.recommend_apk_device_abi
import io.github.samolego.canta.generated.resources.recommend_apk_for_abi
import io.github.samolego.canta.generated.resources.recommend_apk_here_installed
import io.github.samolego.canta.generated.resources.recommend_apk_hide_all_assets
import io.github.samolego.canta.generated.resources.recommend_apk_hide_all_versions
import io.github.samolego.canta.generated.resources.recommend_apk_install_cached
import io.github.samolego.canta.generated.resources.recommend_apk_installed
import io.github.samolego.canta.generated.resources.recommend_apk_latest
import io.github.samolego.canta.generated.resources.recommend_apk_looking
import io.github.samolego.canta.generated.resources.recommend_apk_minutes
import io.github.samolego.canta.generated.resources.recommend_apk_no_versions
import io.github.samolego.canta.generated.resources.recommend_apk_none
import io.github.samolego.canta.generated.resources.recommend_apk_notes_images
import io.github.samolego.canta.generated.resources.recommend_apk_open
import io.github.samolego.canta.generated.resources.recommend_apk_open_failed
import io.github.samolego.canta.generated.resources.recommend_apk_plan_downgrade
import io.github.samolego.canta.generated.resources.recommend_apk_plan_install
import io.github.samolego.canta.generated.resources.recommend_apk_plan_reinstall
import io.github.samolego.canta.generated.resources.recommend_apk_plan_update
import io.github.samolego.canta.generated.resources.recommend_apk_remaining
import io.github.samolego.canta.generated.resources.recommend_apk_same_version
import io.github.samolego.canta.generated.resources.recommend_apk_seconds
import io.github.samolego.canta.generated.resources.recommend_apk_show_all_assets
import io.github.samolego.canta.generated.resources.recommend_apk_show_all_versions
import io.github.samolego.canta.generated.resources.recommend_apk_speed
import io.github.samolego.canta.generated.resources.recommend_apk_stage_installing
import io.github.samolego.canta.generated.resources.recommend_apk_stage_preparing
import io.github.samolego.canta.generated.resources.recommend_apk_stage_pushing
import io.github.samolego.canta.generated.resources.recommend_apk_stage_root
import io.github.samolego.canta.generated.resources.recommend_apk_stage_staging
import io.github.samolego.canta.generated.resources.recommend_apk_update_to
import io.github.samolego.canta.generated.resources.recommend_apk_channel_dev
import io.github.samolego.canta.generated.resources.recommend_apk_channel_empty
import io.github.samolego.canta.generated.resources.recommend_apk_channel_stable
import io.github.samolego.canta.generated.resources.recommend_apk_check_hint
import io.github.samolego.canta.generated.resources.recommend_apk_download_dev
import io.github.samolego.canta.generated.resources.recommend_apk_download_short
import io.github.samolego.canta.generated.resources.recommend_apk_no_latest_check
import io.github.samolego.canta.generated.resources.recommend_apk_updated_at
import io.github.samolego.canta.generated.resources.recommend_rank_current
import io.github.samolego.canta.generated.resources.recommend_rank_empty
import io.github.samolego.canta.generated.resources.recommend_rank_title
import io.github.samolego.canta.generated.resources.share_follow
import io.github.samolego.canta.generated.resources.share_following
import io.github.samolego.canta.generated.resources.recommend_apk_version_assets
import io.github.samolego.canta.generated.resources.recommend_apk_version_prerelease
import io.github.samolego.canta.generated.resources.recommend_apk_version_stable
import io.github.samolego.canta.generated.resources.recommend_apk_versions_collapse
import io.github.samolego.canta.generated.resources.recommend_apk_versions_title
import io.github.samolego.canta.generated.resources.recommend_by
import io.github.samolego.canta.generated.resources.recommend_close
import io.github.samolego.canta.generated.resources.recommend_closed_hint
import io.github.samolego.canta.generated.resources.recommend_comment_empty
import io.github.samolego.canta.generated.resources.recommend_detail_back
import io.github.samolego.canta.generated.resources.recommend_detail_loading
import io.github.samolego.canta.generated.resources.recommend_detail_missing
import io.github.samolego.canta.generated.resources.recommend_detail_title
import io.github.samolego.canta.generated.resources.recommend_open_browser
import io.github.samolego.canta.generated.resources.common_more
import io.github.samolego.canta.generated.resources.rd_agree
import io.github.samolego.canta.generated.resources.rd_agree_ratio
import io.github.samolego.canta.generated.resources.rd_all_comments
import io.github.samolego.canta.generated.resources.rd_apk_no_package
import io.github.samolego.canta.generated.resources.rd_apk_no_version
import io.github.samolego.canta.generated.resources.rd_apk_offline
import io.github.samolego.canta.generated.resources.rd_comments_backend
import io.github.samolego.canta.generated.resources.rd_copy_link
import io.github.samolego.canta.generated.resources.rd_delete_body
import io.github.samolego.canta.generated.resources.rd_delete_comment
import io.github.samolego.canta.generated.resources.rd_disagree
import io.github.samolego.canta.generated.resources.rd_downvote_missing
import io.github.samolego.canta.generated.resources.rd_err_comments
import io.github.samolego.canta.generated.resources.rd_err_logs
import io.github.samolego.canta.generated.resources.rd_err_rec
import io.github.samolego.canta.generated.resources.rd_handed_off
import io.github.samolego.canta.generated.resources.rd_image_failed
import io.github.samolego.canta.generated.resources.rd_info_app
import io.github.samolego.canta.generated.resources.rd_info_author
import io.github.samolego.canta.generated.resources.rd_info_category
import io.github.samolego.canta.generated.resources.rd_info_homepage
import io.github.samolego.canta.generated.resources.rd_info_language
import io.github.samolego.canta.generated.resources.rd_info_license
import io.github.samolego.canta.generated.resources.rd_info_readme
import io.github.samolego.canta.generated.resources.rd_info_stars
import io.github.samolego.canta.generated.resources.rd_info_topics
import io.github.samolego.canta.generated.resources.rd_info_updated
import io.github.samolego.canta.generated.resources.rd_install_abi
import io.github.samolego.canta.generated.resources.rd_install_blocked
import io.github.samolego.canta.generated.resources.rd_install_blocked_short
import io.github.samolego.canta.generated.resources.rd_install_failed_unknown
import io.github.samolego.canta.generated.resources.rd_install_incompatible
import io.github.samolego.canta.generated.resources.rd_installed
import io.github.samolego.canta.generated.resources.rd_installed_named
import io.github.samolego.canta.generated.resources.rd_latest
import io.github.samolego.canta.generated.resources.rd_handed_to_installer
import io.github.samolego.canta.generated.resources.rd_latest_unknown
import io.github.samolego.canta.generated.resources.rd_link_copied
import io.github.samolego.canta.generated.resources.rd_listed
import io.github.samolego.canta.generated.resources.rd_loading
import io.github.samolego.canta.generated.resources.rd_loading_short
import io.github.samolego.canta.generated.resources.rd_local_state
import io.github.samolego.canta.generated.resources.rd_mirror
import io.github.samolego.canta.generated.resources.rd_no_comments
import io.github.samolego.canta.generated.resources.rd_not_installed
import io.github.samolego.canta.generated.resources.rd_official
import io.github.samolego.canta.generated.resources.rd_offline_comments
import io.github.samolego.canta.generated.resources.rd_offline_logs
import io.github.samolego.canta.generated.resources.rd_offline_rec
import io.github.samolego.canta.generated.resources.rd_offline_send
import io.github.samolego.canta.generated.resources.rd_package
import io.github.samolego.canta.generated.resources.rd_readme_back
import io.github.samolego.canta.generated.resources.rd_readme_failed
import io.github.samolego.canta.generated.resources.rd_readme_loading
import io.github.samolego.canta.generated.resources.rd_repo
import io.github.samolego.canta.generated.resources.rd_send_failed
import io.github.samolego.canta.generated.resources.rd_send_failed_hint
import io.github.samolego.canta.generated.resources.rd_share
import io.github.samolego.canta.generated.resources.rd_share_link
import io.github.samolego.canta.generated.resources.rd_shared
import io.github.samolego.canta.generated.resources.rd_switch_route
import io.github.samolego.canta.generated.resources.rd_open_original
import io.github.samolego.canta.generated.resources.rd_open_accelerated
import io.github.samolego.canta.generated.resources.rd_open_accelerated_hint
import io.github.samolego.canta.generated.resources.rd_testing_routes
import io.github.samolego.canta.generated.resources.rd_text_only
import io.github.samolego.canta.generated.resources.rd_time_days
import io.github.samolego.canta.generated.resources.rd_time_hours
import io.github.samolego.canta.generated.resources.rd_time_just_now
import io.github.samolego.canta.generated.resources.rd_time_minutes
import io.github.samolego.canta.generated.resources.rd_time_months
import io.github.samolego.canta.generated.resources.rd_time_years
import io.github.samolego.canta.generated.resources.rd_unmarked
import io.github.samolego.canta.generated.resources.rd_vote_closed
import io.github.samolego.canta.generated.resources.rd_vote_failed
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.CommentComposer
import io.github.samolego.canta.ui.component.ShareSheet
import io.github.samolego.canta.ui.component.ShareSheetChannel
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.component.commentThreads
import io.github.samolego.canta.ui.component.rememberCommentAnchorHighlight
import io.github.samolego.canta.ui.component.dismissInputOnTap
import io.github.samolego.canta.ui.component.threadKey
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.util.BeijingTime
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.formatFileSize
import io.github.samolego.canta.util.PackageTelemetry
import io.github.samolego.canta.util.UpdateReport
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import io.github.samolego.canta.data.preset.generateUuid
import org.jetbrains.compose.resources.stringResource

/** 来源之一：内置目录里的条目，`key` 是它的字符串 id（`cyime` 这种）。 */
internal const val RECOMMEND_SOURCE_APP: String = "app"

/** 来源之二：社区提交的条目，`key` 是它后端的数字 id；认不出来就当"没了"。 */
internal const val RECOMMEND_SOURCE_SUGGESTION: String = "suggestion"

/** 详情页头像方块的边长：比列表里的卡片大一档，因为它现在是整页的主视觉。 */
private val HeroTileSize = 58.dp

/**
 * 一条推荐条目在详情页上要的几样东西。
 *
 * 目录条目（[RecommendedApp]）和社区条目（[SuggestedApp]）是两个数据类，能画的东西不一样：社区那条
 * 没有"能替换哪些包"，目录那条没有票数。页面只认这一份小的，两个来源各写一个转换，
 * 免得详情页里到处 `when (source)`。
 */
@Serializable
private data class FollowedApps(val ids: Set<String> = emptySet())

private data class DetailEntry(
    val name: String,
    val author: String,
    val category: String,
    val url: String,
    val summary: String,
    val license: String,
    val tileMark: String,
    /** 条目图标：图床直链或打包资源路径；空串 = 没有图，退回 [tileMark] 那个色块。 */
    val icon: String = "",
    /** 目录条目自带的图标底色；社区条目没有这一项，空串时按 [key] 现挑一个（见 [accentOf]）。 */
    val accent: String,
    /** 这条替换掉的系统包；社区条目没有这一栏，就是空表。 */
    val replaces: List<String>,
    /**
     * 这个项目装上以后的包名（`applicationId`）；不知道的时候是空串（社区条目一律如此）。
     *
     * 有它才能回答"**没从这里装过**的人本机装没装、装的是哪个版本"：`rememberedApkInstall(url)`
     * 只知道"上次从这里装的那一份"，从别处装的、系统自带的根本查不到。名字来自目录条目的
     * `packageName`（见 [detailOf]），空串时 [ApkSlot.refresh] 才退回去读本地记录。
     */
    val packageName: String = "",
    /**
     * 这条是不是开源项目。
     *
     * 闭源的（Via 浏览器那种"好用但没开源"的）不讲"从 GitHub 下载 / 更新"：详情页里那块整个不画，
     * 只留顶栏右上角那条去浏览器 / 官网的按钮。目录条目自己带这个字段，社区条目一律是开源的
     * （提交表单只收 GitHub 项目）。
     */
    val openSource: Boolean = true,
    /**
     * 社区条目本身，含票数、我投过什么、够不够票上榜；目录条目是 null。
     *
     * 留住整条而不是只留几个数：投票之后要按 [voteStateOf] 重算"还差几票"，而那句话是从这条
     * 数据算出来的。目录条目不投票，所以这里没有第二套字段。
     */
    val suggestion: SuggestedApp? = null,
    /** README 原文（Markdown，图片地址已转绝对地址）；空串 = 没有（社区条目、非 GitHub 条目都是空）。 */
    val readmeMarkdown: String = "",
    /** 仓库主页；空串 = 没有。 */
    val homepage: String = "",
    /** 主要开发语言；空串 = 未知。 */
    val language: String = "",
    /** GitHub Star 数；null = 未知。 */
    val stars: Int? = null,
    /** 仓库 topics / 标签。 */
    val topics: List<String> = emptyList(),
    /** 仓库最近一次 push 的日期（YYYY-MM-DD）；空串 = 未知。 */
    val repoUpdatedAt: String = "",
)

/** 目录条目 → 详情页那一份。 */
private fun detailOf(app: RecommendedApp): DetailEntry = DetailEntry(
    name = app.name,
    author = app.author,
    category = app.category,
    url = app.url,
    summary = app.summary,
    license = app.license,
    tileMark = app.tileMark,
    icon = app.icon,
    accent = app.accent,
    replaces = app.replacesPackages,
    // 目录条目自己写着包名：进页面就能查"本机装没装"，不必先从这里装过一次。
    packageName = app.packageName,
    // 闭源的条目不谈下载 / 更新（见 [DetailEntry.openSource]）。
    openSource = app.openSource,
    readmeMarkdown = app.readmeMarkdown,
    homepage = app.homepage,
    language = app.language,
    stars = app.stars,
    topics = app.topics,
    repoUpdatedAt = app.repoUpdatedAt,
)

/** 社区条目 → 详情页那一份。 */
private fun detailOf(app: SuggestedApp): DetailEntry = DetailEntry(
    name = app.name,
    author = app.author,
    category = app.category,
    url = app.url,
    summary = app.summary,
    license = app.license,
    tileMark = app.tileMark,
    icon = app.icon,
    accent = "",
    replaces = emptyList(),
    // 社区条目没有包名这一栏：只能靠"上次从这里装过"的本地记录去查（见 [ApkSlot.refresh]）。
    packageName = "",
    suggestion = app,
)

/**
 * 一个推荐条目的整页：图标、名字、作者、许可证、分类、介绍、版本与下载，以及下面那条能回话的
 * 评论线程。
 *
 * 为什么从弹窗改成整页（用户的原话是「我不是让你改成单独页面吗，就跟那个应用详情和方案详情的
 * 那种页面一样，可以交流的」）：评论是要读、要回、要滚的东西，弹窗高度有限、外面还压着一层遮罩，
 * 一屏只放得下三条，回一句要跟滚动条抢；应用详情页和方案详情页怎么画评论，这里就怎么画。
 *
 * 条目本身按 [source] + [key] 重新取一次，而不是从上一个页面把对象塞进参数：页面被写进返回栈
 * 之后参数就定死了，进程被回收再回来也只能靠路由里的那两个字段重新找一遍——和方案详情页
 * 按 id 去列表里捞是同一条路子。
 *
 * 评论的身份是「项目地址」（[recommendCommentTarget]），不是列表下标：地址跨设备、跨版本对得齐
 * 同一件事，榜单重排也不会把评论挂到别人名下。
 *
 * @param source [RECOMMEND_SOURCE_APP] 或 [RECOMMEND_SOURCE_SUGGESTION]。
 * @param key 目录条目的字符串 id，或社区条目的数字 id（路由里是字符串）。
 * @param author 署名；[authorId] 为空时也当身份用。
 * @param authorId 身份号：评论挂在这上面，删除和点赞也按它算。
 * @param token 证明这个身份号的秘密；删除自己写的评论要它。
 * @param profile 本机机型与系统。发评论时一起交给后端，别人看到的评论行才有「Redmi K70 · HyperOS 2」
 *   那一列——取法与 [AppDetailScreen]、方案详情页相同（都是 `CantaHandler.deviceProfile()`）；拿不到时
 *   是 null，那时评论就不带这一列，而不是写一个假机型。
 * @param onVoteSuggestion 给社区条目投认同 / 不认同，返回投完之后的三个数；null 表示没投上。
 *   由调用方接（`CantaApp` 里就是 `communityRepository.voteSuggestedApp(...)`）：这一页是独立路由，
 *   拿不到推荐页里那份"正在投哪一条"的状态，所以投票这一件事走回调，两个页面用同一个后端调用。
 *   null 表示没接线——那时按钮不画成可点，而不是点了报"没投上"。
 */
@Composable
fun RecommendDetailScreen(
    source: String,
    key: String,
    platform: CantaPlatform,
    repository: PlanRepository? = null,
    author: String = "",
    authorId: String = "",
    token: String = "",
    /** 本机机型与系统：发评论时带上，评论行才有那一列机型 / 系统（见上面的 `@param`）。 */
    profile: DeviceProfile? = null,
    onNavigateBack: () -> Unit = {},
    /** 社区条目的认同 / 不认同；见上面的 `@param`。 */
    onVoteSuggestion: (suspend (id: Long, agree: Boolean) -> SuggestedAppVote?)? = null,
    /** 名字与头像设过了没有：没设过这条线程收不了评论（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 聊天后端：有它顶栏才有「分享」——发给私聊 / 群，或者把链接复制走。
     *
     * 用 [SocialRepository] 而不是 [PlanRepository]：消息那条路（会话列表、发消息）在社交后端上，
     * 方案后端没有发送口。null 时分享按钮整个不画，而不是画一颗点了没反应的按钮。
     */
    social: SocialRepository? = null,
    /**
     * 按应用名在本机找一个包名（轻量兜底）。
     *
     * 目录里大多数条目登记了 `applicationId`，直接 `getPackageInfo` 就能回答"装没装"；少数条目
     * （Via 那种闭源的、以及社区提交的）没有这一栏，这时用本机应用列表按名字对一次，才能把
     * 「本机已装 X / 本机未安装」说出来。null 表示调用方没接——那时这几条只能靠"从这里装过"的记录。
     */
    resolvePackageByName: (suspend (String) -> String?)? = null,
    /** 安装失败时把原始日志异步上报（复用自更新的 update_report 通道）；没接时为 null。 */
    telemetry: PackageTelemetry? = null,
    /**
     * 从「我的评论 / 最近评论」点进来的那一条：进页后滚到评论区、展开它的回复、连闪两下。
     *
     * 0 表示普通打开。评论目标（项目地址）不变——锚点只影响排序与落点。
     */
    focusCommentId: Long = 0L,
    /** 从推荐列表点「下载」进入时，详情首帧自动开始默认稳定版下载。 */
    autoDownload: Boolean = false,
) {
    // 这句在 LazyColumn 的 DSL 里用，那里读不了 stringResource。
    val officialTag = stringResource(Res.string.rd_official)
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtOfflineRec = stringResource(Res.string.rd_offline_rec)
    val txtErrRec = stringResource(Res.string.rd_err_rec)
    val txtOfflineComments = stringResource(Res.string.rd_offline_comments)
    val txtErrComments = stringResource(Res.string.rd_err_comments)
    val txtOfflineLogs = stringResource(Res.string.rd_offline_logs)
    val txtErrLogs = stringResource(Res.string.rd_err_logs)
    val txtOfflineSend = stringResource(Res.string.rd_offline_send)
    val txtSendFailed = stringResource(Res.string.rd_send_failed)
    val txtSendFailedHint = stringResource(Res.string.rd_send_failed_hint)
    val txtTextOnly = stringResource(Res.string.rd_text_only)
    val txtVoteFailed = stringResource(Res.string.rd_vote_failed)
    val txtDownvoteMissing = stringResource(Res.string.rd_downvote_missing)
    val txtLinkCopied = stringResource(Res.string.rd_link_copied)

    // 评论署名：目录条目和社区条目共用同一套身份，与推荐页那些投稿是同一份。
    val me = authorId.ifEmpty { author }
    val authorLabel = author.ifEmpty { "u-anon" }

    var entry by remember(source, key) { mutableStateOf<DetailEntry?>(null) }
    var loading by remember(source, key) { mutableStateOf(true) }
    /** 这一趟没拿到（网络 / 后端），和"回答里没有这一条"是两件事，说法也不同。 */
    var loadError by remember(source, key) { mutableStateOf<String?>(null) }
    /** 正在投的那一票：同一时刻只发一趟。 */
    var voting by remember(source, key) { mutableStateOf(false) }
    var autoDownloadStarted by remember(source, key, autoDownload) { mutableStateOf(false) }
    val followCacheKey = "recommend:followed:$me"
    var followedApps by remember(followCacheKey) {
        mutableStateOf(ScreenCache.get<FollowedApps>(followCacheKey)?.ids.orEmpty())
    }
    var categoryRank by remember(source, key) { mutableStateOf<Int?>(null) }
    var categoryRankItems by remember(source, key) { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var showRanking by remember(source, key) { mutableStateOf(false) }

    // 评论：与方案详情页同一套——线程、排序、展开、回复、删除、点赞、底部发表框。
    var comments by remember(source, key, me) { mutableStateOf<List<PlanComment>>(emptyList()) }
    var commentsLoading by remember(source, key) { mutableStateOf(true) }
    var commentsError by remember(source, key) { mutableStateOf<String?>(null) }
    var reloadKey by remember(source, key) { mutableIntStateOf(0) }
    /**
     * 下半部分停在哪个 tab：进页面先看评论（用户的要求是这一页先"能交流"，更新日志和应用信息
     * 是补充），几格都在同一页里切，不跳路由。「历史版本」也在这条 tab 行里，点开即摊开版本列表。
     */
    var tab by remember(source, key) { mutableStateOf(DetailTab.COMMENTS) }
    /** 评论排序：最新发布 / 最新回复 / 最热评论（见 [RecommendCommentSort]）。 */
    var sort by remember(source, key) { mutableStateOf(RecommendCommentSort.NEWEST) }
    /** 排序下拉开着没有：评论头右侧那一颗「最新回复 ▾」。 */
    var sortMenuOpen by remember(source, key) { mutableStateOf(false) }
    /**
     * 这一次要给几星（0 = 没打分）。
     *
     * TODO(comment-rating)：`comment_add` 还没有 `p_rating`，所以这个值现在只活在页面上，
     * 发送时页面会明确说"只发了文字"。接口加参数后，这一行就直接传下去，UI 不用再动。
     */
    var rating by remember(source, key) { mutableIntStateOf(0) }
    /** 「更新日志」那一格的数据：null = 还没读到（见 [ReleaseLogsSection]）。 */
    var logs by remember(source, key) { mutableStateOf<List<GithubRelease>?>(null) }
    var logsLoading by remember(source, key) { mutableStateOf(false) }
    var logsError by remember(source, key) { mutableStateOf<String?>(null) }
    /** 点踩只在每个 tab 里提醒一次：每下都弹 toast 会把人烦死。 */
    var dislikeNoticeShown by remember(source, key) { mutableStateOf(false) }
    var expandedThreads by remember(source, key) { mutableStateOf(setOf<Long>()) }
    var shownReplies by remember(source, key) { mutableStateOf(mapOf<Long, Int>()) }
    var replyTo by remember(source, key) { mutableStateOf<PlanComment?>(null) }
    var pendingDelete by remember(source, key) { mutableStateOf<PlanComment?>(null) }
    var draft by remember(source, key) { mutableStateOf("") }
    var sending by remember(source, key) { mutableStateOf(false) }
    var submitFailed by remember(source, key) { mutableStateOf(false) }
    var sendError by remember(source, key) { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    /** 分享面板（选会话 / 复制链接）开着没有。 */
    var sharing by remember(source, key) { mutableStateOf(false) }

    LaunchedEffect(source, key, me) {
        loading = true
        loadError = null
        // 目录条目按字符串 id 找；带 [COMMUNITY_ID_PREFIX] 的一律当作社区条目——推荐列表里
        // 「上榜」的那几条就是社区条目包成目录卡片的样子，它不在目录里（见 `openDetails`）。
        // 这里再收一次前缀，是为了返回栈 / 老链接里留下的派生 id 也能打开对的那一条。
        val communityKey = key.removePrefix(COMMUNITY_ID_PREFIX)
        val catalogEntry = source == RECOMMEND_SOURCE_APP && communityKey == key
        val repo = repository
        val id = communityKey.toLongOrNull() ?: 0L

        // 首帧先用本机缓存秒开（目录内存/磁盘缓存、社区条目磁盘缓存），网络刷新放到后面，
        // 不让一次慢请求把整页卡在「加载中」。
        val cached = if (catalogEntry) {
            Recommendations.peek()?.apps?.firstOrNull { it.id == key }?.let(::detailOf)
        } else {
            repo?.suggestedAppsCached(me)?.firstOrNull { it.id == id }?.let(::detailOf)
        }
        if (cached != null) {
            entry = cached
            loading = false
        }

        // 再向服务器刷新一次：拿到就用新的；失败时保留刚才的缓存，缓存也没有才显示错误。
        val fresh: DetailEntry? = when {
            catalogEntry -> Recommendations.load().apps.firstOrNull { it.id == key }?.let(::detailOf)

            repo == null -> {
                if (entry == null) loadError = txtOfflineRec
                null
            }

            else -> {
                val rows = repo.suggestedApps(me)
                if (rows == null) {
                    if (entry == null) loadError = repo.lastError ?: txtErrRec
                    null
                } else {
                    val hit = rows.firstOrNull { it.id == id }?.let(::detailOf)
                    // 社区条目的完整 README 交给页面里的后台 effect 去抓；不要在这里挡住详情页首屏。
                    // `suggestedApps` 有离线快照兜底：网络没通时它照样给一份列表。所以"列表里
                    // 没有这一条"并不等于"这一条被下掉了"——先看那一趟是不是失败过，是就说网络/
                    // 代理，别让人以为条目被删了，更别让人以为是自己看错了。
                    if (hit == null && entry == null && (repo.lastFailureWasNetwork || repo.lastError != null)) {
                        loadError = repo.lastError ?: txtErrRec
                    }
                    hit
                }
            }
        }
        if (fresh != null) entry = fresh
        // 请求成功、回答里却没有这一条：`entry` 留空，下面那句"这条推荐没找到"就是它。
        // 失败时上面已经写好了原因，两者不会同时出现。
        loading = false
    }

    LaunchedEffect(entry?.url, entry?.category, repository) {
        val current = entry ?: return@LaunchedEffect
        val repo = repository ?: return@LaunchedEffect
        // 排名只是锦上添花：只读已经加载好的目录缓存，不为它再发一次网络请求。
        val peers = Recommendations.peek()?.apps?.filter { it.category == current.category } ?: return@LaunchedEffect
        if (peers.size <= 1) {
            categoryRank = null
            categoryRankItems = emptyList()
            return@LaunchedEffect
        }
        val metadata = repo.recommendAppMetadata(peers.map { it.url }) ?: return@LaunchedEffect
        val ranked = peers
            .map { app -> app to (metadata[recommendProjectKey(app.url)]?.downloadCount ?: 0L) }
            .sortedWith(compareByDescending<Pair<RecommendedApp, Long>> { it.second }.thenBy { it.first.name })
        val currentKey = recommendProjectKey(current.url)
        categoryRank = ranked.indexOfFirst { recommendProjectKey(it.first.url) == currentKey }
            .takeIf { it >= 0 }
            ?.plus(1)
        categoryRankItems = ranked.take(10).map { it.first.name to it.second }
    }

    val target = remember(entry) { entry?.let { recommendCommentTarget(it.url) }.orEmpty() }

    LaunchedEffect(target, me, reloadKey) {
        if (target.isEmpty()) {
            commentsLoading = false
            return@LaunchedEffect
        }
        val repo = repository
        if (repo == null) {
            commentsLoading = false
            commentsError = txtOfflineComments
            return@LaunchedEffect
        }
        commentsLoading = true
        val fresh = repo.commentsOf(COMMENT_KIND_RECOMMEND, target, me)
        // `commentsOf` 失败时给的是空表，所以"没人评论"和"没拉到"要看 lastError 才分得开。
        if (repo.lastError != null || repo.lastFailureWasNetwork) {
            commentsError = repo.lastError ?: txtErrComments
        } else {
            comments = fresh
            commentsError = null
        }
        commentsLoading = false
    }

    /**
     * 「更新日志」那一格：切到它、还没读过时，才去问一次这个项目的 release 列表。
     *
     * 为什么不在进页面时就拉：那是白白多花一次 GitHub 额度（详情页本来只在"本机装着这个包"时
     * 才问一次最新版）。`githubReleases` 自带 64 秒缓存，所以来回切 tab 不会重复打。
     */
    LaunchedEffect(tab, entry?.url, entry?.openSource) {
        val loaded = entry ?: return@LaunchedEffect
        if (tab != DetailTab.LOGS || githubProjectUrl(loaded.url) == null || logs != null || logsLoading) return@LaunchedEffect
        // 不是 GitHub 项目（目录里那两条 F-Droid 的包页）：本来就没有 release，别去发一趟注定
        // 失败的请求，也别把"没拉到"写成网络问题。
        if (githubProjectUrl(loaded.url) == null) {
            logs = emptyList()
            return@LaunchedEffect
        }
        val repo = repository
        if (repo == null) {
            logsError = txtOfflineLogs
            return@LaunchedEffect
        }
        logsLoading = true
        logsError = null
        val fresh = repo.githubReleases(loaded.url, platform.supportedAbis())
        logs = fresh
        if (fresh == null) logsError = repo.lastError ?: txtErrLogs
        logsLoading = false
    }

    val send: () -> Unit = send@{
        val body = draft.trim()
        // 名字/头像没设完：发送键已经是灰的，这里再挡一次（键盘回车也会走到这儿）。
        if (!setupGate.ready) {
            sendError = setupGate.refusal
            submitFailed = true
            return@send
        }
        if (body.isEmpty() || sending || target.isEmpty()) return@send
        val repo = repository
        if (repo == null) {
            sendError = txtOfflineSend
            submitFailed = true
            return@send
        }
        scope.launch {
            sending = true
            // 先把回的是哪一条记下来：下面会把 `replyTo` 清掉，清掉之后就取不到了。
            val answered = replyTo
            val id = repo.comment(
                kind = COMMENT_KIND_RECOMMEND,
                target = target,
                body = body,
                author = authorLabel,
                authorId = me,
                replyTo = answered?.id ?: 0L,
                // 机型与系统：评论行前面那一小列。原来在弹窗里写评论时没带上，于是这一格的评论
                // 全都只有名字和时间，问「这台机器上行不行」的时候看不出问的是哪台。
                deviceModel = profile?.displayModel.orEmpty(),
                systemName = profile?.systemLabel().orEmpty(),
            )
            sending = false
            submitFailed = id == null
            sendError = if (id == null) {
                repo.lastError?.let { txtSendFailed.replace("%1\$s", it) } ?: txtSendFailedHint
            } else {
                null
            }
            if (id != null) {
                draft = ""
                replyTo = null
                // 发出去就切回评论那一格：在「更新日志」里打字的人，发完得立刻看见自己那句。
                tab = DetailTab.COMMENTS
                // 星级现在送不上去（后端 `comment_add` 还没有 `p_rating`）：说清楚，别让人以为
                // 自己打的星存下来了。TODO(comment-rating)：接口加参数后把 `rating` 传进上面
                // `repo.comment(...)`，这一句提示一起删掉。
                if (rating > 0) {
                    platform.showMessage(txtTextOnly)
                    rating = 0
                }
                // 回复挂在起始评论下面：把那一条拉开，让人立刻看见自己刚发的那句。
                //
                // 展开的键是 `threadKey(comment, index)`——后端两层结构里回复的 `replyTo` 就是起始
                // 评论的 id，所以先按它找回起始那一条；拿不到（老后端没有 id）才退回被回复的那条。
                // 直接用 `answered.id` 会在"回的是别人的回复"时打开一个不存在的线程。
                answered?.let { reply ->
                    val starter = comments.firstOrNull { it.id == reply.replyTo } ?: reply
                    expandedThreads = expandedThreads + threadKey(starter, 0)
                }
                reloadKey++
            }
        }
    }

    /** 认同 / 不认同：点击先变色，网络回来再用服务端数字校准。 */
    val voted: (Boolean) -> Unit = voted@{ agree ->
        val suggestion = entry?.suggestion
        // 目录条目不在投票里，按钮也不会画出来；这里再挡一次只是为了让类型收窄。
        if (suggestion == null) return@voted
        val vote = onVoteSuggestion
        if (vote == null || voting) return@voted
        val optimistic = suggestion.optimisticVote(agree)
        entry = entry?.copy(suggestion = optimistic)
        val restore = {
            entry = entry?.let { current ->
                val shown = current.suggestion
                if (shown != null && shown.id == optimistic.id &&
                    shown.mine == optimistic.mine &&
                    shown.agrees == optimistic.agrees &&
                    shown.disagrees == optimistic.disagrees
                ) {
                    current.copy(suggestion = suggestion)
                } else {
                    current
                }
            }
        }
        voting = true
        scope.launch {
            try {
                val fresh = vote(suggestion.id, agree)
                if (fresh == null) {
                    restore()
                    platform.showMessage(txtVoteFailed.replace("%1\$s", repository?.lastError ?: txtSendFailedHint))
                } else {
                    entry = entry?.let { current ->
                        val shown = current.suggestion
                        if (shown != null && shown.id == optimistic.id) {
                            current.copy(
                                suggestion = optimistic.copy(
                                    agrees = fresh.agrees,
                                    disagrees = fresh.disagrees,
                                    applied = fresh.applied,
                                    mine = agree,
                                    mineKnown = true,
                                ),
                            )
                        } else {
                            current
                        }
                    }
                }
            } catch (e: CancellationException) {
                restore()
                throw e
            } catch (_: Throwable) {
                restore()
                platform.showMessage(txtVoteFailed.replace("%1\$s", repository?.lastError ?: txtSendFailedHint))
            } finally {
                voting = false
            }
        }
    }

    val like: (PlanComment) -> Unit = { comment ->
        if (comment.id > 0L) {
            val wanted = !comment.liked
            // 先按点击改一次屏幕：网络那一趟回来之前，心是立刻亮的。
            comments = comments.updatedComment(comment.id) {
                it.copy(liked = wanted, likes = (it.likes + if (wanted) 1 else -1).coerceAtLeast(0))
            }
            scope.launch {
                val result = repository?.likeComment(comment.id, me, wanted)
                if (result != null) {
                    comments = comments.updatedComment(comment.id) {
                        it.copy(liked = result.liked, likes = result.likes)
                    }
                }
            }
        }
    }

    /**
     * 点踩：只提醒一次，不写任何状态。
     *
     * TODO(comment-dislike)：后端 `comment_like` 现在只有"点赞 / 取消"一种（`p_liked boolean`）。
     * 要点踩得加 `p_vote in ('up','down')`、`comments_for` 输出 `dislikes` / `disliked`；届时这里
     * 换成与 [like] 一样的乐观更新。在那之前，按了只明说"这一下不计数"，不假装已经写进库里。
     */
    val dislike: (PlanComment) -> Unit = {
        if (!dislikeNoticeShown) {
            dislikeNoticeShown = true
            platform.showMessage(txtDownvoteMissing)
        }
    }

    pendingDelete?.let { comment ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.rd_delete_comment),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.recommend_close)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        repository?.deleteComment(comment.id, me, token)
                        reloadKey++
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = scheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.rd_delete_body, comment.body.take(40)),
                fontSize = 12.sp,
            )
        }
    }

    // 「关注」：顶栏右上角、两个分享图标的左边那一颗星。逻辑只这一份，点一下切换关注 / 已关注。
    val toggleFollow: () -> Unit = toggle@{
        val current = entry ?: return@toggle
        val next = if (current.url in followedApps) followedApps - current.url else followedApps + current.url
        followedApps = next
        ScreenCache.put(followCacheKey, FollowedApps(next))
    }

    Scaffold(
        topBar = {
            val browserUrl = entry?.url.orEmpty()
            var browserMenuOpen by remember(browserUrl) { mutableStateOf(false) }
            val acceleratedBrowserUrl = remember(browserUrl) { githubProxyUrl(browserUrl) }
            ScreenTopBar(
                title = entry?.name.orEmpty().ifBlank { stringResource(Res.string.recommend_detail_title) },
                onNavigateBack = onNavigateBack,
                actions = {
                    // 关注：右上角、分享 / 打开浏览器两个图标的左边（用户要求）。带底色的文字小按钮
                    // （「关注」/「已关注」）——不是一颗星星，也不是只有点击时才看得出是按钮。
                    val current = entry
                    if (current != null) {
                        val followed = current.url in followedApps
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (followed) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            modifier = Modifier.align(Alignment.CenterVertically),
                        ) {
                            Text(
                                text = stringResource(
                                    if (followed) Res.string.share_following else Res.string.share_follow,
                                ),
                                fontSize = 13.sp,
                                fontWeight = if (followed) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (followed) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier
                                    .clickable(role = Role.Button, onClick = toggleFollow)
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                    // 分享：发给私聊 / 群，或者把链接复制走。后端接上了、条目也读到了才画。
                    if (social != null && entry != null) {
                        IconButton(onClick = { sharing = true }) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(Res.string.rd_share),
                            )
                        }
                    }
                    // 「在浏览器打开」搬到顶栏右上角（用户要求）：它是这一页的次要出口，不该压在评论区
                    // 上面；闭源条目（Via 那种）更是**只有**这一个出口，正文里不再摆按钮。
                    if (browserUrl.isNotBlank()) {
                        Box {
                            IconButton(onClick = { browserMenuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Default.OpenInNew,
                                    contentDescription = stringResource(Res.string.recommend_open_browser),
                                )
                            }
                            GlassDropdownMenu(
                                expanded = browserMenuOpen,
                                onDismissRequest = { browserMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.rd_open_original)) },
                                    onClick = {
                                        browserMenuOpen = false
                                        platform.openUrl(browserUrl)
                                    },
                                )
                                if (acceleratedBrowserUrl != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(stringResource(Res.string.rd_open_accelerated))
                                                Text(
                                                    stringResource(Res.string.rd_open_accelerated_hint),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        onClick = {
                                            browserMenuOpen = false
                                            platform.openUrl(acceleratedBrowserUrl)
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            // 条目还没到（或已经没了）就没有可评论的对象：这时不画输入栏，免得发到空 target 上。
            if (target.isNotEmpty()) {
                CommentComposer(
                    draft = draft,
                    onDraftChange = { changed ->
                        draft = changed
                        if (submitFailed) submitFailed = false
                    },
                    onSend = send,
                    replyToName = replyTo?.author.orEmpty(),
                    onCancelReply = { replyTo = null },
                    sending = sending,
                    failed = submitFailed,
                    sendLabel = stringResource(Res.string.plan_comment_send),
                    failLabel = sendError ?: txtSendFailedHint,
                    pickerOpen = pickerOpen,
                    onPickerOpenChange = { pickerOpen = it },
                    gateHint = setupGate.prompt,
                    // 不再画输入栏上面那一行星级：参考图的输入栏就是一句话 + 发送键，
                    // 而且后端 `comment_add` 还没有 `p_rating`，这颗星本来就送不上去。
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 点页面空白：收表情面板 + 清焦点 + 收输入法，与方案详情页同一套。
                .dismissInputOnTap { pickerOpen = false },
        ) {
            val loaded = entry
            when {
                loading -> CenteredNote(stringResource(Res.string.recommend_detail_loading))

                loaded == null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 失败说原因，成功但没有这一条说"没了"：两句话不一样，人才能决定是刷新还是算了。
                    Text(
                        text = loadError ?: stringResource(Res.string.recommend_detail_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onNavigateBack) {
                        Text(stringResource(Res.string.recommend_detail_back))
                    }
                }

                else -> {
                    // 目录、社区和旧详情链接共用同一项目的任务，避免并发写入同一安装包。
                    val projectKey = recommendProjectKey(loaded.url)
                    val apk = remember(projectKey) { RecommendApkTasks.get(projectKey) }
                    // 本机装没装、装的是哪个版本、有没有新版：进页面读一次（有装过记录才会去问一次
                    // GitHub）。挂在这一层而不是那块 UI 里：那块是 `LazyColumn` 的第 0 项，往下滚到
                    // 评论就离开组合了，`LaunchedEffect` 会跟着取消、滚回来又重新跑一遍。
                    //
                    // 键里带上 `packageName`：它决定"查本机哪个包"，换了就是另一件事。不把整个
                    // `loaded` 当键是刻意的——投票会 `copy` 出一个新 entry，那时 URL 和包名都没变，
                    // 拿对象当键会让这一趟重新跑、白花一次 GitHub 额度。
                    LaunchedEffect(loaded.url, loaded.name, loaded.packageName) {
                        apk.refresh(platform, repository, loaded, resolvePackageByName)
                    }
                    // 打开详情时后台抓一份完整 README（目录里那份最多 20000 字、链接还是相对路径）。
                    // 抓不到就继续用目录里存的；社区条目在列表那一步已经抓过完整版，这里不重复抓。
                    LaunchedEffect(loaded.url, repository) {
                        apk.readmeRequest += 1
                        val token = apk.readmeRequest
                        apk.readmeMarkdown = null
                        apk.readmePath = ""
                        apk.readmeHistory = emptyList()
                        apk.readmeError = null
                        apk.readmeLoading = false
                        val repo = repository ?: return@LaunchedEffect
                        if (githubProjectUrl(loaded.url) == null) return@LaunchedEffect
                        if (source != RECOMMEND_SOURCE_APP && loaded.readmeMarkdown.isNotBlank()) return@LaunchedEffect
                        apk.readmeLoading = true
                        val raw = repo.githubReadme(loaded.url)
                        if (apk.readmeRequest != token) return@LaunchedEffect
                        apk.readmeLoading = false
                        if (!raw.isNullOrBlank()) {
                            apk.readmeMarkdown = normalizeReadmeMarkdown(raw, loaded.url)
                            apk.readmePath = "README.md"
                        }
                    }
                    // 「历史版本」那一格要的几句失败文案：点开时由 [launchVersionPick] 用；回调里调不了
                    // `stringResource`，所以先在组合里取好。
                    val noneLabel = stringResource(Res.string.recommend_apk_none)
                    val noVersionsLabel = stringResource(Res.string.recommend_apk_no_versions)
                    val offlineLabel = stringResource(Res.string.rd_apk_offline)
                    val readmeLoadFailedLabel = stringResource(Res.string.rd_readme_failed)

                    // 「下载流程」：版本列表（在 tab 行下面）与下载卡（在上边）共用这一套，不各写一遍。
                    // 镜像、下载 / 安装、确认下载都放在这里，两块 UI 只接回调——所以版本列表能放在
                    // tab 行下面，而下载卡留在顶部，两者共用同一份状态与协程域（[ApkSlot]）。
                    val busy =
                        apk.flow is ApkFlow.Looking ||
                            apk.flow is ApkFlow.Downloading ||
                            apk.flow is ApkFlow.Installing
                    /**
                     * `owner/repo`：国内镜像清单按它索引（见 [AppMirror]）。
                     *
                     * 认不出就是空串——那时整块镜像提示不画，下载仍走 GitHub。
                     */
                    val mirrorRepo = remember(loaded.url) {
                        val owner = githubOwnerOf(loaded.url)
                        val repo = githubRepoOf(loaded.url)
                        if (owner.isEmpty() || repo.isEmpty()) "" else "$owner/$repo"
                    }
                    /** 这一条应用的国内镜像；null = 清单里没有，或者还没读到。 */
                    var mirror by remember(mirrorRepo) { mutableStateOf<MirrorApp?>(null) }
                    LaunchedEffect(mirrorRepo) {
                        if (mirrorRepo.isEmpty()) return@LaunchedEffect
                        // 5 分钟缓存：翻回去再进来不会又拉一遍清单。
                        AppMirror.load()
                        mirror = AppMirror.find(mirrorRepo)
                    }
                    /** 镜像必须指向同一 APK 资产；同 tag 的不同架构文件不能参与换源。 */
                    fun downloadUrlsFor(tag: String, githubUrl: String): List<String> {
                        val matchingMirror = mirror?.takeIf { hit ->
                            hit.tag == tag && hit.url.isNotBlank() &&
                                hit.source.substringBefore('?') == githubUrl.substringBefore('?')
                        }
                        return githubApkDownloadUrls(
                            githubUrl, matchingMirror?.url, platform.isDownloadProxyActive(),
                        )
                    }
                    /** 下载 / 安装的文案：协程 / suspend 函数里读不了 `stringResource`，先在组合里取好。 */
                    val stageLabels = mapOf(
                        InstallStage.PREPARING to stringResource(Res.string.recommend_apk_stage_preparing),
                        InstallStage.STAGING to stringResource(Res.string.recommend_apk_stage_staging),
                        InstallStage.INSTALLING to stringResource(Res.string.recommend_apk_stage_installing),
                        InstallStage.ROOT to stringResource(Res.string.recommend_apk_stage_root),
                        // 分块推送到 /data/local/tmp 那一段：它是唯一带真实百分比的一步，不能落到 `stage.name`
                        // 去显示成英文 "PUSHING · 37%"。
                        InstallStage.PUSHING to stringResource(Res.string.recommend_apk_stage_pushing),
                    )
                    /** 下载失败是枚举，句子和关于页共用同一批（`about_download_failed_*`），这里不另造一套说法。 */
                    val downloadFailures = mapOf(
                        UpdateDownloadFailure.NETWORK to stringResource(Res.string.about_download_failed_network),
                        UpdateDownloadFailure.TIMEOUT to stringResource(Res.string.about_download_failed_timeout),
                        UpdateDownloadFailure.STORAGE to stringResource(Res.string.about_download_failed_storage),
                        UpdateDownloadFailure.UNSUPPORTED to stringResource(Res.string.about_download_failed_unsupported),
                        UpdateDownloadFailure.UNKNOWN to stringResource(Res.string.about_download_failed),
                    )
                    val otherDownloadLabel = stringResource(Res.string.about_download_failed)
                    val missingApkLabel = stringResource(Res.string.about_install_apk_missing)
                    /** 「打开」没打开时那一句：先在这里读出来，回调（不在组合里）调不了 `stringResource`。 */
                    val openFailedLabel = stringResource(Res.string.recommend_apk_open_failed)
                    val txtInstallUnknown = stringResource(Res.string.rd_install_failed_unknown)
                    val txtInstallIncompatible = stringResource(Res.string.rd_install_incompatible)
                    val txtInstalledNamed = stringResource(Res.string.rd_installed_named)
                    val txtInstallBlockedShort = stringResource(Res.string.rd_install_blocked_short)
                    val txtInstallBlocked = stringResource(Res.string.rd_install_blocked)
                    val txtInstallAbi = stringResource(Res.string.rd_install_abi)
                    val txtHandedOff = stringResource(Res.string.rd_handed_off)
                    val txtApkNoVersion = stringResource(Res.string.rd_apk_no_version)
                    val txtApkNoPackage = stringResource(Res.string.rd_apk_no_package)

                    /**
                     * 真正开始下载并安装**一个**资产：下载进度、测速、装前判定、`installApk`、「打开」全在这一段。
                     *
                     * 为什么拆成函数而不是留在下面那个 `confirm` 里：版本列表里点哪一版、选哪条包，都走同一段；
                     * 复制一遍迟早两边说法不一样。所以"这一份是哪个 tag、哪个资产名、哪个下载地址、哪个架构"
                     * 一律由调用方传进来，这里不再从版本列表上取。
                     *
                     * 要在协程里调（`downloadUpdate` / `installApk` 都是 suspend）；状态写进 [ApkSlot]，调用方
                     * 只负责先把 [ApkFlow] 摆成"正在跑"。
                     *
                     * @param cachedPath 上次已经下载完、还留在更新目录里的那份包（见 [ApkSlot.cachedPath]）：非空就
                     *   **一个字节都不重下**，直接拿它当"下载完的路径"往下走。装前判定、进度、结束态、记住安装、
                     *   「打开」全都和真下载那条路共用同一段代码——缓存只是把"拿到路径"这一步换掉，不是另一条流程。
                     */
                    suspend fun downloadAndInstall(
                        tag: String,
                        assetName: String,
                        githubUrl: String,
                        downloadUrls: List<String>,
                        abi: String,
                        cachedPath: String? = null,
                        countNetworkDownload: Boolean = false,
                    ) {
                        // 选中的这一份是给哪个架构的：下载区那行小字照它说，换了资产就跟着换（空串 = 认不出，不画）。
                        apk.foundAbi = abi
                        // 文件名走 [apkFileName]：缓存命中判定用的也是它，两处必须是同一个名字（见那个函数的注释）。
                        // 这里**故意用 GitHub 原址**算名字（不是排在最前的镜像地址）：缓存查询一直按原址算，
                        // 两边必须是同一个输入，否则同一个包会落成两个文件名、缓存永远命中不了。
                        val fileName = apkFileName(tag, assetName, githubUrl)
                        // 取消下载时按这个名字清临时文件（见 [cancelDownload]）。
                        apk.fileName = fileName
                        val path: String = if (cachedPath != null) {
                            // 已经下好了：跳过整段下载，直接把它当成"下载完成返回的那个路径"。
                            cachedPath
                        } else {
                            val routes = when (val plan = prepareApkRoutes(platform.supportsApkDownload, downloadUrls)) {
                                ApkRoutePlan.Unsupported -> {
                                    apk.flow = ApkFlow.Failed(downloadFailures[UpdateDownloadFailure.UNSUPPORTED] ?: otherDownloadLabel)
                                    return
                                }
                                is ApkRoutePlan.Ready -> ApkRouteQueue(plan.urls, manualOrder = downloadUrls)
                            }
                            var landed: String? = null
                            var lastFailure: UpdateDownloadFailure? = null
                            while (true) {
                                val route = routes.next() ?: break
                                val url = route.url
                                val source = url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')
                                val progress = MutableStateFlow(0L to 0L)
                                val switch = if (downloadUrls.size > 1) CompletableDeferred<ApkRouteSwitch>() else null
                                val next: (() -> Unit)? = switch?.let { signal ->
                                    {
                                        signal.complete(ApkRouteSwitch.MANUAL)
                                        Unit
                                    }
                                }
                                LogUtils.i(LogUtils.ROUTE_TAG, "推荐下载：$source")
                                apk.flow = ApkFlow.Downloading(null, 0L, 0L, source = source, switchRoute = next)
                                // 每条源独立用指数平均平滑显示速度。
                                var lastAt = 0L
                                var lastBytes = -1L
                                var speed = 0.0
                                val result = runApkRoute(switch, progress, autoSwitch = route.autoSwitch) {
                                    val transfer = kotlin.coroutines.coroutineContext[Job]
                                    platform.downloadApk(
                                        url = url,
                                        fileName = fileName,
                                        // 临时文件按源使用固定后缀，不受竞速排序影响；正式缓存名保持不变。
                                        partSuffix = apkRoutePartSuffix(url),
                                        onProgress = progressCallback@{ received, total ->
                                            if (transfer?.isActive == false) return@progressCallback
                                            progress.value = received to total
                                            val now = currentTimeMillis()
                                            if (lastBytes < 0L) {
                                                lastAt = now
                                                lastBytes = received
                                            } else if (now - lastAt >= SPEED_SAMPLE_MS) {
                                                val delta = received - lastBytes
                                                if (delta >= 0L) {
                                                    val instant = delta * 1000.0 / (now - lastAt)
                                                    speed = if (speed <= 0.0) instant else speed * (1 - SPEED_ALPHA) + instant * SPEED_ALPHA
                                                }
                                                lastAt = now
                                                lastBytes = received
                                            }
                                            apk.flow = ApkFlow.Downloading(
                                                percent = if (total > 0) ((received * 100) / total).toInt().coerceIn(0, 100) else null,
                                                received = received,
                                                total = total,
                                                speedBytesPerSecond = speed,
                                                source = source,
                                                switchRoute = next,
                                            )
                                        },
                                    )
                                }
                                val download = when (result) {
                                    is ApkRouteResult.Finished -> result.download
                                    is ApkRouteResult.Switched -> {
                                        routes.switched(route, result.cause)
                                        lastFailure = UpdateDownloadFailure.TIMEOUT
                                        continue
                                    }
                                }
                                when (download) {
                                    is UpdateDownload.Done -> {
                                        landed = download.path
                                        if (countNetworkDownload) {
                                            RecommendApkTasks.scope.launch {
                                                repository?.recordRecommendAppDownload(loaded.url, generateUuid())
                                            }
                                        }
                                        break
                                    }
                                    is UpdateDownload.Failed -> {
                                        lastFailure = download.failure
                                        if (download.failure == UpdateDownloadFailure.STORAGE ||
                                            download.failure == UpdateDownloadFailure.UNSUPPORTED
                                        ) break
                                    }
                                }
                            }
                            val done = landed
                            if (done == null) {
                                apk.flow = ApkFlow.Failed(
                                    downloadFailures[lastFailure ?: UpdateDownloadFailure.UNKNOWN]
                                        ?: otherDownloadLabel,
                                )
                                return
                            }
                            done
                        }
                        // 装之前先读包信息：装成功之后平台层会把包删掉（下载 `Done`、还没调 `installApk` 就是
                        // 最后能读它的时刻）。读不出来就是 null，绝不编版本号——那会让下一次的"是不是同一版"
                        // 判断踩在一个假数字上。
                        val info = platform.apkFileInfo(path)
                        // 装上之前比一次本机：新装 / 更新 / 重装 / 降级。位置就是这里——**必须在
                        // `installApk` 之前**，因为那一步成功会把包删掉，再读 `apkFileInfo` 只剩 null。
                        // 算完的结果存进 [ApkSlot.plan]，所以装完 / 装失败时按钮下面那一行还在。
                        val before = info?.packageName?.takeIf { it.isNotEmpty() }
                            ?.let { platform.installedApp(it) }
                        apk.plan = planOf(info, before)
                        val attempt = platform.installApk(path) { stage, percent ->
                            // `percent` 是这一步内部的进度：只有 PUSHING 有真实百分比，其余是 INSTALL_PROGRESS_UNKNOWN。
                            val inner = percent.takeIf { it != INSTALL_PROGRESS_UNKNOWN }
                            apk.flow = ApkFlow.Installing(
                                stageLabel = stageLabels[stage] ?: stage.name,
                                percent = inner,
                                overall = overallProgress(stage, inner),
                            )
                        }
                        if (attempt.apkMissing) {
                            apk.cachedPath = null
                            apk.flow = ApkFlow.Failed(missingApkLabel)
                            platform.showMessage(missingApkLabel)
                            telemetry?.recordUpdate(
                                stage = UpdateReport.STAGE_INSTALL,
                                outcome = UpdateReport.OUTCOME_FAILED,
                                version = tag,
                                code = "FOREIGN_APK",
                                reason = missingApkLabel,
                                detail = "APK_MISSING",
                            )
                            return
                        }
                        if (attempt.cancelledByUser) {
                            // 用户已在系统对话框选择取消，保留缓存，不再拉起另一个安装器。
                            apk.flow = ApkFlow.Idle
                            telemetry?.recordUpdate(
                                stage = UpdateReport.STAGE_INSTALL,
                                outcome = UpdateReport.OUTCOME_CANCELLED,
                                version = tag,
                                code = "FOREIGN_APK",
                                detail = attempt.failure.orEmpty(),
                            )
                            return
                        }
                        if (attempt.handedOff) {
                            // 平台层已经把包交给本机安装器（InstallerX 这类）：安装在那边的界面上
                            // 完成，这里既不报错也不显示"已安装"。包留在更新目录里由它读，所以也
                            // 不清 `cachedPath`——回来再点一次仍能直接重装。
                            apk.flow = ApkFlow.HandedOff(attempt.failure.orEmpty())
                            return
                        }
                        if (attempt.succeeded) {
                            // 平台层装完就把包删了：那个"上次已经下好"的路径这一刻起是空地址，留着会让下一次
                            // 直接拿一个不存在的文件去装。失败时不清——包还在，重试该命中缓存（真下载那条路也一样）。
                            apk.cachedPath = null
                            // 包名一起带进结束态：装完之后那个「打开」按钮就要它（见 [ApkFlow.Done]）。
                            apk.flow = ApkFlow.Done(tag, info?.packageName.orEmpty())
                            val last = RememberedApk(
                                packageName = info?.packageName.orEmpty(),
                                versionName = info?.versionName.orEmpty(),
                                tag = tag,
                            )
                            platform.rememberApkInstall(loaded.url, last)
                            // 本机状态那两行当场换掉：不用重进页面也知道"本机已装 X"。
                            apk.remembered = last
                            apk.installed = last.packageName.takeIf { it.isNotEmpty() }?.let { platform.installedApp(it) }
                            platform.showMessage(txtInstalledNamed.replace("%1\$s", loaded.name))
                        } else {
                            val reason = attempt.failure.orEmpty()
                            val hint = installHintOf(reason, txtInstallBlockedShort, txtInstallAbi)
                            // 页面里的状态文字跟着这一块走，人一滚到评论区就看不见了：能照着做的下一步也弹一次。
                            hint?.let { platform.showMessage(it) }
                            // 特权通道都装不上：把包交给系统安装器兜底，用户自己确认安装，至少留下一条能
                            // 走完的路，而不是让人对着红字反复重试（保底系统安装器）。
                            val handedOver = platform.requestInstall(path)
                            val pageText = installFailureText(reason, txtInstallUnknown, txtInstallIncompatible, txtInstallBlocked)
                            apk.flow = ApkFlow.Failed(pageText + if (handedOver) txtHandedOff else "")
                            // 一次安装只报一次；每条通道的原文按尝试顺序留在同一份 detail 里。
                            telemetry?.recordUpdate(
                                stage = UpdateReport.STAGE_INSTALL,
                                outcome = UpdateReport.OUTCOME_FAILED,
                                version = tag,
                                code = "FOREIGN_APK",
                                reason = pageText,
                                detail = reason,
                            )
                        }
                    }

                    /**
                     * 「下载」按钮那一下：不弹版本列表，直接拿最新稳定版、自动挑本机适配的包，下完就装。
                     *
                     * 这是"点一下就装"的主路径——小白不知道什么是版本、什么是架构，也不该知道，他们只想要
                     * 这个应用的最新版。想挑旧版 / 换架构的人才去点下面那一格「历史版本」（走 [launchVersionPick]）。
                     *
                     * 数据走 [PlanRepository.githubApk]（`/releases/latest`，只回最新正式版），不是 [githubReleases]
                     * 那份 20 条的列表：一次只挑一个包，额度也省一半。
                     */
                    val quickDownload: (ApkChannel) -> Unit = quick@{ channel ->
                        if (busy || apk.job?.isCompleted == false) return@quick
                        val repo = repository
                        if (repo == null) {
                            apk.flow = ApkFlow.Failed(offlineLabel)
                            return@quick
                        }
                        // 上一轮留下的说法 / 判定 / 缓存说的都是别的版本：这一轮从干净的开始。
                        apk.sameVersionNotice = null
                        apk.foundAbi = ""
                        apk.plan = null
                        apk.cachedPath = null
                        apk.showAllAssets = false
                        apk.flow = ApkFlow.Looking
                        apk.launchTask(platform, otherDownloadLabel) {
                            val found = repo.githubApk(loaded.url, channel, platform.supportedAbis())
                            if (found == null) {
                                apk.flow = ApkFlow.Failed(repo.lastError ?: noneLabel)
                                return@launchTask
                            }
                            // 挑中的那个就是本机优先的第一条（见 [GithubApk.assets]）：架构 / 大小 / 地址都齐了。
                            apk.foundAbi = found.abi
                            // 只有稳定版那一格代表"最新正式版"：开发版下回来的是预发布，不该拿去改写
                            // 「本机是不是最新」的基准，否则装完开发版会显示"已是最新"。
                            if (channel == ApkChannel.STABLE) {
                                apk.latest = found.tag
                                apk.latestPublished = found.publishedAt
                            }
                            // 上次下过同名包就直接装，不重下 30 MB。
                            val cached = platform.cachedApkPath(apkFileName(found.tag, found.assetName, found.downloadUrl))
                            apk.cachedPath = cached
                            apk.flow = if (cached != null) {
                                ApkFlow.Installing(
                                    stageLabel = stageLabels[InstallStage.PREPARING] ?: InstallStage.PREPARING.name,
                                    percent = null,
                                    overall = overallProgress(InstallStage.PREPARING, null),
                                )
                            } else {
                                ApkFlow.Downloading(
                                    percent = null,
                                    received = 0L,
                                    total = found.size,
                                    speedBytesPerSecond = 0.0,
                                )
                            }
                            downloadAndInstall(
                                tag = found.tag,
                                assetName = found.assetName,
                                githubUrl = found.downloadUrl,
                                downloadUrls = downloadUrlsFor(found.tag, found.downloadUrl),
                                abi = found.abi,
                                cachedPath = cached,
                                countNetworkDownload = true,
                            )
                        }
                    }

                    /**
                     * 版本列表摊开着时，确认按钮按下的就是这个：把"选中的版本 + 选中的资产"交给 [downloadAndInstall]。
                     *
                     * 选中项读不出来（列表变了 / 下标越界）就照实说一句失败，不静默什么都不做——按了没反应比
                     * 报一句错更糟。
                     *
                     * 本机已经是所选版本时**先不下**：只在按钮下面摆一句"再点一次是重装"（[ApkSlot.sameVersionNotice]），
                     * 判据是 [sameVersionAs]；第二次点击跳过这一步真的装（`reinstalling`），不会被这个分支拦住第二遍。
                     */
                    LaunchedEffect(autoDownload, loaded.url, quickDownload, autoDownloadStarted) {
                        if (autoDownload && !autoDownloadStarted && githubProjectUrl(loaded.url) != null) {
                            autoDownloadStarted = true
                            quickDownload(ApkChannel.STABLE)
                        }
                    }

                    val confirm: () -> Unit = confirm@{
                        val picked = apk.flow as? ApkFlow.VersionPick ?: return@confirm
                        if (busy || apk.job?.isCompleted == false) return@confirm
                        val release = picked.release
                        if (release == null) {
                            apk.flow = ApkFlow.Failed(txtApkNoVersion)
                            return@confirm
                        }
                        val asset = release.assets.getOrNull(picked.selectedAsset)
                        if (asset == null) {
                            apk.flow = ApkFlow.Failed(txtApkNoPackage)
                            return@confirm
                        }
                        // 上一次点击只留了一句"本机已经是这个版本"：这一轮跳过比对，真的装。重装是允许的，
                        // 提示只需要让人知道"这次多下 30 MB 是为了重装"。
                        val reinstalling = apk.sameVersionNotice != null
                        apk.sameVersionNotice = null
                        // 上一轮那行"这次是更新 X → Y"说的是另一份包：这一轮从空的开始，等读到包信息再算。
                        apk.plan = null
                        val local = apk.installed
                        if (!reinstalling && local != null && sameVersionAs(local.versionName, release.tag)) {
                            apk.sameVersionNotice = local.versionName
                            return@confirm
                        }
                        // 上次已经下完的那一份：这一轮一个字节都不下（见 [downloadAndInstall] 的 `cachedPath`）。
                        // 缓存本来就是按"选中的版本 + 选中的资产"算的，这里再用**同一个** [apkFileName] 核对一次
                        // 路径尾名：万一以后有哪条分支漏了重置 `cachedPath`，这个比对会把"拿上一份包装上去"挡掉，
                        // 而不是安静地装错版本。
                        val expectedName = apkFileName(release.tag, asset.name, asset.downloadUrl)
                        val cached = apk.cachedPath?.takeIf { path ->
                            path.substringAfterLast('/').substringAfterLast('\\') == expectedName
                        }
                        // 选中的这一条是给哪个架构的：下载区那行小字照它说（换版本 / 换资产都会跟着换）。
                        apk.foundAbi = asset.abi
                        // 先把状态摆成"正在跑"：按钮和版本列表在这一帧就灰掉，不必等第一次进度回调才动。
                        // 命中缓存时没有下载那一段，不能写"0 / 0 B"——直接摆成安装的第一阶段（准备）。
                        apk.flow = if (cached != null) {
                            ApkFlow.Installing(
                                stageLabel = stageLabels[InstallStage.PREPARING] ?: InstallStage.PREPARING.name,
                                percent = null,
                                overall = overallProgress(InstallStage.PREPARING, null),
                            )
                        } else {
                            ApkFlow.Downloading(
                                percent = null,
                                received = 0L,
                                total = asset.size,
                                speedBytesPerSecond = 0.0,
                            )
                        }
                        // 下载源就是这一条资产：tag 用所选版本的，文件名 / 地址 / 架构用资产自己的。
                        apk.launchTask(platform, otherDownloadLabel) {
                            downloadAndInstall(
                                tag = release.tag,
                                assetName = asset.name,
                                githubUrl = asset.downloadUrl,
                                downloadUrls = downloadUrlsFor(release.tag, asset.downloadUrl),
                                abi = asset.abi,
                                cachedPath = cached,
                                countNetworkDownload = true,
                            )
                        }
                    }

                    // 评论两步：分线程 → 排序。线程里的回复永远是时间正序（一段对话从上往下读）。
                    // 不再做"好评 / 差评 / 问题反馈"筛选：后端没有评分与分类字段，筛了也是假的。
                    /**
                     * 「取消下载」：停掉当前这一轮下载协程，并把这份包已经下到一半的临时文件
                     * （`.part` / 分段 `.seg*`，含按源命名的 `s$index` 那几份）删掉；已经下完落地
                     * 的正式 APK 与缓存不动。
                     */
                    val cancelDownload: () -> Unit = cancel@{
                        if (apk.flow !is ApkFlow.Downloading) return@cancel
                        val job = apk.job ?: return@cancel
                        if (job.isCancelled) return@cancel
                        job.cancel()
                        platform.showMessage("已取消下载")
                    }

                    val allThreads = remember(comments) { comments.threads() }
                    val threads = remember(allThreads, sort, focusCommentId) {
                        allThreads.sortedFor(sort).withAnchorFirst(focusCommentId)
                    }
                    // 「从评论列表点进来」的落点：滚到锚点那一行并闪两下。
                    val listState = rememberLazyListState()
                    /**
                     * 换过一次 tab 没有：第一次进页面不该被拉到底下那一行（那时人还没看上面那块）。
                     */
                    var tabTouched by remember(source, key) { mutableStateOf(false) }
                    LaunchedEffect(tab) {
                        // 换 tab 就把列表拉回 tab 那一行：上一格滚到很下面时，换过去不该停在一片
                        // 空白里。item 0 是 hero、item 1 就是 tab 行。
                        if (tabTouched) listState.animateScrollToItem(1)
                    }
                    val anchorFlash = rememberCommentAnchorHighlight(
                        listState = listState,
                        threads = threads,
                        anchorId = focusCommentId,
                        expanded = expandedThreads,
                        onExpand = { threadId -> expandedThreads = expandedThreads + threadId },
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "hero") {
                            RecommendHero(
                                entry = loaded,
                                accent = remember(loaded.accent, key) { accentOf(loaded.accent, key) },
                                // 「从 GitHub 直接装」那一段要的同一份平台与后端：取 release、下载、安装都在这两个上。
                                platform = platform,
                                repository = repository,
                                apk = apk,
                                telemetry = telemetry,
                                // 投票只对社区条目、且只有接上了后端调用时才是可点的；
                                // 目录条目本来就不投票，那一块整个不画（见 [RecommendHero]）。
                                canVote = me.isNotEmpty() && onVoteSuggestion != null,
                                voting = voting,
                                onVote = voted,
                                rank = categoryRank,
                                onShowRanking = { showRanking = true },
                            )
                            // 下载区：版本横幅 + 稳定版 / 开发版通道选择。版本列表**不在这里**——
                            // 它在下面 tab 行那格「历史版本」里，和更新日志 / 评论 / 应用信息同一层。
                            if (githubProjectUrl(loaded.url) != null) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                                RecommendApkBox(
                                    entry = loaded,
                                    platform = platform,
                                    repository = repository,
                                    apk = apk,
                                    pageScope = scope,
                                    quickDownload = quickDownload,
                                    onCancelDownload = cancelDownload,
                                    mirror = mirror,
                                    openFailedLabel = openFailedLabel,
                                )
                            }
                        }

                        // 下载区下面那几格：历史版本 / 更新日志 / 评论 / 项目介绍 / 应用信息。同一页内切换，不跳路由，
                        // 也不重建上面那块下载 / 版本的状态（它们都在页面这一层，见 [ApkSlot]）。
                        item(key = "tabs") {
                            DetailTabRow(
                                // 高亮只跟 `tab` 走，和下面 `when (tab)` 的内容同源；以前用
                                // `apk.flow is VersionPick` 判，切到别的 tab 时 flow 没收起，
                                // 下划线会停在「历史版本」上——点哪个都不对位。
                                selected = tab,
                                available = buildList {
                                    if (githubProjectUrl(loaded.url) != null) add(DetailTab.VERSIONS)
                                    // 闭源条目没有可下载的版本列表：那一格不画，免得点了弹一句「没有版本」。
                                    add(DetailTab.LOGS)
                                    add(DetailTab.COMMENTS)
                                    // 有 README 摘要或仓库元信息（语言 / Star / 主页 / 标签 / 最近更新）才画这一格。
                                    if (loaded.readmeMarkdown.isNotBlank() ||
                                        githubProjectUrl(loaded.url) != null ||
                                        loaded.homepage.isNotBlank() || loaded.language.isNotBlank() ||
                                        loaded.stars != null || loaded.repoUpdatedAt.isNotBlank() ||
                                        loaded.topics.isNotEmpty()
                                    ) {
                                        add(DetailTab.README)
                                    }
                                    add(DetailTab.INFO)
                                },
                                onSelect = { pickedTab ->
                                    if (pickedTab == DetailTab.VERSIONS) {
                                        tabTouched = true
                                        if (apk.flow is ApkFlow.VersionPick) {
                                            // 再点一次：收起版本列表，回评论那一格。
                                            apk.flow = ApkFlow.Idle
                                            tab = DetailTab.COMMENTS
                                        } else {
                                            tab = DetailTab.VERSIONS
                                            launchVersionPick(
                                                apk = apk,
                                                repository = repository,
                                                entry = loaded,
                                                platform = platform,
                                                noneLabel = noneLabel,
                                                noVersionsLabel = noVersionsLabel,
                                                offlineLabel = offlineLabel,
                                            )
                                        }
                                    } else {
                                        tabTouched = true
                                        // 离开「历史版本」时把版本流程收起（含还在查的 Looking）：
                                        // 否则回来时点这一格会被当成"再点一次收起"，直接跳去评论。
                                        if (apk.flow is ApkFlow.VersionPick ||
                                            (apk.flow is ApkFlow.Looking && apk.job?.isCompleted != false)
                                        ) {
                                            apk.flow = ApkFlow.Idle
                                        }
                                        tab = pickedTab
                                    }
                                },
                            )
                        }

                        // 「历史版本」的内容：版本列表 → 安装包选择 → 确认下载。
                        // 和更新日志 / 评论 / 应用信息一样，画在 tab 行**下面**，不在下载卡那边。
                        if (tab == DetailTab.VERSIONS) {
                            item(key = "versions") {
                                RecommendVersionsBox(
                                    entry = loaded,
                                    platform = platform,
                                    apk = apk,
                                    onConfirm = confirm,
                                    onClose = {
                                        // 收起版本列表：flow 归位，tab 回评论那一格。
                                        if (apk.flow is ApkFlow.VersionPick) apk.flow = ApkFlow.Idle
                                        tabTouched = true
                                        tab = DetailTab.COMMENTS
                                    },
                                )
                            }
                        }

                        if (tab == DetailTab.COMMENTS) {
                            // 评论头：左边「全部评论 (N)」，右边一个「最新回复 ▾」下拉。
                            // 照参考图：不再摆一排排序 / 筛选 chips，那两排把评论区往下推了半屏。
                            item(key = "comment-head") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        // 条数是**全部已读到的行**（含回复）：回复也是一条评论，
                                        // 只数起始评论会让人以为"怎么才三条"。括号写法与卡片那版一致。
                                        text = stringResource(Res.string.rd_all_comments, comments.size),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.primary,
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    if (commentsLoading) {
                                        Text(
                                            text = stringResource(Res.string.rd_loading),
                                            fontSize = 11.sp,
                                            color = scheme.onSurfaceVariant,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Box {
                                        TextButton(
                                            onClick = { sortMenuOpen = true },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        ) {
                                            Text(
                                                text = stringResource(sort.labelRes),
                                                fontSize = 12.sp,
                                                color = scheme.onSurfaceVariant,
                                            )
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text("▾", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                                        }
                                        GlassDropdownMenu(
                                            expanded = sortMenuOpen,
                                            onDismissRequest = { sortMenuOpen = false },
                                        ) {
                                            RecommendCommentSort.entries.forEach { option ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(option.labelRes),
                                                            fontSize = 13.sp,
                                                        )
                                                    },
                                                    onClick = {
                                                        sort = option
                                                        sortMenuOpen = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (!commentsLoading && threads.isEmpty()) {
                                item(key = "comment-empty") {
                                    Column {
                                        Text(
                                            text = if (comments.isEmpty()) {
                                                stringResource(Res.string.recommend_comment_empty)
                                            } else {
                                                stringResource(Res.string.rd_no_comments)
                                            },
                                            fontSize = 11.sp,
                                            color = scheme.onSurfaceVariant,
                                        )
                                        // "还没有评论"和"这一趟没拉到"不是一件事：后者要说出后端那句话。
                                        commentsError?.let { reason ->
                                            Text(
                                                text = stringResource(Res.string.rd_comments_backend, reason),
                                                fontSize = 10.sp,
                                                color = scheme.error,
                                                modifier = Modifier.padding(top = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            commentThreads(
                                threads = threads,
                                me = me,
                                // 提交人自己的那几条回复带红色的徽章：与方案详情页同一套判据
                                // （先认身份号，老评论没有号时退回名字）。推荐条目上那枚章写「官方」——
                                // 这一页的"作者"就是项目的开发者，用户要的就是这个身份一眼可辨。
                                //
                                // TODO(comment-official)：目录条目（Clash Meta 这种）没有提交人的身份号，
                                // 这一栏只能是空串，于是"官方"章目前只出现在社区条目下。要让它对所有条目
                                // 生效，得由后端把条目的开发者身份（`suggested_apps.author_id` 或推荐目录里
                                // 的一列）一起下发；按 GitHub 用户名对名字不算数，重名就能冒充。
                                authorId = loaded.suggestion?.authorId.orEmpty(),
                                authorName = loaded.suggestion?.author.orEmpty(),
                                authorTagLabel = officialTag,
                                // 每条评论一张圆角卡片 + 右上角一个看得见的「…」：这一页的样式，
                                // 方案 / 应用 / 机场三页仍是原来那种平铺（默认值没动）。
                                carded = true,
                                moreMenu = true,
                                onDislike = dislike,
                                onReply = { comment ->
                                    replyTo = comment
                                    submitFailed = false
                                },
                                onDelete = { comment -> pendingDelete = comment },
                                expanded = expandedThreads,
                                shownReplies = shownReplies,
                                onShowMoreReplies = { threadId ->
                                    shownReplies = shownReplies + (
                                        threadId to (
                                            (shownReplies[threadId] ?: FIRST_REPLY_BATCH) + NEXT_REPLY_BATCH
                                            )
                                        )
                                },
                                onToggleThread = { threadId ->
                                    // 收起时把"展开到第几批"一起丢掉：再打开从第一批开始。
                                    if (threadId in expandedThreads) shownReplies = shownReplies - threadId
                                    expandedThreads = if (threadId in expandedThreads) {
                                        expandedThreads - threadId
                                    } else {
                                        expandedThreads + threadId
                                    }
                                },
                                onLike = like,
                                // 这一格按被评论的对象（项目地址）+ 查看者分格：首帧网络还没到，先垫上一次那批。
                                cacheKind = COMMENT_KIND_RECOMMEND,
                                cacheTarget = target,
                                cacheViewer = me,
                                cacheToken = token,
                                loading = commentsLoading,
                                // 从评论列表点进来的那一条：位置与闪光由 rememberCommentAnchorHighlight 给。
                                highlightId = focusCommentId,
                                highlight = anchorFlash,
                            )
                        }

                        if (tab == DetailTab.LOGS) {
                            item(key = "logs") {
                                ReleaseLogsSection(
                                    releases = logs,
                                    loading = logsLoading,
                                    error = logsError,
                                    onOpenRelease = { release ->
                                        // 点一版去 GitHub 的 Release 页：这里只列摘要，全文和附件在那里。
                                        val project = githubProjectUrl(loaded.url)
                                        val tag = release.tag
                                        if (project != null && tag.isNotBlank()) {
                                            platform.openUrl("$project/releases/tag/$tag")
                                        } else {
                                            platform.openUrl(loaded.url)
                                        }
                                    },
                                )
                            }
                        }

                        if (tab == DetailTab.README) {
                            item(key = "readme") {
                                val readmeFallback = remember(loaded.url, loaded.readmeMarkdown) {
                                    normalizeReadmeMarkdown(loaded.readmeMarkdown, loaded.url)
                                }
                                val readmeText = apk.readmeMarkdown ?: readmeFallback
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (apk.readmeHistory.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(
                                                onClick = {
                                                    val history = apk.readmeHistory
                                                    val last = history.lastOrNull()
                                                    if (last != null) {
                                                        apk.readmeRequest += 1
                                                        apk.readmeLoading = false
                                                        apk.readmeHistory = history.dropLast(1)
                                                        apk.readmePath = last.first
                                                        apk.readmeMarkdown = last.second
                                                        apk.readmeError = null
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                            ) {
                                                Text(stringResource(Res.string.rd_readme_back), fontSize = 12.sp)
                                            }
                                            Text(
                                                text = apk.readmePath,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (apk.readmeLoading) {
                                        Text(
                                            text = stringResource(Res.string.rd_readme_loading),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (readmeText.isNotBlank()) {
                                        AppInfoTextCard(
                                            title = stringResource(Res.string.rd_info_readme),
                                            body = readmeText,
                                            onLinkClick = { uri ->
                                                val target = githubReadmeFileTarget(loaded.url, uri)
                                                val repo = repository
                                                if (target != null && repo != null) {
                                                    apk.readmeRequest += 1
                                                    val token = apk.readmeRequest
                                                    scope.launch {
                                                        apk.readmeLoading = true
                                                        apk.readmeError = null
                                                        val raw = repo.githubRawFile(loaded.url, target)
                                                        if (apk.readmeRequest != token) return@launch
                                                        apk.readmeLoading = false
                                                        if (raw.isNullOrBlank()) {
                                                            apk.readmeError = readmeLoadFailedLabel
                                                        } else {
                                                            val current = apk.readmeMarkdown ?: loaded.readmeMarkdown
                                                            if (current.isNotBlank()) {
                                                                apk.readmeHistory = apk.readmeHistory +
                                                                    (apk.readmePath.ifBlank { "README.md" } to current)
                                                            }
                                                            apk.readmeMarkdown = normalizeReadmeMarkdown(
                                                                raw, loaded.url, filePath = target,
                                                            )
                                                            apk.readmePath = target
                                                        }
                                                    }
                                                } else {
                                                    platform.openUrl(uri)
                                                }
                                            },
                                        )
                                    } else if (!apk.readmeLoading && apk.readmeError == null) {
                                        Text(
                                            text = stringResource(Res.string.rd_readme_failed),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    apk.readmeError?.let { error ->
                                        Text(
                                            text = error,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    if (loaded.homepage.isNotBlank() || loaded.language.isNotBlank() ||
                                        loaded.stars != null || loaded.repoUpdatedAt.isNotBlank() ||
                                        loaded.topics.isNotEmpty()
                                    ) {
                                        AppInfoSection(
                                            lines = buildList {
                                                if (loaded.homepage.isNotBlank()) {
                                                    add(
                                                        InfoLine(
                                                            label = stringResource(Res.string.rd_info_homepage),
                                                            value = loaded.homepage,
                                                            onClick = { platform.openUrl(loaded.homepage) },
                                                        ),
                                                    )
                                                }
                                                if (loaded.language.isNotBlank()) {
                                                    add(
                                                        InfoLine(
                                                            label = stringResource(Res.string.rd_info_language),
                                                            value = loaded.language,
                                                        ),
                                                    )
                                                }
                                                loaded.stars?.let { stars ->
                                                    add(
                                                        InfoLine(
                                                            label = stringResource(Res.string.rd_info_stars),
                                                            value = stars.toString(),
                                                        ),
                                                    )
                                                }
                                                if (loaded.repoUpdatedAt.isNotBlank()) {
                                                    add(
                                                        InfoLine(
                                                            label = stringResource(Res.string.rd_info_updated),
                                                            value = loaded.repoUpdatedAt,
                                                        ),
                                                    )
                                                }
                                                if (loaded.topics.isNotEmpty()) {
                                                    add(
                                                        InfoLine(
                                                            label = stringResource(Res.string.rd_info_topics),
                                                            value = loaded.topics.joinToString(" · "),
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (tab == DetailTab.INFO) {
                            item(key = "info") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppInfoSection(
                                        lines = buildList {
                                            add(InfoLine(stringResource(Res.string.rd_info_app), loaded.name))
                                            add(InfoLine(stringResource(Res.string.rd_info_author), loaded.author))
                                            add(InfoLine(stringResource(Res.string.rd_info_category), categoryLabel(loaded.category)))
                                            add(
                                                InfoLine(
                                                    stringResource(Res.string.rd_info_license),
                                                    loaded.license.ifBlank { stringResource(Res.string.rd_unmarked) },
                                                ),
                                            )
                                            add(
                                                InfoLine(
                                                    label = stringResource(Res.string.rd_package),
                                                    value = loaded.packageName.ifBlank {
                                                        apk.remembered?.packageName.orEmpty()
                                                    },
                                                ),
                                            )
                                            add(
                                                InfoLine(
                                                    label = stringResource(Res.string.rd_local_state),
                                                    value = apk.installed?.let {
                                                        stringResource(Res.string.rd_installed, versionText(it.versionName, it.versionCode))
                                                    } ?: stringResource(Res.string.rd_not_installed),
                                                ),
                                            )
                                            // 最新版号只在"本机装着这个包"时才自动查过一次（见 [ApkSlot.refresh]）；
                                            // 没查过就如实说没查，不写一个假版本号。
                                            add(
                                                InfoLine(
                                                    label = stringResource(Res.string.rd_latest),
                                                    value = apk.latest ?: stringResource(Res.string.rd_latest_unknown),
                                                ),
                                            )
                                            add(
                                                InfoLine(
                                                    label = stringResource(Res.string.rd_repo),
                                                    value = loaded.url,
                                                    onClick = { platform.openUrl(loaded.url) },
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 底部会话选择：标题右侧是「复制链接」，下面直接列会话，点一个就发卡片。
    // 抖音式底部分享面板：第一排复制 + 发送到会话，第二排占位渠道。
    if (sharing) {
        val shared = entry
        val note = shared?.summary?.trim().orEmpty()
        ShareSheet(
            onDismiss = { sharing = false },
            copyLabel = stringResource(Res.string.rd_copy_link),
            onCopy = {
                shared?.let {
                    platform.copyToClipboard(it.url)
                    platform.showMessage(txtLinkCopied)
                }
            },
            repository = social,
            owner = me,
            doneHint = stringResource(Res.string.rd_shared),
            // 分享发的是**卡片**，不是一段链接：对方在聊天里看到的是名字 + 一句介绍，
            // 点开直接进这一页（目标就是本页路由的两段参数），下载 / 版本 / 评论都在那边。
            onSend = { target ->
                val s = shared
                if (s == null || social == null) false else social.sendShare(
                    owner = me,
                    conversation = target.id,
                    kind = "recommend",
                    target = "$source:$key",
                    title = s.name,
                    note = note,
                ) != null
            },
            // 底部那排占位渠道：先摆出来，功能后面接。
            extraChannels = listOf(
                ShareSheetChannel("link", stringResource(Res.string.rd_share_link), Icons.Default.Link),
                ShareSheetChannel("more", stringResource(Res.string.common_more), Icons.Default.MoreHoriz),
            ),
        )
    }

    if (showRanking) {
        AlertDialog(
            onDismissRequest = { showRanking = false },
            title = { Text(stringResource(Res.string.recommend_rank_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (categoryRankItems.isEmpty()) {
                        Text(stringResource(Res.string.recommend_rank_empty), fontSize = 13.sp)
                    } else {
                        categoryRankItems.forEachIndexed { index, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${index + 1}. ${item.first}",
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "↓ ${item.second.coerceAtLeast(0)}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRanking = false }) {
                    Text(stringResource(Res.string.recommend_close))
                }
            },
        )
    }
}

/** 一行安静的话，居中摆在空的页面上；加载态与"没找到"共用。 */
@Composable
private fun CenteredNote(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 条目本身的那一段：图标、名字、作者/许可证、分类、介绍、票数状态，和一个「从 GitHub
 * 下载并安装」。
 *
 * 「在浏览器打开」不在这一段里：它搬到了顶栏右上角（见 [RecommendDetailScreen] 的 `actions`）。
 * 闭源条目（[DetailEntry.openSource] 为 false）没有下载 / 更新那一块，只留顶栏那条链接。
 */
@Composable
private fun RecommendHero(
    entry: DetailEntry,
    accent: Color,
    /** 下载 / 安装用的平台能力（下载目录、`pm install`）。 */
    platform: CantaPlatform,
    /** 取这个仓库的最新 APK（[PlanRepository.githubApk]）；没连上后端时是 null。 */
    repository: PlanRepository?,
    /** 「下载并安装」那条流程在页面这一层的东西（见 [ApkSlot]）。 */
    apk: ApkSlot,
    /** 能不能投票：社区条目 + 有身份 + 调用方接了后端调用。 */
    canVote: Boolean = false,
    /** 这一票正在路上：两个按钮一起灰掉，免得同一帧点两下。 */
    voting: Boolean = false,
    onVote: (Boolean) -> Unit = {},
    telemetry: PackageTelemetry? = null,
    /** 同类应用按下载量算出的当前排名；null = 还没算出来。 */
    rank: Int? = null,
    onShowRanking: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val suggestion = entry.suggestion
    /** 社区条目够票上榜：标题旁边那枚"已上榜"徽章、以及"投票关闭"那个分支都看它。 */
    val applied = suggestion?.applied == true
    val meta = listOfNotNull(
        authorLineOf(entry.name, entry.author)?.let { stringResource(Res.string.recommend_by, it) },
        entry.license.trim().ifEmpty { null },
    ).joinToString(" · ")

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            AppTile(
                mark = entry.tileMark,
                accent = accent,
                size = HeroTileSize,
                corner = 16.dp,
                icon = entry.icon.ifEmpty { null },
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleLarge,
                    // 标题是整页的主视觉：粗一档，和下面两行说明拉开层级（应用商店详情页的写法）。
                    fontWeight = FontWeight.Bold,
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = scheme.secondaryContainer,
                    ) {
                        Text(
                            text = categoryLabel(entry.category),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (applied) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(Res.string.rd_listed),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .background(SuggestAgree)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            // 当前排名：跟图标同一行的最右边，垂直居中（用户要求：不偏上也不偏下）。
            if (rank != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    shape = RoundedCornerShape(8.dp),
                    color = scheme.primaryContainer,
                ) {
                    Text(
                        text = stringResource(Res.string.recommend_rank_current, rank),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onShowRanking)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }

        if (entry.summary.isNotBlank()) {
            Text(
                text = entry.summary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        // 补全后的项目元信息：一行小字（开发语言 · Star 数 · 最近更新），一个都没有就整行不画。
        val metaParts = buildList {
            entry.language.takeIf { it.isNotBlank() }?.let { add(it) }
            entry.stars?.let { add("★ $it") }
            entry.repoUpdatedAt.takeIf { it.isNotBlank() }?.let {
                add(stringResource(Res.string.rd_info_updated) + " " + it)
            }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        if (suggestion != null) {
            // 票数那句话：还差几票 / 认同率多少 / 已上榜，来自 [voteStateOf] 那一条现算的答案；
            // 两个数并排写出来，与原来那个弹窗里的一样。
            val ratio = stringResource(Res.string.rd_agree_ratio, suggestion.agrees, suggestion.disagrees)
            Text(
                text = buildAnnotatedString {
                    append(voteStateText(suggestion))
                    append(ratio)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (applied) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (applied) {
                // 票够了，投票就关了：这里留结果，不留一对还能再按的按钮——那等于在问一个
                // 页面已经回答过的问题。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettledVote()
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(Res.string.rd_vote_closed),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompactVote(
                        label = stringResource(Res.string.rd_agree),
                        count = suggestion.agrees,
                        selected = suggestion.mine == true,
                        color = SuggestAgree,
                        enabled = canVote && !voting,
                        onClick = { onVote(true) },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    CompactVote(
                        label = stringResource(Res.string.rd_disagree),
                        count = suggestion.disagrees,
                        selected = suggestion.mine == false,
                        color = SuggestDisagree,
                        enabled = canVote && !voting,
                        onClick = { onVote(false) },
                    )
                    if (voting) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "…",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 开源条目不再写「下面的下载按钮会…」那一段提示：上面的版本卡已经把"从 GitHub 取最新包"说清了，
        // 多一段小字只是把下载区往下推。闭源条目仍然留一句说明，否则页面上没有任何"为什么不能下载"。
        if (githubProjectUrl(entry.url) == null) {
            Text(
                text = stringResource(Res.string.recommend_closed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // 「下载卡 / 版本横幅」不在这里：它挪到页面那一层的 hero item 里（推荐卡下面），
        // 版本列表再往下到 tab 行那格，三块互不挤占。这一块只画条目本身。
    }
}

/**
 * 一条 release 算不算**开发版**：GitHub 上标了预发布，或者 tag 名字里就写着 dev / alpha / beta / rc /
 * nightly / snapshot / pre / test。
 *
 * 为什么不能只看 `prerelease`：很多项目把 `v1.6.0-dev.3` 这种 tag 发成正式 release（只是打得早），
 * 只看那个布尔值，开发版那一格会是 0 个，人会以为"切换不了"。名字里的这些词按 token 比（不按子串），
 * 免得 `devices`、`prefix` 这类词被误判成开发版。
 */
private val DevMarkers = listOf("dev", "alpha", "beta", "rc", "nightly", "snapshot", "pre", "test")

private fun isDevRelease(release: GithubRelease): Boolean {
    if (release.prerelease) return true
    return release.tag.lowercase().split(Regex("[^a-z0-9]+")).any { it in DevMarkers }
}

/**
 * 「下载并安装」这一块自己那台状态机。
 *
 * [Done] 与 [Failed] 都是**结束态**：只在它们、[Idle] 和 [VersionPick] 上按钮才是可点的，剩下三种
 * （[Looking] / [Downloading] / [Installing]）是"正在跑"。这正是"一次只允许一条"的判据——
 * 见 [RecommendApkBox] 里为什么必须挡住第二条。
 *
 * [VersionPick] 是个中间站而不是"正在跑"：它把查到的版本列表摊开，一个字节都还没下，
 * 也没占住下载目录，所以它不进 `busy`。
 */
private sealed interface ApkFlow {
    /** 还没查过 release，也没下载过。 */
    data object Idle : ApkFlow

    /** 正在查这个仓库的 release（按钮上写「查询中…」）。 */
    data object Looking : ApkFlow

    /**
     * 查到了版本列表，等用户选版本 / 选包 / 确认。
     *
     * [releases] 是 `githubReleases` 给的那一份，**新在前**。列表按 [channel] 分成两条通道，
     * 上面两个小 tab 切（稳定版 / 开发版）：一屏里混着正式版和预发布版，人会以为自己选的是稳定版；
     * 分开放之后，每一格只回答一个问题。
     *
     * [selectedTag] 存的是 tag 而不是下标：切通道、展开全部时下标都会变，tag 不会——"选的是哪一版"
     * 这件事不该因为上面换了个 tab 就漂到别的版本上去。选中项一定属于 [channel]（[assetOf] 取不到
     * 就是空）。
     *
     * [selectedAsset] 是所选版本 [GithubRelease.assets] 的下标——资源列表永远跟着选中的版本走。
     * 按钮在这一态写「确认下载」，点下去才真的开始下载选中的那一条（见 [RecommendApkBox] 的 `confirm`）。
     *
     * 版本列表是否摊开了全部条目存在这里（[showAllReleases]）而不是那块 UI 的 `remember`：
     * 那一块是 `LazyColumn` 的第 0 项，滚到评论区就离开组合，`remember` 会退回"只露 5 个"。
     */
    data class VersionPick(
        val releases: List<GithubRelease>,
        val selectedTag: String = "",
        val selectedAsset: Int = 0,
        val channel: ApkChannel = ApkChannel.STABLE,
        val showAllReleases: Boolean = false,
    ) : ApkFlow {
        /** 这一条通道里的版本，新在前：稳定版 = 正式版，开发版 = 预发布。 */
        val channelReleases: List<GithubRelease>
            get() = releases.filter {
                if (channel == ApkChannel.STABLE) !isDevRelease(it) else isDevRelease(it)
            }

        /** 当前通道里选中的那一版；tag 对不上（换了通道、列表变了）时退回最新的那一版。 */
        val release: GithubRelease?
            get() = channelReleases.firstOrNull { it.tag == selectedTag } ?: channelReleases.firstOrNull()
    }

    /**
     * 正在下载。[percent] 为 null 表示服务器没报总长（那时只报已收字节，不编百分比；
     * [total] <= 0 也是这个意思）；[speedBytesPerSecond] 是平滑过的瞬时速度，0 = 还测不出来；
     * 进程被系统杀掉时这一段会重新开始，下载器自己会续传，见 `CantaPlatform.downloadUpdate`。
     */
    data class Downloading(
        val percent: Int?,
        val received: Long,
        val total: Long,
        val speedBytesPerSecond: Double = 0.0,
        val source: String = "",
        val switchRoute: (() -> Unit)? = null,
    ) : ApkFlow

    /**
     * 正在安装。
     *
     * 两个百分比不是一个东西：[percent] 是**这一步内部**的真实进度（只有 PUSHING 有，其余量不出，
     * 那时是 null）；[overall] 是把它折算到 0–100 的**整体**进度（见 [overallProgress]，算不出时 null）。
     */
    data class Installing(
        val stageLabel: String,
        val percent: Int?,
        val overall: Int?,
    ) : ApkFlow

    /** 失败：[text] 是后端 / 平台 / `pm` 给的原文。 */
    data class Failed(val text: String) : ApkFlow

    /**
     * 已经把包交给本机的第三方安装器（InstallerX / InstallerX-Revived），安装由它完成。
     *
     * 单独一态而不是复用 [Failed]：这一步既没有失败、也没有"装上了"的证据——画成红字会把一次
     * 正常的交接说成出错；复用 [Done] 又会让「打开」指向一个可能还没装上的包。
     */
    data class HandedOff(val installer: String) : ApkFlow

    /** 装上了：[tag] 是装上去的那个 release。 */
    data class Done(
        val tag: String,
        /**
         * 这次读到的包名（装之前 `apkFileInfo(path)` 那一份）：装完之后的「打开」靠它。
         * 空串 = 读不出来，那时不画那个按钮——点了没反应的按钮不如不画。
         */
        val packageName: String = "",
    ) : ApkFlow
}

/**
 * 装之前那一次比较：点下去是"新装 / 更新 / 重装 / 降级"。
 *
 * 判定必须在调 `installApk` **之前**做完（装成功平台层就删包，`apkFileInfo` 再读不到东西），
 * 所以算完的结果存在 [ApkSlot.plan] 里，装完 / 装失败时那一行还留着。
 *
 * 版本说法统一走 [versionText]：`versionName` 可能是空串，那时用 `versionCode` 顶上，
 * 不能显示一格空。
 */
private sealed interface ApkPlan {
    /** 本机没有这个包：[incoming] 是要装上去的版本。 */
    data class Install(val incoming: String) : ApkPlan

    /** 本机那个包比新包旧：[from] 是本机版本，[to] 是要装上去的版本。 */
    data class Update(val from: String, val to: String) : ApkPlan

    /** 两边 `versionCode` 一样：装了也是把同一版重写一遍。 */
    data class Reinstall(val version: String) : ApkPlan

    /** 本机版本更高：系统多半会拒（`INSTALL_FAILED_VERSION_DOWNGRADE`），所以文案要先把这话说在前头。 */
    data class Downgrade(val from: String, val to: String) : ApkPlan
}

/** 进程内保留正在运行的下载，以及最近查看的 16 条下载状态。只从主线程访问。 */
private object RecommendApkTasks {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val slots = LinkedHashMap<String, ApkSlot>()

    fun get(identity: String): ApkSlot {
        val slot = slots.remove(identity) ?: ApkSlot(identity)
        // 重新插入，使最近查看的条目排在最后。正在下载 / 安装的条目一直保留。
        slots[identity] = slot
        val inactive = slots.filterValues { it.job?.isCompleted != false }.keys
        inactive.take((inactive.size - 16).coerceAtLeast(0)).forEach(slots::remove)
        return slot
    }
}

/** 一条推荐应用的下载、安装及重新进入页面后显示的状态。 */
private class ApkSlot(private val taskId: String) {

    /** 当前这一轮下载 / 安装跑的协程；「取消下载」时 cancel 它。 */
    var job: Job? = null

    fun launchTask(platform: CantaPlatform, failureLabel: String, action: suspend () -> Unit) {
        if (job?.isCompleted == false) return
        fileName = null
        platform.setApkDownloadActive(taskId, true)
        // 立即进入 try/finally，保证刚启动就取消时也能释放前台服务。
        job = RecommendApkTasks.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                action()
            } catch (e: CancellationException) {
                // 下载器已等待所有写入者退出。把清理保留在原 job 内，完成后才允许重启或淘汰。
                runCatching { fileName?.let(platform::discardApkPartial) }
                    .onFailure { LogUtils.w(LogUtils.UPDATE_TAG, "清理推荐下载临时文件失败：${it.message}") }
                fileName = null
                flow = ApkFlow.Idle
                throw e
            } catch (e: Exception) {
                LogUtils.w(LogUtils.UPDATE_TAG, "推荐下载或安装失败：${e.message}")
                flow = ApkFlow.Failed(failureLabel)
                platform.showMessage(failureLabel)
            } finally {
                platform.setApkDownloadActive(taskId, false)
            }
        }
    }

    /** 这一轮正在下的那份包的落地文件名（取消时按它清临时文件）。 */
    var fileName: String? = null

    /**
     * 这条流程现在的状态。
     *
     * 原来这里还有一份 `channel`（稳定版 / 开发版两颗 chip 谁选中）：现在换成版本列表，
     * "选哪一版"整个落进 [ApkFlow.VersionPick]，页面这一层不再另存一份，避免两处说法打架。
     */
    var flow by mutableStateOf<ApkFlow>(ApkFlow.Idle)

    /** 在线抓到的完整 README（当前显示的那份）；null = 还没抓到，先用目录里存的。 */
    var readmeMarkdown by mutableStateOf<String?>(null)

    /** 当前显示的 README 文件名（README.md / README.zh_CN.md 等）。 */
    var readmePath by mutableStateOf("")

    /** 切换前的 README（路径 to 原文），「返回」用。 */
    var readmeHistory by mutableStateOf<List<Pair<String, String>>>(emptyList())

    /** 正在抓完整 README 或切换语言版本。 */
    var readmeLoading by mutableStateOf(false)

    /** 抓取 README 失败时的提示；null = 没有失败。 */
    var readmeError by mutableStateOf<String?>(null)

    /** README 请求代号：切语言 / 返回时 +1，迟到的旧请求看到对不上就丢掉结果。 */
    var readmeRequest by mutableStateOf(0)

    /** 这条项目上次在这台手机上装成功时记下的东西；null = 从来没在这里装过。 */
    var remembered by mutableStateOf<RememberedApk?>(null)

    /**
     * 这套包**现在**在不在这台手机上；null = 不在，或者根本不知道包名（无从查起）。
     *
     * 查的是哪个包：先看目录条目自带的 `packageName`，没有才退回"上次从这里装过"的记录
     * （见 [refresh]）。所以没从这里装过、甚至从没打开过这一页的人，也能看到"本机已装 X"。
     */
    var installed by mutableStateOf<InstalledApp?>(null)

    /** 这次查到的资产是给哪个架构的（`arm64-v8a` 这种）；空串 = 认不出，不显示那句小字。 */
    var foundAbi by mutableStateOf("")

    /**
     * 上一次点「确认下载」时发现"本机已经是这个版本"，这里存着那个版本号（按钮下面显示一句提示）。
     *
     * 存版本号而不是布尔：那句话里要写"本机已经是 v1.2.3"。它同时就是**下一次点击跳过比对、
     * 直接下载**的开关——见 [RecommendApkBox] 里 `reinstalling` 那段：重装永远允许，只是不能被
     * 一声不响地重复下 30 MB。
     */
    var sameVersionNotice by mutableStateOf<String?>(null)

    /**
     * 这条项目**最新正式版**的 release tag；null = 没查（没记录）或没查到。
     *
     * 两个来路：进页面时只在"本机装着这个包"时问一次（`githubApk`，额度靠它内置的 64 秒缓存挡
     * 重复）；点了「历史版本」查到版本列表之后，用列表里最新的那个正式版改写（见
     * [launchVersionPick]）。有了它，版本横幅才能回答"本机是不是最新"。
     */
    var latest by mutableStateOf<String?>(null)

    /**
     * 那条「最新正式版」的发布时间（`published_at`，ISO 8601 或空串）。
     *
     * 只给版本横幅那一行小字用（「更新于 11-28 16:00」），与 [latest] 同源：查一次 [GithubApk]
     * 带回来的两个数，不单独再发一次请求。
     */
    var latestPublished by mutableStateOf("")

    /**
     * 这一次点下去是"新装 / 更新 / 重装 / 降级"；null = 还没比过（[ApkFlow.Idle]）或读不出包信息。
     *
     * 为什么留在这里而不是只活在 `start` 那个协程里：判定的依据是 `apkFileInfo(path)` 读到的那个
     * `info`，而 `installApk` 成功之后平台层会把包删掉——装完再读就只剩 null。所以判定在装之前
     * 算完、存在这一层，装完（[ApkFlow.Done]）和装失败（[ApkFlow.Failed]）时那一行照样说得出来。
     */
    var plan by mutableStateOf<ApkPlan?>(null)

    /**
     * 选中的那条资产上次**已经下完**留在更新目录里的路径；null = 没下过（或还没查）。
     *
     * 只在进入 [ApkFlow.VersionPick]、换版本、切到另一条资产时才重算一次（`cachedApkPath` 会
     * `File.exists`，是 IO，不能放在组合里每次重组都跑）。算的时候用的是"当前选中的版本 tag +
     * 选中资产"，也就是 [cachedPathOfFor] 的两样参数。查出来非空就说明按「确认下载」不用再下一次——
     * 见 [RecommendApkBox] 里 `confirm` 与 [downloadAndInstall] 的 `cachedPath` 参数。
     *
     * 清空的时机：[refresh]（换条目 / 重进页面）、[launchVersionPick] 开头（重新查询）、
     * 换版本（那对 (tag, 资产) 换了，缓存说的是上一版的包）、装成功之后（平台层把包删了）。
     */
    var cachedPath by mutableStateOf<String?>(null)

    /**
     * 资源列表是否摊开了全部条目（[APK_ASSET_PICKER_MAX] 之外那些）。
     *
     * 放在这一层而不是 `ApkAssetPicker` 自己的 `remember`：那个盒子是 `LazyColumn` 的第 0 项，
     * 滚到评论区就离开组合，`remember` 会退回"收起"，滚回来又得再点一次。换版本 / 重新查询时收起。
     */
    var showAllAssets by mutableStateOf(false)

    /**
     * 读一次本机状态：记住的那条 + 那个包现在还在不在 + 最新版本是多少。进页面时读一次。
     *
     * 查包名的顺序是 [DetailEntry.packageName] → 上次从这里装过记下的包名：目录条目自带包名，
     * 所以"从没在推荐页装过、甚至从别处装的那一份"也能在进页面时就说出"本机已装 X"；
     * 社区条目没有这一栏，还是只能靠本地记录。
     *
     * 签名收整个 [entry] 而不是 `(url, packageName)`：两个都是 `String`，挨着排的同类参数调用时
     * 写反了编译器也不吭声；这里本来就要这条目自己的几样东西，给它一整份更不容易错。
     *
     * `suspend` 不只是为了写法统一：查最新版本那一步真的要发一次请求（仅当本机装着这个包时）。
     */
    suspend fun refresh(
        platform: CantaPlatform,
        repository: PlanRepository?,
        entry: DetailEntry,
        /**
         * 目录条目没登记包名时按名字在本机找一个（见 `RecommendDetailScreen` 的
         * `resolvePackageByName`）。只在这一条没有包名、也没有"从这里装过"的记录时才问一次。
         */
        resolvePackage: (suspend (String) -> String?)? = null,
    ) {
        val url = entry.url
        val last = platform.rememberedApkInstall(url)
        remembered = last
        // 包名在四条路里依次退：条目自己登记的 → 镜像清单（CI 读 APK 拿到的） → 上次从这里装过
        // 记下的 → 按名字在本机找一个。镜像清单排在记录前面，是因为它描述的是"这个项目现在的包"，
        // 与谁在哪台机器上装过无关；社区条目本来就没有包名字段，这一条是唯一可靠的来源。
        val rememberedName = last?.packageName.orEmpty()
        // 清单预取：读不到就算了（退回下面几条），但**取消要抛出去**——runCatching 会把它一起吞掉。
        try {
            AppMirror.load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 没有清单也不影响这一页：后面还有记录与按名字找两条路。
        }
        val mirrorOwner = githubOwnerOf(url)
        val mirrorRepo = githubRepoOf(url)
        val mirrorName = if (mirrorOwner.isNotEmpty() && mirrorRepo.isNotEmpty()) {
            AppMirror.find("$mirrorOwner/$mirrorRepo")?.packageId.orEmpty()
        } else {
            ""
        }
        val packageName = entry.packageName.ifBlank {
            when {
                mirrorName.isNotBlank() -> mirrorName
                rememberedName.isNotBlank() -> rememberedName
                else -> resolvePackage?.invoke(entry.name).orEmpty()
            }
        }
        installed = packageName.takeIf { it.isNotEmpty() }?.let { platform.installedApp(it) }
        if (job?.isCompleted != false && flow !is ApkFlow.VersionPick) {
            sameVersionNotice = null
            plan = null
            foundAbi = ""
            cachedPath = null
            showAllAssets = false
        }
        // 本机装着就问一次最新版：那是"要不要更新"唯一能替人回答的地方，也是这一页存在的理由。
        // 判据是 `installed` 而不是"这里装过"——目录条目自带包名，从商店/F-Droid 装的那一份同样
        // 该看到有没有新版。额度靠 `githubApk` 里的 64 秒缓存挡重复，翻回去再进来不会又打一次。
        // 进页面**不查版本列表**（那是另一笔更大的额度）：列表只在第一次点「下载并安装」时拉，
        // 那时再拿列表里最新的正式版改写这一栏。
        latest = if (installed != null && repository != null) {
            repository.githubApk(url, ApkChannel.STABLE, platform.supportedAbis())?.let { found ->
                // 发布时间与版本号同源，一起换：横幅第二行要写「更新于 …」。
                latestPublished = found.publishedAt
                found.tag
            }
        } else {
            latestPublished = ""
            null
        }
    }

    /**
     * 「检查更新」：只问一次「这个仓库最新正式版是多少」，**不看本机装没装**。
     *
     * 与 [refresh] 的区别：[refresh] 只在本机装着时问，省一笔额度；这一格是人**明确点**的，
     * 没装过的人也想知道"这个项目现在更新到哪了"，所以不设那道门。
     */
    suspend fun checkLatest(platform: CantaPlatform, repository: PlanRepository?, entry: DetailEntry) {
        val found = repository?.githubApk(entry.url, ApkChannel.STABLE, platform.supportedAbis())
        latest = found?.tag
        latestPublished = found?.publishedAt.orEmpty()
    }
}

/**
 * 一条资产上次下完留在更新目录里的路径；没下过（或还没查）是 null。
 *
 * 名字由 [apkFileName] 算，和真正落盘用的那一个**同源**，所以"命中"说的就是同一份包。
 * `File.exists` 是 IO，只该在点开 / 换版本 / 换资产时调，不能放在组合里每次重组都跑。
 */
private fun cachedPathOfFor(platform: CantaPlatform, tag: String, asset: GithubAsset): String? =
    platform.cachedApkPath(apkFileName(tag, asset.name, asset.downloadUrl))

/**
 * 「历史版本」那一格：点开时去拉版本列表（[ApkFlow.Looking] → [ApkFlow.VersionPick]），
 * 已经摊开时再点一次同一个 tab 就收起（[ApkFlow.Idle]），两张通道卡重新出现。
 *
 * 为什么放在页面这一层：这一格现在是 tab 行里的一格，和「更新日志 / 评论 / 应用信息」同一排点；
 * 列表内容画在 tab 行下面那格 [RecommendVersionsBox]，入口与内容同层。
 *
 * 查询才花 GitHub 额度，所以只在点开时发这一次请求；默认落在稳定版、选最新那个正式版。
 */
private fun launchVersionPick(
    apk: ApkSlot,
    repository: PlanRepository?,
    entry: DetailEntry,
    platform: CantaPlatform,
    noneLabel: String,
    noVersionsLabel: String,
    offlineLabel: String,
) {
    when (apk.flow) {
        is ApkFlow.VersionPick -> {
            // 再点一次同一个 tab：收起列表，回到两张通道卡。
            apk.flow = ApkFlow.Idle
            return
        }
        // 正在跑 / 正在查：这一下不接，免得把一趟查询或下载掐掉。
        is ApkFlow.Looking, is ApkFlow.Downloading, is ApkFlow.Installing -> return
        else -> Unit
    }
    // 上一轮留下的说法 / 判定 / 缓存说的都是别的版本：这一轮从干净的开始。
    apk.sameVersionNotice = null
    apk.foundAbi = ""
    apk.plan = null
    apk.cachedPath = null
    apk.showAllAssets = false
    apk.flow = ApkFlow.Looking
    RecommendApkTasks.scope.launch {
        if (repository == null) {
            apk.flow = ApkFlow.Failed(offlineLabel)
            return@launch
        }
        // 版本列表：abi 一起交给数据层，让它标出哪些资产适配这台机器（空表 = 认不出，不挑）。
        // null 与空表是两件事：null = 这次没查到（网络 / 限流），空表 = 查到了但一个版本都没有。
        val releases = try {
            repository.githubReleases(entry.url, platform.supportedAbis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtils.w(LogUtils.UPDATE_TAG, "查询推荐应用版本失败：${e.message}")
            null
        }
        // 查的期间用户切到别的 tab 了：这一趟结果作废，别把 flow 写回 VersionPick。
        if (apk.flow !is ApkFlow.Looking || apk.job?.isCompleted == false) return@launch
        if (releases == null) {
            apk.flow = ApkFlow.Failed(repository.lastError ?: noneLabel)
            return@launch
        }
        if (releases.isEmpty()) {
            apk.flow = ApkFlow.Failed(repository.lastError ?: noVersionsLabel)
            return@launch
        }
        // 默认落在稳定版那一格、选最新那个正式版；整仓只有预发布时才落到开发版那一格。
        val channel = if (releases.any { !isDevRelease(it) }) {
            ApkChannel.STABLE
        } else {
            ApkChannel.DEVELOPMENT
        }
        val pick = ApkFlow.VersionPick(
            releases = releases,
            channel = channel,
            selectedAsset = 0,
        )
        val release = pick.release
        val asset = release?.assets?.getOrNull(0)
        // 资产认得出是给哪个架构的：在下载区那行小字里说出来，人才能判断"这台机器能不能用"。
        apk.foundAbi = asset?.abi.orEmpty()
        apk.cachedPath = if (release != null && asset != null) {
            cachedPathOfFor(platform, release.tag, asset)
        } else {
            null
        }
        apk.showAllAssets = false
        // 「本机是不是最新」的基准换成列表里最新的那个正式版：进页面那次 `githubApk` 只在本机
        // 装着时才有，这次查到的更准。发布时间一起记下来，版本横幅第二行要写「更新于 …」。
        val latestRelease = releases.firstOrNull { !isDevRelease(it) } ?: releases.firstOrNull()
        latestRelease?.let {
            apk.latest = it.tag
            apk.latestPublished = it.publishedAt
        }
        apk.flow = pick.copy(selectedTag = release?.tag.orEmpty())
    }
}

/**
 * 「从 GitHub 下载这个项目的 APK 并装上」那一块，只画两层：
 *
 * 1. **版本横幅**（[VersionBanner]）：本机是不是最新（绿勾 / 可更新到 X）+ 最新版号与发布时间，
 *    右边一个「检查更新」。它只说状态，不下东西。
 * 2. **一张版本卡**：稳定版 / 开发版做成一行的通道选择，选中项带一句说明，下面只留一颗主按钮。
 *    没有渠道被藏起来，也不再让两张同样响的卡片互相争主次。
 *
 * 3. **版本列表**不在这里：它和「更新日志 / 评论 / 应用信息」一样画在下面 tab 行那格
 *    「历史版本」（[RecommendVersionsBox]）——一页里只留一套"下载动作"，上下不再各摆一遍。
 *
 * 为什么放在详情页里而不是又开一个弹窗：这一页本来就是"要不要装它"的答案页，装的动作贴在它下面，
 * 人不用从弹窗里记住"我要装哪个"，也少了关掉弹窗之后不知道刚才装没装上的那一步。
 *
 * 每条推荐应用同时只有一个下载 / 安装任务，下载卡与版本列表共用 [ApkSlot]。
 */
@Composable
private fun RecommendApkBox(
    entry: DetailEntry,
    platform: CantaPlatform,
    repository: PlanRepository?,
    apk: ApkSlot,
    pageScope: CoroutineScope,
    /** 当前选中通道的「点一下装最新」主路径（稳定版 / 开发版各一个）。 */
    quickDownload: (ApkChannel) -> Unit,
    /** 下载中点「取消」：停掉协程并删掉已下好的临时文件。 */
    onCancelDownload: () -> Unit,
    /** 这一条应用的国内镜像；null = 清单里没有或还没读到（镜像在页面那一层加载）。 */
    mirror: MirrorApp?,
    /** 「打开」没打开时那一句（回调不在组合里，调不了 `stringResource`）。 */
    openFailedLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    val flow = apk.flow
    /** 有东西在跑：下载卡与下面版本列表一起禁用。 */
    val busy = flow is ApkFlow.Looking || flow is ApkFlow.Downloading || flow is ApkFlow.Installing
    /** 没连上后端时「检查更新」那一句。 */
    val offlineLabel = stringResource(Res.string.rd_apk_offline)

    /**
     * 「下载」按钮那一下：不弹版本列表，直接拿最新稳定版、自动挑本机适配的包，下完就装。
     *
     * 这是"点一下就装"的主路径——小白不知道什么是版本、什么是架构，也不该知道，他们只想要
     * 这个应用的最新版。想挑旧版 / 换架构的人才去点下面那一格「历史版本」（走 [launchVersionPick]）。
     *
     * 数据走 [PlanRepository.githubApk]（`/releases/latest`，只回最新正式版），不是 [githubReleases]
     * 那份 20 条的列表：一次只挑一个包，额度也省一半。
     */
    /**
     * 版本列表摊开着时，主按钮按下的就是这个：把"选中的版本 + 选中的资产"交给 [downloadAndInstall]。
     *
     * 选中项读不出来（列表变了 / 下标越界）就照实说一句失败，不静默什么都不做——按了没反应比
     * 报一句错更糟。
     *
     * 本机已经是所选版本时**先不下**：只在按钮下面摆一句"再点一次是重装"（[ApkSlot.sameVersionNotice]），
     * 判据是 [sameVersionAs]；第二次点击跳过这一步真的装（`reinstalling`），不会被这个分支拦住第二遍。
     */
    // 版本横幅：标题回答"本机是不是最新"，副标题摆最新版号与发布时间。
    // 与下面那张版本卡分开：这一块只说状态 + 一个「检查更新」，下不下载由卡片决定——
    // 这正是应用商店详情页的写法：状态在上、动作（下载）在下。
    val localInstalled = apk.installed
    val localRemembered = apk.remembered
    val latestTag = apk.latest
    val latestPublished = apk.latestPublished
    var selectedChannel by remember(entry.url) { mutableStateOf(ApkChannel.STABLE) }
    var channelApk by remember(entry.url) { mutableStateOf<Map<ApkChannel, GithubApk>>(emptyMap()) }
    LaunchedEffect(entry.url, selectedChannel, repository) {
        val channel = selectedChannel
        if (channel == ApkChannel.DEVELOPMENT && channelApk[channel] == null) {
            repository?.githubApk(entry.url, channel, platform.supportedAbis())?.let { found ->
                channelApk = channelApk + (channel to found)
            }
        }
    }
    val selectedApk = channelApk[selectedChannel]
    val selectedTag = selectedApk?.tag ?: if (selectedChannel == ApkChannel.STABLE) latestTag else null
    val selectedPublished = selectedApk?.publishedAt ?: if (selectedChannel == ApkChannel.STABLE) latestPublished else ""
    val selectedChannelLoading = selectedChannel == ApkChannel.DEVELOPMENT && selectedApk == null
    var checking by remember { mutableStateOf(false) }
    /** 本机那一份的版本说法；null = 本机没装（或不知道装的是谁）。 */
    val mine = localInstalled?.let { versionText(it.versionName, it.versionCode) }
    /** true = 远端有更新；false = 本机已是最新；null = 版本号不足以比较。 */
    val hasUpdate: Boolean? = if (localInstalled != null && selectedTag != null) {
        newerThan(selectedTag, localInstalled.versionName)
    } else {
        null
    }
    /** 最新版那一行：`v2.10.5 · 更新于 11-28 16:00`；还没查过就直说没查过。 */
    // 这几句先在组合里取出来：`buildString` / `buildList` 的 lambda 不是组合上下文，里面调不了
    // `stringResource`（Compose 资源的那几个读取函数都是 @Composable）。
    val updatedLabel = if (selectedTag != null && selectedPublished.isNotBlank()) {
        stringResource(Res.string.recommend_apk_updated_at, shortStamp(selectedPublished))
    } else {
        ""
    }
    val latestLine = when {
        selectedTag == null -> stringResource(Res.string.recommend_apk_no_latest_check)
        updatedLabel.isBlank() -> "v$selectedTag"
        else -> "v$selectedTag · $updatedLabel"
    }
    val bannerTitle = when {
        selectedChannelLoading -> stringResource(Res.string.recommend_apk_looking)
        localInstalled != null && selectedTag != null -> when (hasUpdate) {
            // newerThan() 的 true 表示远端有更新，false 才是本机已经跟上。
            true -> stringResource(Res.string.recommend_apk_update_to, selectedTag)
            false -> stringResource(Res.string.about_up_to_date)
            else -> stringResource(Res.string.recommend_apk_installed, mine.orEmpty())
        }
        localInstalled != null -> stringResource(Res.string.recommend_apk_installed, mine.orEmpty())
        selectedTag != null -> stringResource(Res.string.recommend_apk_latest, selectedTag)
        else -> stringResource(Res.string.recommend_apk_no_latest_check)
    }
    /** 副标题的两段补充：上次在这里装过什么 / 本机现在装的是哪一版。 */
    val rememberedLine = if (localInstalled == null && localRemembered != null) {
        stringResource(Res.string.recommend_apk_here_installed, localRemembered.tag)
    } else {
        null
    }
    // 已确认是最新时标题与副标题说的是同一版：不再重复一遍「本机已装 vX」；有更新或暂时比不出来时保留本机版本。
    val installedLine = if (mine != null && hasUpdate != false) {
        stringResource(Res.string.recommend_apk_installed, mine)
    } else {
        null
    }
    /** 副标题第一段：本机装着时把「vX · 更新于 …」整句摆出来；没装时标题已经写了 vX，只留日期。 */
    val latestSubLine = when {
        selectedChannelLoading -> stringResource(Res.string.recommend_apk_looking)
        selectedTag == null -> stringResource(Res.string.recommend_apk_check_hint)
        localInstalled == null -> updatedLabel.ifBlank { stringResource(Res.string.recommend_apk_check_hint) }
        else -> latestLine
    }
    val bannerSubtitle = listOfNotNull(
        latestSubLine.ifBlank { null },
        rememberedLine,
        installedLine,
    ).joinToString(" · ")
    /** 「检查更新」：人明确点的时候，没装过也去问一次这个项目现在的最新正式版。 */
    val checkLatestUpdate: () -> Unit = check@{
        if (checking) return@check
        if (repository == null) {
            apk.flow = ApkFlow.Failed(offlineLabel)
            return@check
        }
        checking = true
        pageScope.launch {
            try {
                apk.checkLatest(platform, repository, entry)
            } finally {
                checking = false
            }
        }
    }

    /**
     * 本机装着这个包、而且就是最新版：主按钮这时说的是「打开」，不再让人重下一遍 30 MB。
     * 判据只在这里算一次，按钮文案与点击行为共用同一个结论。
     */
    val openInstead: Boolean =
        flow !is ApkFlow.VersionPick &&
            localInstalled?.packageName?.isNotBlank() == true &&
            localInstalled.versionName.let { mine ->
                selectedTag == null || newerThan(selectedTag, mine) != true
            }

    var versionMenuOpen by remember(entry.url) { mutableStateOf(false) }
    val stableSelected = selectedChannel == ApkChannel.STABLE
    val selectedActionLabel = when {
        selectedChannelLoading -> stringResource(Res.string.recommend_apk_looking)
        !stableSelected -> stringResource(Res.string.recommend_apk_download_dev) +
            selectedTag?.let { " $it" }.orEmpty()
        openInstead -> stringResource(Res.string.recommend_apk_open)
        hasUpdate == true -> stringResource(Res.string.recommend_apk_update_to, selectedTag.orEmpty())
        else -> stringResource(Res.string.recommend_apk_download_short) +
            selectedTag?.let { " $it" }.orEmpty()
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        // 检查状态卡保持紧凑；下载与版本选择按应用商店的并排胶囊操作呈现。
        VersionBanner(
            title = bannerTitle,
            subtitle = bannerSubtitle,
            checking = checking,
            onCheck = checkLatestUpdate,
        )

        // 详情页操作保持紧凑：下载与通道选择同高的小圆角按钮，不再铺满成两颗大胶囊。
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    if (stableSelected && openInstead) {
                        val pkg = localInstalled?.packageName
                        if (pkg != null && !platform.launchApp(pkg)) platform.showMessage(openFailedLabel)
                    } else {
                        quickDownload(selectedChannel)
                    }
                },
                enabled = !busy && !selectedChannelLoading,
                modifier = Modifier.weight(1.25f).height(42.dp),
                shape = RoundedCornerShape(12.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = selectedActionLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(modifier = Modifier.weight(1f).height(42.dp)) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !busy) { versionMenuOpen = true },
                    shape = RoundedCornerShape(12.dp),
                    color = if (versionMenuOpen) scheme.primary else scheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (stableSelected) Res.string.recommend_apk_channel_stable
                                else Res.string.recommend_apk_channel_dev,
                            ) + selectedTag?.let { " $it" }.orEmpty(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (versionMenuOpen) scheme.onPrimary else scheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        FlGlyphIcon(
                            glyph = FlGlyphs.chevronDown,
                            size = 18.dp,
                            tint = if (versionMenuOpen) scheme.onPrimary else scheme.onSecondaryContainer,
                        )
                    }
                }
                GlassDropdownMenu(
                    expanded = versionMenuOpen,
                    onDismissRequest = { versionMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(Res.string.recommend_apk_channel_stable),
                                fontWeight = if (stableSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        leadingIcon = { ShieldCheckGlyph(size = 18.dp, tint = scheme.primary) },
                        onClick = {
                            selectedChannel = ApkChannel.STABLE
                            versionMenuOpen = false
                        },
                        enabled = !busy,
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(Res.string.recommend_apk_channel_dev),
                                fontWeight = if (!stableSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        leadingIcon = { FlaskGlyph(size = 18.dp, tint = scheme.primary) },
                        onClick = {
                            selectedChannel = ApkChannel.DEVELOPMENT
                            versionMenuOpen = false
                        },
                        enabled = !busy,
                    )
                }
            }
        }
        // 走图床时只挂一个小标签（`图床 · 12.3 MiB`），没有镜像就什么都不写——"国内源暂无"那类
        // 提示对使用者没有动作价值。真正选源的判断在 [downloadUrlsFor] 里，日志页「路线」能查。
        val mirrorTag = (flow as? ApkFlow.VersionPick)?.release?.tag ?: selectedTag
        val mirrorHit = mirror?.takeIf { it.tag == mirrorTag && it.url.isNotBlank() }
        if (mirrorHit != null) {
            Text(
                text = stringResource(Res.string.rd_mirror, mirrorSizeLabel(mirrorHit.size)),
                fontSize = 10.sp,
                color = scheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // 版本一致时那一步只走到这里：话摆在按钮下面，按钮照样能点，点第二次就真的装（见 `confirm` 里
        // 的 `reinstalling`）。不弹确认框是刻意的——这一页旁边就是评论，弹窗会挡住人正在看的东西。
        apk.sameVersionNotice?.let { version ->
            Text(
                text = stringResource(Res.string.recommend_apk_same_version, version),
                fontSize = 11.sp,
                color = scheme.primary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        // 装之前算好的那一步：新装 / 更新 / 重装 / 降级。读不出包信息（`apkFileInfo` 返回 null）
        // 时是 null，这一行整个不画——猜一个"应该算新装"比不说更糟。它出现在下载完、真正开始装
        // 之前，装完 / 装失败也留着（见 [ApkSlot.plan]）。
        apk.plan?.let { plan ->
            Text(
                text = planLabel(plan),
                fontSize = 11.sp,
                // 降级那一句是警告：系统多半会拒，颜色跟着换，别让它看起来和"更新"一样。
                color = if (plan is ApkPlan.Downgrade) scheme.error else scheme.primary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        ApkFlowStatus(flow = flow, onOpen = { pkg ->
            // 打不开就说出来：`launchApp` 返回 false 的意思是"这个应用没有可启动的入口"（纯后台
            // 服务、只给别人用的 Activity 别名），人不知道这件事就会以为装坏了。
            if (!platform.launchApp(pkg)) platform.showMessage(openFailedLabel)
        }, onCancel = onCancelDownload)

    }
}

/** 紧凑的本机版本状态卡，保持参考图中的浅蓝底、信息图标与右侧检查按钮。 */
@Composable
private fun VersionBanner(
    title: String,
    subtitle: String,
    checking: Boolean,
    onCheck: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.primaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(scheme.onPrimaryContainer.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                FlGlyphIcon(
                    glyph = FlGlyphs.info,
                    size = 18.dp,
                    tint = scheme.onPrimaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            TextButton(onClick = onCheck, enabled = !checking) {
                FlGlyphIcon(glyph = FlGlyphs.refresh, size = 15.dp, tint = scheme.primary)
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (checking) stringResource(Res.string.rd_loading_short)
                    else stringResource(Res.string.about_check_update),
                    fontSize = 12.sp,
                )
            }
        }
    }
}


/**
 * 「历史版本」那一格的内容：版本列表 → 安装包选择 → 确认下载。
 *
 * 它和「更新日志 / 评论 / 应用信息」一样画在 tab 行**下面**。之前版本列表摊在下载卡下面，
 * 一页里出现两套"下载动作"且都在上半屏；现在入口在 tab 行，内容就在 tab 下面，上下不再打架。
 *
 * 状态全在页面那一层（[ApkSlot]）：换通道 / 换版本 / 换资产都只改 `apk.flow`，滚走再回来
 * 还是刚才选的那一条。
 *
 * @param onConfirm 「确认下载」：由页面那一层接（它要 [downloadAndInstall]）。
 * @param onClose   收起：回到评论那一格（等价于点一下「历史版本」tab）。
 */
@Composable
private fun RecommendVersionsBox(
    entry: DetailEntry,
    platform: CantaPlatform,
    apk: ApkSlot,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val flow = apk.flow
    val picking = flow as? ApkFlow.VersionPick
    val busy = flow is ApkFlow.Looking || flow is ApkFlow.Downloading || flow is ApkFlow.Installing
    /** 这台机器自己是什么架构（`arm64-v8a` 这种）；null = 认不出（桌面 / 网页）。 */
    val deviceAbi = remember(platform) { platform.supportedAbis().firstOrNull() }
    val confirmLabel = stringResource(Res.string.recommend_apk_confirm_download)
    val cachedLabel = stringResource(Res.string.recommend_apk_install_cached)
    val noneLabel = stringResource(Res.string.recommend_apk_none)
    val cachedHint = stringResource(Res.string.recommend_apk_cached_hint)
    val loadingLabel = stringResource(Res.string.recommend_apk_looking)
    val collapseLabel = stringResource(Res.string.recommend_apk_versions_collapse)

    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        if (picking == null) {
            // 查询中 / 查询失败：给一行状态，别让人对着空 tab 发呆。
            Text(
                text = when (flow) {
                    is ApkFlow.Failed -> flow.text
                    else -> loadingLabel
                },
                fontSize = 12.sp,
                color = if (flow is ApkFlow.Failed) scheme.error else scheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onClose,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(text = collapseLabel, fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
        } else {
            ReleasePicker(
                picked = picking,
                enabled = !busy,
                onChannelChange = { channel ->
                    // 换通道等于换一批版本：选中项退回那一格最新的版本（tag 一起写进去，否则列表里
                    // 没有任何一行显示成选中的），上一轮的说法与判定一起作废。
                    val switched = picking.copy(channel = channel, selectedAsset = 0, showAllReleases = false)
                    val chosen = switched.release
                    val asset = chosen?.assets?.firstOrNull()
                    apk.flow = switched.copy(selectedTag = chosen?.tag.orEmpty())
                    apk.sameVersionNotice = null
                    apk.plan = null
                    apk.foundAbi = asset?.abi.orEmpty()
                    apk.cachedPath = if (chosen != null && asset != null) {
                        cachedPathOfFor(platform, chosen.tag, asset)
                    } else {
                        null
                    }
                    apk.showAllAssets = false
                },
                onSelect = { release ->
                    // 选中项存 tag 而不是下标：上面两格一换，下标就换了意思（见 [ApkFlow.VersionPick]）。
                    apk.flow = picking.copy(selectedTag = release.tag, selectedAsset = 0)
                    // 换版本等于换一个包：上一轮那句"本机已经是这个版本"、上一轮的判定说的都是
                    // 别的版本，一起作废。
                    apk.sameVersionNotice = null
                    apk.plan = null
                    // 资产默认选这一版的第一条（数据层按本机优先排好）：架构那行与缓存都跟它重算。
                    val asset = release.assets.firstOrNull()
                    apk.foundAbi = asset?.abi.orEmpty()
                    // **每一版、每条资产的缓存命中与否都不一样**（文件名里带 tag + 资产名）：
                    // 换一版就重算一次。这也是唯一该在这里做 IO 的时刻——点一下换一版，不是每次重组。
                    apk.cachedPath = asset?.let { cachedPathOfFor(platform, release.tag, it) }
                    // 「全部摊开」说的是上一版那几条之外的展开状态：换版本先收起。
                    apk.showAllAssets = false
                },
                onToggleShowAll = {
                    apk.flow = picking.copy(showAllReleases = !picking.showAllReleases)
                },
            )

            // 选中那一版自动使用数据层按本机优先排好的第一条 APK，不再让用户挑架构包。
            val release = picking.release
            if (release != null) {
                if (release.assets.isEmpty()) {
                    // 这一版一个 APK 都没挂（只发了源码包 / 符号表）：别让人对着空列表点确认。
                    Text(
                        text = noneLabel,
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                // release notes 里的图：最多 3 张缩略图，点开去浏览器看原图。
                if (release.imageUrls.isNotEmpty()) {
                    ReleaseNotesImages(
                        urls = release.imageUrls,
                        onOpen = { url -> platform.openUrl(url) },
                    )
                }
            }

            // 确认下载 + 收起：两颗动作并排，点「收起」就回评论那一格。
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (apk.cachedPath != null) cachedLabel else confirmLabel,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(text = collapseLabel, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }

            // 命中缓存时补一句：为什么这次不用等下 30 MB。
            if (apk.cachedPath != null) {
                Text(
                    text = cachedHint,
                    fontSize = 11.sp,
                    color = scheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * 稳定版那个图标：**盾牌 + 白勾**（照参考图重画，不是勾圈也不是扳手）。
 *
 * 为什么手画：Material 的 core 图标集没有盾牌，`FlGlyphs` 也没有；`checkCircle` 看起来
 * 像"已完成"，不像"稳定/安全"。
 *
 * @param size  图标边长
 * @param tint  盾牌填充色（主色）
 * @param check 勾的颜色：参考图里是白的，画在盾牌上像"镂空"
 */
@Composable
private fun ShieldCheckGlyph(
    size: Dp,
    tint: Color,
    check: Color = Color.White,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.04f)
            cubicTo(w * 0.63f, h * 0.13f, w * 0.77f, h * 0.18f, w * 0.88f, h * 0.20f)
            lineTo(w * 0.88f, h * 0.42f)
            cubicTo(w * 0.88f, h * 0.65f, w * 0.73f, h * 0.84f, w * 0.50f, h * 0.96f)
            cubicTo(w * 0.27f, h * 0.84f, w * 0.12f, h * 0.65f, w * 0.12f, h * 0.42f)
            lineTo(w * 0.12f, h * 0.20f)
            cubicTo(w * 0.23f, h * 0.18f, w * 0.37f, h * 0.13f, w * 0.50f, h * 0.04f)
            close()
        }
        drawPath(shield, tint)
        val tick = Path().apply {
            moveTo(w * 0.30f, h * 0.46f)
            lineTo(w * 0.43f, h * 0.59f)
            lineTo(w * 0.71f, h * 0.32f)
        }
        drawPath(
            path = tick,
            color = check,
            style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * 开发版那个图标：**烧瓶**（Erlenmeyer 瓶，照参考图重画）。
 *
 * 瓶口一条横杠、细颈、下面张开的瓶身与圆底；整只填充主色，和盾牌同一档粗细，
 * 两张卡的图标因此看起来是一套。
 */
@Composable
private fun FlaskGlyph(size: Dp, tint: Color) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val flask = Path().apply {
            // 瓶口：一条比颈宽的横杠
            moveTo(w * 0.34f, h * 0.08f)
            lineTo(w * 0.66f, h * 0.08f)
            lineTo(w * 0.66f, h * 0.16f)
            lineTo(w * 0.60f, h * 0.16f)
            // 右颈
            lineTo(w * 0.60f, h * 0.38f)
            // 瓶身右侧张开
            lineTo(w * 0.87f, h * 0.80f)
            quadraticBezierTo(w * 0.93f, h * 0.94f, w * 0.79f, h * 0.94f)
            // 圆底
            lineTo(w * 0.21f, h * 0.94f)
            quadraticBezierTo(w * 0.07f, h * 0.94f, w * 0.13f, h * 0.80f)
            // 左侧收回颈
            lineTo(w * 0.40f, h * 0.38f)
            lineTo(w * 0.40f, h * 0.16f)
            lineTo(w * 0.34f, h * 0.16f)
            close()
        }
        drawPath(flask, tint)
    }
}

/**
 * 版本列表**收起时**最多摆这么多版：这块本身是 `LazyColumn` 的第 0 项，十几版一次铺开会把按钮
 * 顶到屏幕外。多的收起来，由「显示全部 N 个版本」按需摊开。
 */
private const val APK_RELEASE_PICKER_MAX = 3

/**
 * 版本：上面两格通道（稳定版 / 开发版），下面列这一格的版本。
 *
 * 为什么分两格：混在一个列表里，人会以为自己在装稳定版，却点到了 `-dev` 那一行——"正式版还是
 * 预发布"那半句小字谁也不会逐行读。分开之后每一格只回答一个问题，列表也短了一半。
 *
 * 默认落在稳定版那一格、选最新的正式版（见 [RecommendApkBox] 的 `start`）。超过
 * [APK_RELEASE_PICKER_MAX] 版时末尾给一个「显示全部 N 个版本 / 收起」，展开状态由调用方持有
 * （[ApkFlow.VersionPick.showAllReleases]）：滚走再回来仍然摊着。
 *
 * @param enabled 有东西正在下载 / 安装时为 false：整块变淡但仍然在——它说的是"现在不能换"，不是"没有版本"。
 */
@Composable
private fun ReleasePicker(
    picked: ApkFlow.VersionPick,
    enabled: Boolean,
    onChannelChange: (ApkChannel) -> Unit,
    onSelect: (GithubRelease) -> Unit,
    onToggleShowAll: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val list = picked.channelReleases
    val stableCount = picked.releases.count { !isDevRelease(it) }
    val devCount = picked.releases.count { isDevRelease(it) }
    val shown = if (picked.showAllReleases) list else list.take(APK_RELEASE_PICKER_MAX)

    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // 两格靠左、挨着排在一起：它们就是这一块的小标题，不再单独写一行「版本」。
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChannelChip(
                label = stringResource(Res.string.recommend_apk_channel_stable),
                count = stableCount,
                selected = picked.channel == ApkChannel.STABLE,
                enabled = enabled,
                onClick = { onChannelChange(ApkChannel.STABLE) },
            )
            Spacer(modifier = Modifier.width(6.dp))
            ChannelChip(
                label = stringResource(Res.string.recommend_apk_channel_dev),
                count = devCount,
                selected = picked.channel == ApkChannel.DEVELOPMENT,
                enabled = enabled,
                onClick = { onChannelChange(ApkChannel.DEVELOPMENT) },
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (list.isEmpty()) {
            // 这一格一条都没有：说清楚是"这个通道没有版本"，不是"查不到"——上面的数字已经写着了。
            Text(
                text = stringResource(Res.string.recommend_apk_channel_empty),
                fontSize = 10.sp,
                color = scheme.onSurfaceVariant,
            )
        } else {
            shown.forEach { release ->
                ReleaseRow(
                    release = release,
                    selected = release.tag == picked.selectedTag,
                    enabled = enabled,
                    onClick = { onSelect(release) },
                )
            }
            if (list.size > APK_RELEASE_PICKER_MAX) {
                TextButton(
                    onClick = onToggleShowAll,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(
                        text = if (picked.showAllReleases) {
                            stringResource(Res.string.recommend_apk_hide_all_versions)
                        } else {
                            stringResource(Res.string.recommend_apk_show_all_versions, list.size)
                        },
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

/**
 * 通道那一格：只有两种，所以是两颗小 chip，不用整条分段控件——那控件 38dp 高，这一行还放不下别的。
 * 这一格没有版本时淡一点，但**仍然点得动**：切过去会看到「这个通道还没有版本」，
 * 比一个按不动的灰块更清楚它为什么没东西。
 */
@Composable
private fun ChannelChip(
    label: String,
    count: Int,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .alpha(if (count > 0) 1f else 0.55f)
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = count.toString(),
                fontSize = 9.sp,
                color = if (selected) scheme.onPrimary.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * 版本列表里的一行：圆点 + tag（一行截断）+ 一行小字（相对时间 · 安装包数量 · 适配本机）。
 *
 * 类型（正式版 / 预发布）不在这里写了：上面那两格已经决定了看的是哪一条通道，逐行再标一遍是噪音。
 * 相对时间取不到（`publishedAt` 是空串 / 解析不了）就整段省掉，不写"未知"。
 *
 * @param enabled 只在"有东西在跑"时为 false：整行变淡，但仍然看得出选的是哪一版。
 */
@Composable
private fun ReleaseRow(
    release: GithubRelease,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val assetsLabel = stringResource(Res.string.recommend_apk_version_assets, release.assets.size)
    val fitsLabel = stringResource(Res.string.recommend_apk_asset_compatible)
    // 这一版里至少有一个包装得上这台机器才标「适配本机」：整版都不适配时标了等于骗人。
    val fits = release.assets.any { it.compatible }
    val age = releaseAgeLabel(release.publishedAt)
    val meta = buildList {
        if (age != null) add(age)
        add(assetsLabel)
        if (fits) add(fitsLabel)
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            // 选中那一行铺一层容器色（与资产列表同一个做法）：只有小圆点的话，一屏几行看下来
            // 不知道该看哪。
            .background(
                if (selected) scheme.secondaryContainer.copy(alpha = 0.55f) else Color.Transparent,
            )
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AssetRadio(selected = selected)
        Spacer(modifier = Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = release.tag,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                // 一行截断：`v1.2.3-rc1-nightly-20261130` 这种 tag 换行会把整列顶得高低不齐。
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                fontSize = 10.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * release notes 里最多画几张缩略图。3 张：再多人也不会往下翻，反正点开就是浏览器。
 */
private const val APK_NOTES_IMAGE_MAX = 3

/** release notes 缩略图的圆角，与正文图 / 方图墙同一档 8dp。 */
private val NotesImageShape = RoundedCornerShape(8.dp)

/**
 * 所选版本的 release notes 图：最多 [APK_NOTES_IMAGE_MAX] 张，一张一行、铺满内容宽、16:9 裁切。
 *
 * 图片加载直接用项目里现成的那一套——`PostImageCache`（`ui/component/PostImage.kt`：Ktor 取字节 +
 * `decodeToImageBitmap()` 解码 + 内存缓存，正文图与聊天图走的就是它），不在这里另写一套网络加载。
 * 复用它的另一个好处是同一张图在帖子正文里出现过时这里是缓存命中，不再下一次。
 *
 * 点一下**去浏览器看原图**（`platform.openUrl`），不是进全屏查看器：release notes 的图往往是长截图，
 * 这一格只承担"这一版附了图"的信息，看细节交给浏览器。加载失败的那一格也照样可点——同一张图在
 * 浏览器里是打得开的。
 *
 * 最下面那行小字（`recommend_apk_notes_images`）**不可点**：它只是说明"有几张图"，动作在图上。
 */
@Composable
private fun ReleaseNotesImages(urls: List<String>, onOpen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shown = urls.map { it.trim() }.filter { it.isNotEmpty() }.take(APK_NOTES_IMAGE_MAX)
    if (shown.isEmpty()) return
    val note = stringResource(Res.string.recommend_apk_notes_images, urls.size)
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        shown.forEach { url ->
            ReleaseNotesImage(url = url, onClickLabel = note, onOpen = { onOpen(url) })
        }
        Text(
            text = note,
            fontSize = 10.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

/**
 * 一张 release notes 缩略图：16:9、`Crop` 裁切、圆角 8dp，加载中 / 失败都留同一块灰底。
 *
 * 三态与正文图（`PostImage`）同源：没到 → 灰底 + 「加载中…」；到了 → 铺满裁切；失败 → 灰底 +
 * 「图片加载失败」，点下去仍然能去浏览器看。
 */
@Composable
private fun ReleaseNotesImage(url: String, onClickLabel: String, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        // 先看缓存：同一张图在正文 / 聊天里已经解过就直接拿来画，不再下一次网络。
        val cached = PostImageCache.get(url)
        if (cached != null) {
            bitmap = cached
            failed = false
            return@LaunchedEffect
        }
        bitmap = null
        failed = false
        val decoded = PostImageCache.load(url)
        bitmap = decoded
        failed = decoded == null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 高度按 16:9 定死：图还没到时也占住位置，下面那行小字不会在加载完成时往上跳。
            .aspectRatio(16f / 9f)
            .clip(NotesImageShape)
            .background(scheme.surfaceContainerHigh)
            .clickable(onClickLabel = onClickLabel, onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = if (failed) {
                        stringResource(Res.string.rd_image_failed)
                    } else {
                        stringResource(Res.string.rd_loading_short)
                    },
                fontSize = 10.sp,
                color = scheme.outline,
            )
        }
    }
}

/**
 * 资源列表**收起时**最多摆这么多条：这块本身是 `LazyColumn` 的第 0 项，里面再套一层滚动条是滚动嵌套
 * （手指往上一划，分不清该滚哪个）。多的那几条收起来，由「显示全部 N 个资源」按需摊开。
 */
private const val APK_ASSET_PICKER_MAX = 6

/**
 * 一条 release 的资源列表，内联画在「确认下载」按钮下面——不是弹窗。
 *
 * 为什么摊在页面上：这一页本来就是"要不要装它"的答案页，装哪一份也是答案的一部分；弹一层遮罩
 * 会挡住下面那条评论，关掉之后又得重新点一遍才想得起来刚才选的是哪个。
 *
 * 每一行说四件事：选没选（圆点）、叫什么（文件名，一行截断）、多大、给哪个架构（认不出就不写）。
 * **装不上的行整行变淡但仍然可选**：有人就是要下给别的设备 / 留着存档，拦着不让选只是把路堵死。
 * 本机能装的那几行后面跟一句「适配本机」，那是"不用想，选这个"的提示，不是禁选的理由。
 *
 * 默认选中第一条：数据层按"本机优先"排好序，第一条就是它替这台机器挑的那一个（见
 * `githubAssetsOf`），所以大多数人什么都不用点，直接按「确认下载」。
 *
 * 超过 [APK_ASSET_PICKER_MAX] 条时列表末尾给一个「显示全部 N 个资源」/「收起」的按钮，
 * 展开状态由调用方持有（[ApkSlot.showAllAssets]）：滚走再回来仍然摊着，不会莫名其妙收回去。
 * 展开时就是 `forEach` 直接铺——这里**不能**换成 `LazyColumn`，外层已经是 `LazyColumn`。
 *
 * 列表永远说的是**当前选中的那一版**（[tag] / [prerelease] / [assets] 都由调用方从
 * [ApkFlow.VersionPick] 里取出来）：换版本就是换这一整份，不留上一次的残留。
 *
 * @param tag 所选版本的 tag（标题上要写是哪个版本）。
 * @param prerelease 所选版本是不是预发布：装的是 alpha 就不能让人以为装的是稳定版。
 * @param assets 所选版本的全部资产（数据层已按"本机优先"排好）。
 * @param selected 选中第几条（`assets` 的下标）。
 * @param showAll 是否已展开全部条目（状态在调用方）。
 * @param onToggleShowAll 点「显示全部 / 收起」时调用。
 * @param onSelect 点中第几条（下标是 `assets` 的下标，不是可见列表的下标）。
 */
@Composable
private fun ApkAssetPicker(
    tag: String,
    prerelease: Boolean,
    assets: List<GithubAsset>,
    selected: Int,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val stableLabel = stringResource(Res.string.recommend_apk_version_stable)
    val prereleaseLabel = stringResource(Res.string.recommend_apk_version_prerelease)
    val hint = stringResource(Res.string.recommend_apk_assets_hint)
    val compatibleLabel = stringResource(Res.string.recommend_apk_asset_compatible)
    // 收起时只摆前 N 条；展开时全列。两种状态下都保留下标：`take` 不改变前 N 条的下标顺序，
    // 展开后就是 `assets` 本身，所以 `onSelect(index)` 在两种状态下都直接用同一个下标。
    val shown = if (showAll) assets else assets.take(APK_ASSET_PICKER_MAX)
    val canToggle = assets.size > APK_ASSET_PICKER_MAX

    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        // 标题：哪一版、是正式版还是预发布。预发布必须说出来——装的是 alpha 就不能让人
        // 以为装的是稳定版（与版本列表那一行的类型标签同一个理由）。
        Text(
            text = "〔" + (if (prerelease) prereleaseLabel else stableLabel) + "〕 " + tag,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
        )
        Text(
            text = hint,
            fontSize = 11.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))
        shown.forEachIndexed { index, asset ->
            val picked = index == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .clip(RoundedCornerShape(8.dp))
                    // 选中那一行铺一层容器色：只有小圆点的话，一屏几行看下来不知道该看哪。
                    .background(
                        if (picked) scheme.secondaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                    )
                    // 装不上的整行变淡，但仍然可点。
                    .alpha(if (asset.compatible) 1f else 0.45f)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssetRadio(selected = picked)
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = asset.name,
                    fontSize = 11.sp,
                    // 文件名一律一行：资产名长得像 `FlClash-dev-0.9.5-android-amd64.apk`，
                    // 换行会把下面几行顶得高低不齐。
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatFileSize(asset.size),
                    fontSize = 10.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
                // 架构认不出来（空串）就不画：一格空比没有更让人犯嘀咕。
                if (asset.abi.isNotBlank()) {
                    Text(
                        text = asset.abi,
                        fontSize = 10.sp,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                if (asset.compatible) {
                    Text(
                        text = compatibleLabel,
                        fontSize = 11.sp,
                        color = scheme.primary,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        if (canToggle) {
            // 原来只是一句「还有 N 个资源，去 Release 页面看」——把人赶出这一页；现在就在页内摊开。
            TextButton(
                onClick = onToggleShowAll,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = if (showAll) {
                        stringResource(Res.string.recommend_apk_hide_all_assets)
                    } else {
                        stringResource(Res.string.recommend_apk_show_all_assets, assets.size)
                    },
                    fontSize = 11.sp,
                )
            }
        }
    }
}

/**
 * 单选圆点：选中是实心圆 + 中间一个底色的小洞，没选中是一圈描边。
 *
 * 用手画的两个同心圆而不是 `RadioButton`：那个控件带 48dp 的最小点击区和它自己的一套动画，摆在
 * 这一行 11sp 的小字旁边会把整行顶得很高；点击本来就在整行上（见上面那个 `Modifier.clickable`），
 * 这里只需要一个"选没选"的标记。
 */
@Composable
private fun AssetRadio(selected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(14.dp)
            .clip(CircleShape)
            // 没选中是描边：外面一圈 outline、里面一圈底色，中间那圈就是"线"。
            .background(if (selected) scheme.primary else scheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) 6.dp else 11.dp)
                .clip(CircleShape)
                .background(scheme.surface),
        )
    }
}

/**
 * 按钮下面那一行：下载进度 / 安装阶段 / 失败原因 / 装上的版本，装上了还带一个「打开」。
 *
 * 失败照原话说，不翻译、不加前缀：`INSTALL_FAILED_UPDATE_INCOMPATIBLE` 这种原文才搜得到，
 * 也只有它说清了"该先卸载"。
 *
 * @param onOpen 装完之后点「打开」：参数是这次装上的包名（[ApkFlow.Done.packageName]）。
 */
@Composable
private fun ApkFlowStatus(flow: ApkFlow, onOpen: (String) -> Unit = {}, onCancel: (() -> Unit)? = null) {
    // 查版本列表的进度写在按钮上（「查询中…」），这一行只在真的有进度 / 结果时才出现；
    // 版本列表摊开时（[ApkFlow.VersionPick]）也一样——那时候屏幕上是那份列表，不是进度。
    if (flow is ApkFlow.Idle || flow is ApkFlow.Looking || flow is ApkFlow.VersionPick) return
    val scheme = MaterialTheme.colorScheme
    var text = ""
    var color = scheme.primary
    var bar: Float? = null
    var showsBar = false
    when (flow) {
        ApkFlow.Idle, ApkFlow.Looking, is ApkFlow.VersionPick -> Unit
        is ApkFlow.Downloading -> {
            // 百分比在代码里拼：资源里写 `%%` 在 Compose 的格式化器里不会转义（AGENTS.md 12.2）。
            // 每段都只在自己说得清的时候出现：不知道总长就不写百分比、不写剩余时间，
            // 速度还测不出来就只写已收字节——数字越少越可信。
            val parts = mutableListOf<String>()
            parts += flow.source.ifBlank { stringResource(Res.string.rd_testing_routes) }
            if (flow.percent != null && flow.total > 0) parts += "${flow.percent}%"
            parts += if (flow.total > 0) {
                "${formatFileSize(flow.received)} / ${formatFileSize(flow.total)}"
            } else {
                formatFileSize(flow.received)
            }
            val speed = flow.speedBytesPerSecond
            if (speed > 0.0) {
                // 速度用同一把尺子量"每秒多少字节"：`formatFileSize` 的输出 + `/s` 就是 MB/s。
                parts += stringResource(Res.string.recommend_apk_speed, formatFileSize(speed.toLong()))
                if (flow.total > 0) {
                    val leftSeconds = (flow.total - flow.received).coerceAtLeast(0L) / speed
                    parts += if (leftSeconds < 1.0) {
                        stringResource(Res.string.recommend_apk_almost)
                    } else {
                        stringResource(
                            Res.string.recommend_apk_remaining,
                            durationText(leftSeconds.toLong()),
                        )
                    }
                }
            }
            text = parts.joinToString(" · ")
            bar = flow.percent?.div(100f)
            showsBar = true
        }
        is ApkFlow.Installing -> {
            // 有整体百分比就写出来（`安装中 · 63%`），没有就只留阶段 + 省略号（`推送安装包…`）。
            text = if (flow.percent != null && flow.overall != null) {
                "${flow.stageLabel} · ${flow.overall}%"
            } else {
                "${flow.stageLabel}…"
            }
            // 条走的是**整体**进度，不是这一步的：`overall/100f` 一路只会往上爬，
            // 不会在切换阶段时往回跳。null 才交给不确定动画。
            bar = flow.overall?.div(100f)
            showsBar = true
        }
        is ApkFlow.Failed -> {
            text = flow.text
            color = scheme.error
        }
        is ApkFlow.HandedOff -> {
            // 中性色：这不是错误，也不是"装好了"，是一句"接下来去哪点"。
            text = stringResource(Res.string.rd_handed_to_installer, flow.installer)
            color = scheme.onSurfaceVariant
        }
        // 装上了这一态单独画：那行 ✓ tag 后面还要跟一个「打开」，它不是一句纯文本。
        is ApkFlow.Done -> Unit
    }
    val done = flow as? ApkFlow.Done
    if (done != null) {
        // ✓ tag 和「打开」同一行：刚装完的人下一件事就是打开它，中间不该隔着一次滚动。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text(text = "✓ ${done.tag}", fontSize = 11.sp, color = color)
            // 包名读不出来（`apkFileInfo` 返回 null）就不画这个按钮：那会是一个点了只能弹一句
            // "打不开"的按钮，不如不画。
            if (done.packageName.isNotBlank()) {
                TextButton(
                    onClick = { onOpen(done.packageName) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.padding(start = 2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.recommend_apk_open),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text(
                text = text,
                fontSize = 11.sp,
                color = color,
                modifier = Modifier.weight(1f),
            )
            if (flow is ApkFlow.Downloading && flow.switchRoute != null) {
                TextButton(onClick = flow.switchRoute, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(stringResource(Res.string.rd_switch_route), fontSize = 12.sp)
                }
            }
            if (flow is ApkFlow.Downloading && onCancel != null) {
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(text = stringResource(Res.string.recommend_apk_cancel), fontSize = 12.sp)
                }
            }
        }
    }
    if (showsBar) {
        Spacer(modifier = Modifier.height(6.dp))
        // 与关于页同一根条（[FlProgressBar]）：`null` 是不确定进度，画那趟来回扫的动画而不是 0%。
        FlProgressBar(progress = bar)
    }
}

/**
 * 安装失败那句话：`InstallAttempt.failure` 里已经是原文（`pm` 说的、运行时说的），照原样用，
 * 只在两种"原文等于没说"的情况下补一句下一步。
 *
 * 1. 签名冲突：装过 F-Droid 那份、或别的签名重打包的那份，`pm` 除了
 *    `INSTALL_FAILED_UPDATE_INCOMPATIBLE` 不会说别的，而人看到的只是一串大写常量。
 * 2. ROM 的安装策略：MIUI / HyperOS 上 `pm install` 被系统拦时会回
 *    `INSTALL_FAILED_USER_RESTRICTED: Invalid apk`（这个后缀最误导——包是好的，是策略拦的），
 *    手机上没有这一句就永远装不上，而人只会以为"这个包坏了"。
 */
private fun installFailureText(
    failure: String,
    unknownText: String,
    incompatibleText: String,
    blockedText: String,
): String {
    val reason = failure.trim().ifEmpty { unknownText }
    val upper = reason.uppercase()
    val next = when {
        "UPDATE_INCOMPATIBLE" in upper || "SIGNATURE" in upper -> incompatibleText
        "USER_RESTRICTED" in upper ->
            blockedText
        else -> null
    }
    return if (next == null) reason else "$reason\n$next"
}

/**
 * 该走哪一步才能装上：只在原文指向一个**用户能改的设置**时给一句话，别的失败原样照说。
 *
 * 单独抽出来是因为它同时要出现在两处：页面里那块状态文字，和装失败时那一声 toast ——
 * toast 是唯一在人切换到别的页面之后还看得见的说法。
 */
private fun installHintOf(failure: String, blockedShort: String, abiText: String): String? {
    val upper = failure.uppercase()
    return when {
        "USER_RESTRICTED" in upper ->
            blockedShort
        "NO_MATCHING_ABIS" in upper -> abiText
        else -> null
    }
}

/**
 * 版本怎么说：有 `versionName` 就用它，空串退到 `versionCode`（显示成 `1234` 这样的数字）。
 *
 * 有些包只写了 `versionCode`，`versionName` 读出来是空串；那时宁可写一个数字，也不能在
 * 「更新 X → Y」里留一格空白——那句话本来就是给人看"从哪一版到哪一版"的。
 */
private fun versionText(versionName: String, versionCode: Long): String =
    versionName.trim().ifEmpty { versionCode.toString() }

/**
 * 这次点下去算什么：新装 / 更新 / 重装 / 降级。
 *
 * @param info 那个 APK 里写的身份，读不出来是 null（那时返回 null：不知道该和谁比）。
 * @param local 本机装着的那一份，没装是 null。
 *
 * 只比 `versionCode`：那是 Android 自己用来比较新旧的那个数。`versionName` 是给人看的，
 * `1.0` 与 `1.0.1` 用字符串比大小会得出相反的结论（本文件上面那个 [sameVersionAs] 是另一件事：
 * 它比的是"本机装的这个和最新 release 是不是同一版"，用的是 tag 里的数字）。
 */
private fun planOf(info: ApkFileInfo?, local: InstalledApp?): ApkPlan? {
    if (info == null) return null
    val incoming = versionText(info.versionName, info.versionCode)
    if (local == null) return ApkPlan.Install(incoming)
    val mine = versionText(local.versionName, local.versionCode)
    return when {
        local.versionCode < info.versionCode -> ApkPlan.Update(mine, incoming)
        local.versionCode > info.versionCode -> ApkPlan.Downgrade(mine, incoming)
        else -> ApkPlan.Reinstall(incoming)
    }
}

/** 判定那一行的说法：四句话都在资源里（`values/` 是英文兜底，`values-zh-rCN/` 是中文）。 */
@Composable
private fun planLabel(plan: ApkPlan): String = when (plan) {
    is ApkPlan.Install -> stringResource(Res.string.recommend_apk_plan_install, plan.incoming)
    is ApkPlan.Update -> stringResource(Res.string.recommend_apk_plan_update, plan.from, plan.to)
    is ApkPlan.Reinstall -> stringResource(Res.string.recommend_apk_plan_reinstall, plan.version)
    is ApkPlan.Downgrade -> stringResource(Res.string.recommend_apk_plan_downgrade, plan.from, plan.to)
}

/** 测速的平滑系数：每份新采样占三成，数字跟着动但不会一格一格乱跳。 */
private const val SPEED_ALPHA = 0.3
/** 两次回调之间短于这个毫秒数就不算速度：除出来的全是噪声（回调可能连着来好几下）。 */
private const val SPEED_SAMPLE_MS = 120L

/**
 * 把一个安装阶段折算成 0–100 的整体进度。
 *
 * 分段：准备 0–5、推送到临时目录 5–30、分块推送 30–70、`pm install` 70–95、root 兜底 95–100。
 * 只有 [InstallStage.PUSHING] 有真实百分比，其余三段取自己那一段的**起点**：那是"至少走到这儿了"，
 * 而且四段拼起来单调不减（PUSHING 的 100% 正好落在 INSTALLING 的起点 70%）。
 * 不取终点是刻意的——写 95% 然后卡住，看起来像"马上就好"，等的人会一直等下去。
 */
private fun overallProgress(stage: InstallStage, percent: Int?): Int? = when (stage) {
    // 前两步量不出进度：给 0 / 5 就是让进度条定格在一格不动，看着像卡住。null → 不确定动画。
    InstallStage.PREPARING -> null
    InstallStage.STAGING -> null
    InstallStage.PUSHING -> 30 + ((percent ?: 0).coerceIn(0, 100) * 40) / 100
    InstallStage.INSTALLING -> 70
    InstallStage.ROOT -> 95
}

/**
 * 从 "v1.2.3" / "1.2.3-beta" / "v1.2.3-N1A14Lite" 里取 1、2、3；取不到返回空表。
 *
 * 只认**第一段**连续的数字加小数点（`\d+(\.\d+)*`）：后面那些 `N1A14Lite`、`beta`、`-rc2` 是标签的
 * 装饰，不是版本号的一部分，把它们算进来会让「v1.2.3」和「v1.2.3-N1A14Lite」永远对不上。
 * 取不到（`nightly`、空串）就是空表——调用方据此"不做判断"。
 */
private fun versionNumbers(text: String): List<Int> {
    val head = Regex("""\d+(?:\.\d+)*""").find(text)?.value ?: return emptyList()
    return head.split('.').mapNotNull { it.toIntOrNull() }
}

/**
 * 本机装的那个版本和最新 release 是不是**同一个**版本。
 *
 * 判据（宁可多下一次，也不把人拦在更新外面）：
 *  - 两边都取得到数字、**段数相同**、且每一位都相同 → 同一个版本（`v1.2.3` 与 `1.2.3`、
 *    `v1.2.3-N1A14Lite` 与 `1.2.3` 都算）；
 *  - 段数不同就是不同：`1.7` 与 `1.7.5` 前两段一样，但后者明显是新的；
 *  - 任一边取不到数字 → 不做判断（返回 false，人自己看那两个版本号）。
 */
private fun sameVersionAs(installedVersion: String, latestTag: String): Boolean {
    val mine = versionNumbers(installedVersion)
    val his = versionNumbers(latestTag)
    if (mine.isEmpty() || his.isEmpty()) return false
    if (mine.size != his.size) return false
    return mine.indices.all { mine[it] == his[it] }
}

/**
 * 最新版 [latestTag] 是不是比本机 [localVersion] 更新。
 *
 * 返回 `true` 有新版、`false` 本机不比它旧、`null` **比不出来**（任一边取不到数字版本，
 * 例如 `nightly` 这种 tag）——比不出来就只把两个版本号并列摆出来，不替人下结论。
 *
 * 与 [sameVersionAs] 的分工：那个回答"是不是同一版"（段数不同就算不同），这个回答"谁更新"
 * （段数不同就补齐 0 再逐段比，所以 `1.7` 与 `1.7.0` 算一样新，`1.7` 比 `1.7.5` 旧）。
 * `1.10.0` 与 `1.9.0` 也是按数字比 10 > 9，不是按字符串比。
 */
private fun newerThan(latestTag: String, localVersion: String): Boolean? {
    val his = versionNumbers(latestTag)
    val mine = versionNumbers(localVersion)
    if (his.isEmpty() || mine.isEmpty()) return null
    for (segment in 0 until maxOf(his.size, mine.size)) {
        // 缺的那几段按 0 算：`1.7` 就是 `1.7.0`，不至于因为段数不同就判成"不一样"。
        val theirs = his.getOrElse(segment) { 0 }
        val ours = mine.getOrElse(segment) { 0 }
        if (theirs != ours) return theirs > ours
    }
    return false
}

/**
 * 一条 release 是多久以前发的：`刚刚` / `12 分钟前` / `3 小时前` / `2 天前` / `3 个月前` / `2 年前`。
 *
 * 为什么不直接用本仓现成的那两个：`relativeStamp` 会把"昨天"写成 `昨天 18:30`（日历说法，
 * 版本列表要的是"隔了多久"，绝对时间一律不写），`dataAgeLabel` 只到"天"。
 *
 * 取不到时间（`publishedAt` 是空串 / 解析不了）返回 null，调用方把这一段整个省掉——不写"未知"。
 */
@OptIn(ExperimentalTime::class)
@Composable
private fun releaseAgeLabel(publishedAt: String): String? {
    val at = BeijingTime.instantOf(publishedAt) ?: return null
    // 用本机时钟算差值：发布时刻是服务端的一个瞬间，界面只关心"隔了多久"。
    val elapsedMillis = currentTimeMillis() - at.toEpochMilliseconds()
    // 设备时钟比服务器慢一点时会算出负数：当"刚刚"，不写"负 3 分钟前"。
    if (elapsedMillis < 60_000L) return stringResource(Res.string.rd_time_just_now)
    val minutes = elapsedMillis / 60_000L
    if (minutes < 60L) return stringResource(Res.string.rd_time_minutes, minutes)
    val hours = minutes / 60L
    if (hours < 24L) return stringResource(Res.string.rd_time_hours, hours)
    val days = hours / 24L
    if (days < 30L) return stringResource(Res.string.rd_time_days, days)
    if (days < 365L) return stringResource(Res.string.rd_time_months, days / 30L)
    return stringResource(Res.string.rd_time_years, days / 365L)
}

/**
 * 剩余时间的短说法：`18 秒` / `1 分 40 秒`（英文界面是 `18 s` / `1 min 40 s`）。
 *
 * 过 60 秒就走分 + 秒，而不是「剩 100 秒」——三位数的秒没人换算得过来。单位走资源而不是写死在
 * 这里：`values/` 是英文兜底，硬写「秒」会让英文界面出现中英混排。
 */
@Composable
private fun durationText(seconds: Long): String =
    if (seconds < 60L) {
        stringResource(Res.string.recommend_apk_seconds, seconds.toInt())
    } else {
        stringResource(
            Res.string.recommend_apk_minutes,
            (seconds / 60L).toInt(),
            (seconds % 60L).toInt(),
        )
    }
