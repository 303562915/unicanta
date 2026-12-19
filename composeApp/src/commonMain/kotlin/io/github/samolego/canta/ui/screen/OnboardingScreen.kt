package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.core.PrivilegeStatus
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.accept
import io.github.samolego.canta.generated.resources.app_icon
import io.github.samolego.canta.generated.resources.contribute
import io.github.samolego.canta.generated.resources.exit
import io.github.samolego.canta.generated.resources.ob_root_body
import io.github.samolego.canta.generated.resources.ob_root_yes
import io.github.samolego.canta.generated.resources.onboarding_about_repo_title
import io.github.samolego.canta.generated.resources.onboarding_about_tile_chinese_body
import io.github.samolego.canta.generated.resources.onboarding_about_tile_chinese_title
import io.github.samolego.canta.generated.resources.onboarding_about_tile_rescue_body
import io.github.samolego.canta.generated.resources.onboarding_about_tile_rescue_title
import io.github.samolego.canta.generated.resources.onboarding_about_tile_root_body
import io.github.samolego.canta.generated.resources.onboarding_about_tile_root_title
import io.github.samolego.canta.generated.resources.onboarding_about_tile_rules_body
import io.github.samolego.canta.generated.resources.onboarding_about_tile_rules_title
import io.github.samolego.canta.generated.resources.onboarding_back
import io.github.samolego.canta.generated.resources.onboarding_badges_title
import io.github.samolego.canta.generated.resources.onboarding_change_later
import io.github.samolego.canta.generated.resources.onboarding_change_title
import io.github.samolego.canta.generated.resources.onboarding_contribute_subtitle
import io.github.samolego.canta.generated.resources.onboarding_contribute_title
import io.github.samolego.canta.generated.resources.onboarding_dont_share
import io.github.samolego.canta.generated.resources.onboarding_ip_note
import io.github.samolego.canta.generated.resources.onboarding_ip_title
import io.github.samolego.canta.generated.resources.onboarding_never_sent
import io.github.samolego.canta.generated.resources.onboarding_never_sent_title
import io.github.samolego.canta.generated.resources.onboarding_next
import io.github.samolego.canta.generated.resources.onboarding_network_cf_checking
import io.github.samolego.canta.generated.resources.onboarding_network_recheck
import io.github.samolego.canta.generated.resources.onboarding_network_vpn_on
import io.github.samolego.canta.generated.resources.onboarding_opt_out_note
import io.github.samolego.canta.generated.resources.onboarding_origin_step1_body
import io.github.samolego.canta.generated.resources.onboarding_origin_step1_title
import io.github.samolego.canta.generated.resources.onboarding_origin_step2_body
import io.github.samolego.canta.generated.resources.onboarding_origin_step2_title
import io.github.samolego.canta.generated.resources.onboarding_origin_step3_body
import io.github.samolego.canta.generated.resources.onboarding_origin_step3_title
import io.github.samolego.canta.generated.resources.onboarding_privilege_detect
import io.github.samolego.canta.generated.resources.onboarding_privilege_grant
import io.github.samolego.canta.generated.resources.onboarding_privilege_recommended
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_active
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_not_authorized
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_not_available
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_not_running
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_root_active
import io.github.samolego.canta.generated.resources.onboarding_privilege_state_root_pending
import io.github.samolego.canta.generated.resources.onboarding_read_readme
import io.github.samolego.canta.generated.resources.onboarding_setup_dhizuku_body
import io.github.samolego.canta.generated.resources.onboarding_setup_dhizuku_title
import io.github.samolego.canta.generated.resources.onboarding_setup_download
import io.github.samolego.canta.generated.resources.onboarding_setup_download_shizuku
import io.github.samolego.canta.generated.resources.onboarding_setup_download_stellar
import io.github.samolego.canta.generated.resources.onboarding_setup_installed
import io.github.samolego.canta.generated.resources.onboarding_setup_japan
import io.github.samolego.canta.generated.resources.onboarding_setup_japan_note
import io.github.samolego.canta.generated.resources.onboarding_setup_legend_info
import io.github.samolego.canta.generated.resources.onboarding_setup_legend_missing
import io.github.samolego.canta.generated.resources.onboarding_setup_legend_ok
import io.github.samolego.canta.generated.resources.onboarding_setup_network
import io.github.samolego.canta.generated.resources.onboarding_setup_note
import io.github.samolego.canta.generated.resources.onboarding_setup_phone
import io.github.samolego.canta.generated.resources.onboarding_setup_privilege
import io.github.samolego.canta.generated.resources.onboarding_setup_proxy
import io.github.samolego.canta.generated.resources.onboarding_setup_runtime_body
import io.github.samolego.canta.generated.resources.onboarding_setup_runtime_title
import io.github.samolego.canta.generated.resources.onboarding_setup_subtitle
import io.github.samolego.canta.generated.resources.onboarding_setup_title
import io.github.samolego.canta.generated.resources.onboarding_setup_uninstall
import io.github.samolego.canta.generated.resources.onboarding_setup_vpn_hint
import io.github.samolego.canta.generated.resources.onboarding_shared
import io.github.samolego.canta.generated.resources.onboarding_shared_title
import io.github.samolego.canta.generated.resources.onboarding_start
import io.github.samolego.canta.generated.resources.onboarding_story_subtitle
import io.github.samolego.canta.generated.resources.onboarding_story_title
import io.github.samolego.canta.generated.resources.onboarding_welcome_subtitle
import io.github.samolego.canta.generated.resources.onboarding_welcome_title
import io.github.samolego.canta.generated.resources.privacy_policy
import io.github.samolego.canta.generated.resources.settings_privilege_dhizuku_active
import io.github.samolego.canta.generated.resources.show_whats_sent
import io.github.samolego.canta.generated.resources.vpn_notice_switch_network
import io.github.samolego.canta.ui.component.SettingsChevron
import io.github.samolego.canta.ui.dialog.NoWarrantyContent
import io.github.samolego.canta.ui.dialog.TelemetryPreviewDialog
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.theme.GreenOk
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val REPO_URL = "https://github.com/303562915/unicanta"
private const val README_URL = "$REPO_URL/blob/master/README.md"
private const val PRIVACY_POLICY_URL = "$REPO_URL/blob/master/privacy_policy.md"

/**
 * 图床上同一份安装包的直链：`unicanta/apps/<owner>__<repo>/latest.apk`
 * （由 `.github/workflows/app-mirror.yml` → `tools/mirror-apps.py` 覆盖式写）。
 *
 * 这一页不给 GitHub 项目页：国内网络下那条链路太慢，用户要的是"点一下就能装"，
 * 而不是先学会从 release 列表里挑一个 APK。
 */
private fun mirrorApk(ownerRepo: String): String =
    ImageBed.BASE_URL + "/file/" + ImageBed.ROOT + "/apps/" + ownerRepo + "/latest.apk"

private val STELLAR_APK = mirrorApk("roro2239__Stellar")
private val SHIZUKU_APK = mirrorApk("RikkaApps__Shizuku")
private val DHIZUKU_APK = mirrorApk("iamr0s__Dhizuku")

/** Shizuku's own package: the one whose in-app button starts the service. */
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

/** Widest the onboarding content gets, so it stays readable in a desktop window. */
private val MAX_CONTENT_WIDTH = 560.dp

private const val PAGE_WARRANTY = 0
private const val PAGE_CONTRIBUTE = 1
private const val PAGE_STORY = 2
private const val PAGE_SETUP = 3
private const val PAGE_COUNT = 4

/**
 * First-run flow: the no-warranty disclaimer, the analytics opt-in, one page that says where the
 * project comes from and what this fork added, then the checklist page.
 *
 * The disclaimer can't be skipped: only Accept leads past it, and system back on this start
 * destination just leaves the app. The analytics answer is taken on page two but only written when
 * the last page is done, so the pages after it stay walkable.
 *
 * Page three merges what used to be two read-only pages: "where this project comes from" and "what
 * we built". Only the parts that change a decision stay — the upstream gap, the four things this
 * fork adds, and the repository link.
 *
 * Page four is the checklist: privilege (Stellar / Shizuku, or Dhizuku) and whether the community
 * edge (Cloudflare) is reachable, drawn as one connected graph. **It never gates anything** — every
 * node is a hint, the missing packages are downloaded straight from the image bed (no GitHub detour),
 * and "start" is always enabled: local rules, the app list and removal work without either.
 *
 * @param handler the platform's package handler, asked for [PrivilegeStatus].
 * @param checkReachable 探测社区服务（Cloudflare 边缘）是否可达；不看系统 VPN 网卡。
 * @param onFinish called with whether the user chose to contribute.
 */
@Composable
fun OnboardingScreen(
    platform: CantaPlatform,
    handler: CantaHandler,
    checkReachable: suspend () -> Boolean,
    closeApp: () -> Unit,
    onFinish: (contribute: Boolean) -> Unit,
) {
    var page by rememberSaveable { mutableIntStateOf(PAGE_WARRANTY) }
    // Default is "don't share": page two always sets it before the flow can move on.
    var contribute by rememberSaveable { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxSize(),
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(300)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(300)))
                    .togetherWith(
                        slideOutHorizontally(tween(300)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(200)),
                    )
                    .using(SizeTransform(clip = false))
            },
        ) { current ->
            when (current) {
                PAGE_WARRANTY -> WarrantyPage(closeApp = closeApp, onAccept = { page = PAGE_CONTRIBUTE })
                PAGE_CONTRIBUTE -> ContributePage(
                    platform = platform,
                    onChoose = { choice ->
                        contribute = choice
                        page = PAGE_STORY
                    },
                )
                PAGE_STORY -> StoryPage(
                    platform = platform,
                    onBack = { page = PAGE_CONTRIBUTE },
                    onNext = { page = PAGE_SETUP },
                )
                else -> SetupPage(
                    platform = platform,
                    handler = handler,
                    checkReachable = checkReachable,
                    onBack = { page = PAGE_STORY },
                    onDone = { onFinish(contribute) },
                )
            }
        }
    }
}

/** Scrollable [content] on top, a fixed bottom bar with the dots and the left / right actions. */
@Composable
private fun OnboardingPage(
    pageIndex: Int,
    badge: @Composable () -> Unit,
    title: StringResource,
    subtitle: StringResource,
    negative: @Composable () -> Unit,
    positive: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            badge()
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            content()
        }
        PageDots(current = pageIndex, count = PAGE_COUNT)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            negative()
            positive()
        }
    }
}

/**
 * The flow's two button styles: one filled, one outlined, both the same height with the same
 * 12 dp corner and the same label size, so the pair reads as one control.
 */
@Composable
private fun OnboardingButton(onClick: () -> Unit, primary: Boolean, label: String) {
    val shape = MaterialTheme.shapes.small
    val padding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
    if (primary) {
        Button(onClick = onClick, shape = shape, contentPadding = padding) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(onClick = onClick, shape = shape, contentPadding = padding) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        }
    }
}

/** [icon] in a filled circle, the header of a page. */
@Composable
private fun IconBadge(icon: ImageVector) {
    Box(
        modifier = Modifier.size(80.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun PageDots(current: Int, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val color = if (index == current) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun WarrantyPage(closeApp: () -> Unit, onAccept: () -> Unit) {
    OnboardingPage(
        pageIndex = PAGE_WARRANTY,
        badge = {
            Image(
                painter = painterResource(Res.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)),
            )
        },
        title = Res.string.onboarding_welcome_title,
        subtitle = Res.string.onboarding_welcome_subtitle,
        negative = {
            OnboardingButton(
                onClick = closeApp,
                primary = false,
                label = stringResource(Res.string.exit),
            )
        },
        positive = {
            OnboardingButton(
                onClick = onAccept,
                primary = true,
                label = stringResource(Res.string.accept),
            )
        },
    ) {
        NoWarrantyContent()
    }
}

/**
 * Page two: the analytics opt-in. Both buttons record the answer and move on; the choice is only
 * written to settings by the last page, so the page after this one stays walkable.
 */
@Composable
private fun ContributePage(platform: CantaPlatform, onChoose: (Boolean) -> Unit) {
    var showPreview by rememberSaveable { mutableStateOf(false) }

    // Equal prominence on purpose: neither choice is pre-selected, both are full buttons.
    OnboardingPage(
        pageIndex = PAGE_CONTRIBUTE,
        badge = { IconBadge(Icons.Default.Favorite) },
        title = Res.string.onboarding_contribute_title,
        subtitle = Res.string.onboarding_contribute_subtitle,
        negative = {
            OnboardingButton(
                onClick = { onChoose(false) },
                primary = false,
                label = stringResource(Res.string.onboarding_dont_share),
            )
        },
        positive = {
            OnboardingButton(
                onClick = { onChoose(true) },
                primary = true,
                label = stringResource(Res.string.contribute),
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            InfoRow(Icons.Default.CheckCircle, Res.string.onboarding_shared_title, Res.string.onboarding_shared)
            InfoRow(Icons.Default.Block, Res.string.onboarding_never_sent_title, Res.string.onboarding_never_sent)
            InfoRow(Icons.Default.Lock, Res.string.onboarding_ip_title, Res.string.onboarding_ip_note)
            InfoRow(Icons.Default.Info, Res.string.onboarding_badges_title, Res.string.onboarding_opt_out_note)
            InfoRow(Icons.Default.Settings, Res.string.onboarding_change_title, Res.string.onboarding_change_later)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            TextButton(onClick = { showPreview = true }) { Text(stringResource(Res.string.show_whats_sent)) }
            TextButton(onClick = { platform.openUrl(PRIVACY_POLICY_URL) }) {
                Text(stringResource(Res.string.privacy_policy))
            }
        }
    }

    if (showPreview) TelemetryPreviewDialog(onDismiss = { showPreview = false })
}

/** One step of the origin timeline: a numbered dot, then a title and a line of prose. */
private class TimelineStep(
    val index: String,
    val title: String,
    val body: String,
    val last: Boolean = false,
)

/**
 * Page three, the merge of the old "where it comes from" and "what we built" pages: the upstream
 * gap in three short steps, the four things this fork adds, and the repository link. Everything
 * else (the verify-yourself card, the join card, the chips) is gone — it was read once and never
 * acted on.
 */
@Composable
private fun StoryPage(platform: CantaPlatform, onBack: () -> Unit, onNext: () -> Unit) {
    OnboardingPage(
        pageIndex = PAGE_STORY,
        badge = { IconBadge(Icons.Default.Build) },
        title = Res.string.onboarding_story_title,
        subtitle = Res.string.onboarding_story_subtitle,
        negative = {
            OnboardingButton(
                onClick = onBack,
                primary = false,
                label = stringResource(Res.string.onboarding_back),
            )
        },
        positive = {
            OnboardingButton(
                onClick = onNext,
                primary = true,
                label = stringResource(Res.string.onboarding_next),
            )
        },
    ) {
        Timeline(
            listOf(
                TimelineStep(
                    "1",
                    stringResource(Res.string.onboarding_origin_step1_title),
                    stringResource(Res.string.onboarding_origin_step1_body),
                ),
                TimelineStep(
                    "2",
                    stringResource(Res.string.onboarding_origin_step2_title),
                    stringResource(Res.string.onboarding_origin_step2_body),
                ),
                TimelineStep(
                    "3",
                    stringResource(Res.string.onboarding_origin_step3_title),
                    stringResource(Res.string.onboarding_origin_step3_body),
                    last = true,
                ),
            ),
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FeatureTile(
                Icons.Default.Build,
                Res.string.onboarding_about_tile_root_title,
                Res.string.onboarding_about_tile_root_body,
            )
            FeatureTile(
                Icons.Default.Star,
                Res.string.onboarding_about_tile_rules_title,
                Res.string.onboarding_about_tile_rules_body,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FeatureTile(
                Icons.Default.CheckCircle,
                Res.string.onboarding_about_tile_rescue_title,
                Res.string.onboarding_about_tile_rescue_body,
            )
            FeatureTile(
                Icons.Default.Favorite,
                Res.string.onboarding_about_tile_chinese_title,
                Res.string.onboarding_about_tile_chinese_body,
            )
        }
        Spacer(Modifier.height(14.dp))
        LinkCard(
            icon = Icons.Default.Share,
            title = Res.string.onboarding_about_repo_title,
            subtitle = REPO_URL.removePrefix("https://"),
            onClick = { platform.openUrl(REPO_URL) },
        )
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { platform.openUrl(README_URL) }) {
                Text(stringResource(Res.string.onboarding_read_readme))
            }
        }
    }
}

/** Numbered dots joined by a hairline, the shape of "how we got here". */
@Composable
private fun Timeline(steps: List<TimelineStep>) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        steps.forEach { step ->
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Column(
                    modifier = Modifier.width(30.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .background(scheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = step.index,
                            style = FlText.caption2,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimary,
                        )
                    }
                    if (!step.last) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .width(2.dp)
                                .padding(top = 5.dp)
                                .background(scheme.outlineVariant, RoundedCornerShape(1.dp)),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = if (step.last) 0.dp else 18.dp),
                ) {
                    Text(
                        text = step.title,
                        style = FlText.headline,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = step.body,
                        style = FlText.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** How a node in the checklist graph looks: satisfied, still missing, or merely informative. */
private enum class GraphState { OK, MISSING, INFO }

/** One box in the graph: centre and width in fractions of the canvas, so it scales with the page. */
private class SetupNode(
    val label: String,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val state: GraphState,
)

private val GRAPH_HEIGHT = 190.dp
private val NODE_HEIGHT = 30.dp

/**
 * Page four, the checklist. Two things have to be true before the app can do its job, and neither
 * is required to get in:
 *
 *  * a privileged route — Stellar **or** Shizuku (same API, pick either), or Dhizuku (freeze only);
 *  * a reachable community edge (Cloudflare) — 正常网络直连即可，不再查系统 VPN 网卡；聊天服务仍
 *    在日本。
 *
 * The graph draws those as connected nodes rather than prose, so "either one" and "this one only
 * freezes" are visible at a glance. Missing runtimes are downloaded from the image bed directly:
 * no GitHub page, no hunting for the right APK in a release list.
 */
@Composable
private fun SetupPage(
    platform: CantaPlatform,
    handler: CantaHandler,
    checkReachable: suspend () -> Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    // Re-read on resume: every step happens in another app, and the user comes straight back.
    var status by remember { mutableStateOf(handler.privilegeStatus) }
    var authorized by remember { mutableStateOf(handler.isAuthorized) }
    // null = 正在探测 CF 边缘；true / false = 这一趟的结论。不再用系统 VPN 网卡猜连通性。
    var network by remember { mutableStateOf<Boolean?>(null) }
    var checkingNetwork by remember { mutableStateOf(false) }
    val kind = handler.privilegeKind
    val scope = rememberCoroutineScope()

    fun checkNetwork() {
        if (checkingNetwork) return
        checkingNetwork = true
        scope.launch {
            network = checkReachable()
            checkingNetwork = false
        }
    }

    fun refresh() {
        status = handler.privilegeStatus
        authorized = handler.isAuthorized
        checkNetwork()
    }

    LifecycleResumeEffect(handler) {
        refresh()
        onPauseOrDispose {}
    }

    // "Ready" means an operation can actually run: authorized, or the runtime says ACTIVE.
    val ready = authorized || status == PrivilegeStatus.ACTIVE
    // Root needs no runtime app: the whole install/download half is the wrong instruction for it.
    val rooted = kind == PrivilegeKind.ROOT
    // A rooted phone already has its route, so the two runtime boxes are not "missing" there.
    // Dhizuku is the one exception: it reports ACTIVE without either runtime being installed, and
    // it cannot put a removed app back, so it must not light up the Stellar / Shizuku boxes.
    val runtimeThere = rooted ||
        (kind == PrivilegeKind.SHIZUKU && status != PrivilegeStatus.NOT_AVAILABLE)
    val dhizukuThere = kind == PrivilegeKind.DHIZUKU
    // 只认 CF 边缘答没答话：不看有没有 VPN 网卡（分流、公司网络、普通宽带都能直连）。
    val networkState = when (network) {
        true -> GraphState.OK
        false -> GraphState.MISSING
        null -> GraphState.INFO
    }

    val message = when {
        // Dhizuku grants a narrower thing than a shell, so "this phone is ready" would overpromise:
        // freezing works, and putting an app back is what the Stellar / Shizuku card is for.
        ready && dhizukuThere -> Res.string.settings_privilege_dhizuku_active
        ready -> if (rooted) {
            Res.string.onboarding_privilege_state_root_active
        } else {
            Res.string.onboarding_privilege_state_active
        }
        rooted -> Res.string.onboarding_privilege_state_root_pending
        status == PrivilegeStatus.NOT_AUTHORIZED -> Res.string.onboarding_privilege_state_not_authorized
        status == PrivilegeStatus.NOT_RUNNING -> Res.string.onboarding_privilege_state_not_running
        else -> Res.string.onboarding_privilege_state_not_available
    }

    fun requestGrant() {
        // Root and "granted but not yet allowed" both go through the runtime's own prompt.
        if (status == PrivilegeStatus.NOT_AUTHORIZED || rooted) {
            scope.launch {
                handler.requestAuthorization()
                refresh()
            }
            return
        }
        // Installed but its service is not up: the fix is a button inside that app, so bring it to
        // the front instead of sending the user off to install a second runtime.
        if (status == PrivilegeStatus.NOT_RUNNING && platform.openApp(SHIZUKU_PACKAGE)) return
        // Nothing installed at all: the fix is an APK, and the image bed is the shortest way there.
        platform.openUrl(STELLAR_APK)
    }

    OnboardingPage(
        pageIndex = PAGE_SETUP,
        badge = { IconBadge(if (ready) Icons.Default.CheckCircle else Icons.Default.Lock) },
        title = Res.string.onboarding_setup_title,
        subtitle = Res.string.onboarding_setup_subtitle,
        negative = {
            OnboardingButton(
                onClick = onBack,
                primary = false,
                label = stringResource(Res.string.onboarding_back),
            )
        },
        positive = {
            OnboardingButton(
                onClick = onDone,
                primary = true,
                label = stringResource(Res.string.onboarding_start),
            )
        },
    ) {
        SetupGraph(
            nodes = listOf(
                SetupNode(stringResource(Res.string.onboarding_setup_phone), 0.50f, 0.10f, 0.30f, GraphState.INFO),
                SetupNode(
                    stringResource(Res.string.onboarding_setup_privilege),
                    0.26f,
                    0.34f,
                    0.26f,
                    if (ready) GraphState.OK else GraphState.MISSING,
                ),
                SetupNode(
                    stringResource(Res.string.onboarding_setup_network),
                    0.75f,
                    0.34f,
                    0.26f,
                    networkState,
                ),
                SetupNode(
                    "Stellar",
                    0.10f,
                    0.62f,
                    0.20f,
                    if (runtimeThere) GraphState.OK else GraphState.MISSING,
                ),
                SetupNode(
                    "Shizuku",
                    0.31f,
                    0.62f,
                    0.20f,
                    if (runtimeThere) GraphState.OK else GraphState.MISSING,
                ),
                SetupNode(
                    "Dhizuku",
                    0.51f,
                    0.62f,
                    0.20f,
                    // An alternative route, not a requirement: uninstalled reads as "info", not
                    // "missing", or every Shizuku user would see a red box they never need.
                    if (dhizukuThere) GraphState.OK else GraphState.INFO,
                ),
                SetupNode(
                    stringResource(Res.string.onboarding_setup_uninstall),
                    0.26f,
                    0.88f,
                    0.30f,
                    if (ready) GraphState.OK else GraphState.MISSING,
                ),
                SetupNode(
                    stringResource(Res.string.onboarding_setup_proxy),
                    0.75f,
                    0.62f,
                    0.26f,
                    networkState,
                ),
                SetupNode(
                    stringResource(Res.string.onboarding_setup_japan),
                    0.75f,
                    0.88f,
                    0.28f,
                    networkState,
                ),
            ),
            edges = listOf(
                0 to 1, 0 to 2,
                1 to 3, 1 to 4, 1 to 5,
                3 to 6, 4 to 6, 5 to 6,
                2 to 7, 7 to 8,
            ),
        )
        Spacer(Modifier.height(6.dp))
        GraphLegend()
        Spacer(Modifier.height(14.dp))

        // The live state of the privileged route: one sentence, then the one button that moves the
        // user forward from wherever they are.
        SetupStatusCard(
            ready = ready,
            message = message,
            onGrant = { requestGrant() },
            onDetect = { refresh() },
        )

        Spacer(Modifier.height(14.dp))
        if (rooted) {
            // A rooted phone is done here: no runtime app, no download. Saying so plainly is the
            // point — the cards below would otherwise tell a rooted user to install Shizuku.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FlSurfaceLevel.Card.colorOf(MaterialTheme.colorScheme))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.ob_root_yes),
                    style = FlText.subheadline,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.ob_root_body),
                    style = FlText.caption1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // Declared with the expected type: inside `listOf(a to { ... })` the lambda would infer
            // `() -> Boolean` and the list would stop matching RuntimeCard's parameter.
            val downloadStellar: () -> Unit = { platform.openUrl(STELLAR_APK) }
            val downloadShizuku: () -> Unit = { platform.openUrl(SHIZUKU_APK) }
            val downloadDhizuku: () -> Unit = { platform.openUrl(DHIZUKU_APK) }
            RuntimeCard(
                mark = "Sh",
                title = stringResource(Res.string.onboarding_setup_runtime_title),
                body = Res.string.onboarding_setup_runtime_body,
                installed = runtimeThere,
                recommended = true,
                actions = listOf(
                    stringResource(Res.string.onboarding_setup_download_stellar) to downloadStellar,
                    stringResource(Res.string.onboarding_setup_download_shizuku) to downloadShizuku,
                ),
            )
            Spacer(Modifier.height(10.dp))
            RuntimeCard(
                mark = "Dh",
                title = stringResource(Res.string.onboarding_setup_dhizuku_title),
                body = Res.string.onboarding_setup_dhizuku_body,
                installed = dhizukuThere,
                recommended = false,
                actions = listOf(
                    stringResource(Res.string.onboarding_setup_download) to downloadDhizuku,
                ),
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(
                when {
                    checkingNetwork || network == null -> Res.string.onboarding_network_cf_checking
                    network == true -> Res.string.onboarding_network_vpn_on
                    else -> Res.string.onboarding_setup_vpn_hint
                },
            ),
            style = FlText.footnote,
            color = if (network == true) GreenOk else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OnboardingButton(
                onClick = { checkNetwork() },
                primary = true,
                label = stringResource(Res.string.onboarding_network_recheck),
            )
            OnboardingButton(
                onClick = { platform.openNetworkSettings() },
                primary = false,
                label = stringResource(Res.string.vpn_notice_switch_network),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.onboarding_setup_japan_note),
            style = FlText.caption1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.onboarding_setup_note),
            style = FlText.caption1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The condition graph: boxes joined by lines, drawn with [Canvas] so "either one" reads as a fork
 * instead of a paragraph. Node centres and widths are fractions of the canvas, so the same layout
 * holds from a 320 dp phone to a 560 dp desktop window.
 */
@Composable
private fun SetupGraph(nodes: List<SetupNode>, edges: List<Pair<Int, Int>>) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    // Node colours: green means satisfied, a plain outline means still missing, and the quiet
    // variant is "informational" — the legend right below draws exactly these three.
    val okColor = GreenOk
    val lineColor = scheme.outlineVariant
    val cardColor = FlSurfaceLevel.Card.colorOf(scheme)
    val textColor = scheme.onSurface
    val mutedColor = scheme.onSurfaceVariant
    val labelStyle = remember {
        TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
    }

    Canvas(modifier = Modifier.fillMaxWidth().height(GRAPH_HEIGHT)) {
        val w = size.width
        val h = size.height
        val nh = NODE_HEIGHT.toPx()
        val wire = 1.5.dp.toPx()

        edges.forEach { (fromIndex, toIndex) ->
            val from = nodes[fromIndex]
            val to = nodes[toIndex]
            drawLine(
                color = lineColor,
                start = Offset(from.cx * w, from.cy * h + nh / 2),
                end = Offset(to.cx * w, to.cy * h - nh / 2),
                strokeWidth = wire,
            )
        }

        nodes.forEach { node ->
            val nw = node.w * w
            val boxTopLeft = Offset(node.cx * w - nw / 2, node.cy * h - nh / 2)
            val boxSize = Size(nw, nh)
            val radius = CornerRadius(9.dp.toPx(), 9.dp.toPx())
            drawRoundRect(
                color = if (node.state == GraphState.OK) okColor.copy(alpha = 0.12f) else cardColor,
                topLeft = boxTopLeft,
                size = boxSize,
                cornerRadius = radius,
            )
            drawRoundRect(
                color = when (node.state) {
                    GraphState.OK -> okColor.copy(alpha = 0.55f)
                    GraphState.MISSING -> scheme.outline
                    GraphState.INFO -> lineColor
                },
                topLeft = boxTopLeft,
                size = boxSize,
                cornerRadius = radius,
                style = Stroke(width = 1.dp.toPx()),
            )
            val layout = measurer.measure(
                text = AnnotatedString(node.label),
                style = labelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (nw - 8.dp.toPx()).toInt().coerceAtLeast(1)),
            )
            drawText(
                layout,
                color = if (node.state == GraphState.MISSING) mutedColor else textColor,
                topLeft = Offset(
                    node.cx * w - layout.size.width / 2f,
                    node.cy * h - layout.size.height / 2f,
                ),
            )
        }
    }
}

/** What the three node colours mean, in one row right under the graph. */
@Composable
private fun GraphLegend() {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem(GreenOk, stringResource(Res.string.onboarding_setup_legend_ok))
        LegendItem(scheme.outline, stringResource(Res.string.onboarding_setup_legend_missing))
        LegendItem(scheme.outlineVariant, stringResource(Res.string.onboarding_setup_legend_info))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        Text(
            text = label,
            style = FlText.caption2,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The live state of the privileged route: a coloured dot, one sentence, the one button that helps. */
@Composable
private fun SetupStatusCard(
    ready: Boolean,
    message: StringResource,
    onGrant: () -> Unit,
    onDetect: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (ready) scheme.primaryContainer else FlSurfaceLevel.Card.colorOf(scheme))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(if (ready) GreenOk else scheme.primary, CircleShape),
            )
            Text(
                text = stringResource(message),
                style = FlText.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = if (ready) scheme.onPrimaryContainer else scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        if (!ready) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OnboardingButton(
                    onClick = onGrant,
                    primary = true,
                    label = stringResource(Res.string.onboarding_privilege_grant),
                )
                OnboardingButton(
                    onClick = onDetect,
                    primary = false,
                    label = stringResource(Res.string.onboarding_privilege_detect),
                )
            }
        }
    }
}

/**
 * One runtime block: a mark, a name with its state, one line of prose, and the download buttons.
 * The buttons open the image-bed APK directly — the user is installing something, not browsing a
 * project page.
 */
@Composable
private fun RuntimeCard(
    mark: String,
    title: String,
    body: StringResource,
    installed: Boolean,
    recommended: Boolean,
    actions: List<Pair<String, () -> Unit>>,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (recommended) scheme.primary.copy(alpha = 0.06f) else FlSurfaceLevel.Card.colorOf(scheme)
            )
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(30.dp).background(scheme.primary, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = mark,
                    style = FlText.subheadline,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimary,
                )
            }
            Text(
                text = title,
                style = FlText.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            if (installed) {
                Chip(
                    text = stringResource(Res.string.onboarding_setup_installed),
                    container = GreenOk.copy(alpha = 0.14f),
                    content = GreenOk,
                )
            } else if (recommended) {
                Chip(
                    text = stringResource(Res.string.onboarding_privilege_recommended),
                    container = scheme.primary.copy(alpha = 0.14f),
                    content = scheme.primary,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(body),
            style = FlText.caption1,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.forEach { (label, onClick) ->
                OutlinedButton(
                    onClick = onClick,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(text = label, style = FlText.caption1, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** One of the four squares on the story page: a tinted glyph, a two-word title, one line under it. */
@Composable
private fun RowScope.FeatureTile(icon: ImageVector, title: StringResource, body: StringResource) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .padding(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(scheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = scheme.primary,
            )
        }
        Spacer(modifier = Modifier.height(9.dp))
        Text(
            text = stringResource(title),
            style = FlText.subheadline,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = stringResource(body),
            style = FlText.caption1,
            color = scheme.onSurfaceVariant,
        )
    }
}

/** A full-width tappable card: glyph, title, the thing it points at, and a chevron. */
@Composable
private fun LinkCard(icon: ImageVector, title: StringResource, subtitle: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(scheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(title),
                style = FlText.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = subtitle,
                style = FlText.caption1,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SettingsChevron()
    }
}

/** A small pill of text, the only rounded-to-7dp shape in the flow. */
@Composable
private fun Chip(text: String, container: Color, content: Color) {
    Text(
        text = text,
        style = FlText.caption1,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(container)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
private fun InfoRow(
    icon: ImageVector,
    title: StringResource,
    body: StringResource,
    vararg args: Any,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Column {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(body, *args),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
