package io.github.samolego.canta.ui.fl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.update_progress_downloading
import io.github.samolego.canta.generated.resources.update_progress_installing
import io.github.samolego.canta.ui.update.UpdateProgress
import io.github.samolego.canta.ui.update.downloadSourceLabel
import io.github.samolego.canta.ui.screen.formatDownloadSpeed
import org.jetbrains.compose.resources.stringResource

/** The height of the bar's content, below the status bar. */
val FlTopBarHeight: Dp = 56.dp

/**
 * The height of the bar on pages that float it over their own content: slimmer, so the page's
 * first card starts just under the status bar instead of a full band below it.
 */
val FlTopBarCompactHeight: Dp = 54.dp

/** Where a bar button starts, and how far the last one stays from the edge. */
private val BarInset = 20.dp

/** The gap between an action button and the next. */
private val ActionGap = 8.dp

/** The width of a leading button, so a page's content can line up under a title. */
val FlBarButtonSize: Dp = 44.dp

/**
 * The bar FlClash puts over a page: the page's own surface, a large title, a round
 * button at either end, and no shadow at all. A page opened on top of another centres
 * its title and carries a chevron to go back; a root page keeps its title at the start
 * and holds its actions at the end.
 */
@Composable
fun FlTopBar(
    title: String,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    /** Replaces the title in its original leading slot, without moving the actions. */
    titleContent: (@Composable BoxScope.() -> Unit)? = null,
    /** Row height below the status bar; pages that float the bar over content go slimmer. */
    height: Dp = FlTopBarHeight,
    /**
     * Overrides the title's text style. Pages that must match a third-party bar pass their own:
     * the post detail page uses fluxdo's `titleMedium` (≈16sp, regular weight) instead of
     * FlClash's 17sp bold or the 24sp root-page title.
     */
    titleStyle: TextStyle? = null,
    /** Fills the back button circle for composer-style chrome. */
    filledBackButton: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .padding(horizontal = BarInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                // The arrow every phone owner already knows, drawn flat instead of floating in
                // a bubble: a bare chevron on a page-coloured circle reads as "something is
                // broken" at this size, and the stem makes the direction unmistakable.
                FlBarButton(
                    glyph = FlGlyphs.arrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                    iconSize = 22.dp,
                    filled = filledBackButton,
                )
                Spacer(Modifier.width(4.dp))
            }
            Box(
                modifier = Modifier.weight(1f).clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (titleContent != null) {
                    titleContent()
                } else {
                    Column(
                        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                    ) {
                        Text(
                            text = title,
                            // 居中的二级页用 `headline`（17sp/w600）；左对齐的根页面用 `pageTitle`
                            // （24sp/w600），那是 FlClash 首页的写法。两边都不改。
                            // 帖子详情页那一种既不是居中也不是大标题，所以它自己传 [titleStyle] 覆盖。
                            style = titleStyle ?: if (centered) FlText.headline else FlText.pageTitle,
                            color = scheme.onSurface,
                            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = FlText.footnote,
                                color = scheme.onSurfaceVariant,
                                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ActionGap),
            ) {
                ProvideTextStyle(FlText.subheadline.copy(color = scheme.onSurface)) {
                    actions()
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // 更新在跑（下载 / 安装）时，这条进度就常驻在顶栏下面：人在任何页面都看得见它，
        // 不用回「关于」页确认有没有在动。没在跑时只是一个 4dp 的留白，和以前一模一样。
        UpdateProgress.active?.let { item ->
            UpdateProgressStrip(item)
        }
    }
}

/**
 * 顶栏下面那条更新进度：一行小字（在下载/安装哪个版本、到多少）加一根 [FlProgressBar]。
 *
 * 百分比与「关于」页那张卡片是同一份判断（[io.github.samolego.canta.ui.screen.shownPercent]），
 * 所以两处不会一个说 90% 一个说 15%。量不出长度时（服务器没给 `Content-Length`、或者正处在
 * `pm install` 这种不报进度的阶段）不写数字，只画不确定进度条——编一个数字比不写更糟。
 */
@Composable
private fun UpdateProgressStrip(item: UpdateProgress.Item) {
    val scheme = MaterialTheme.colorScheme
    val label = when (item.phase) {
        UpdateProgress.Phase.DOWNLOADING -> {
            val text = stringResource(Res.string.update_progress_downloading, item.version)
            // 线路写在最前面：「国内镜像 · 正在下载 4.3.6」/「GitHub · …」。
            item.source?.let { "${downloadSourceLabel(it)} · $text" } ?: text
        }
        UpdateProgress.Phase.INSTALLING ->
            stringResource(Res.string.update_progress_installing, item.version)
    }
    // 百分号在代码里拼：Compose 的格式化只认 %N$s / %N$d，资源里写 %% 会原样显示两个。
    // 速度也是空手拼：量不出来的时候一个字都不写，别写「0 KB/s」。
    val speed = formatDownloadSpeed(item.bytesPerSecond)
    val withSpeed = if (speed.isEmpty()) label else "$label · $speed"
    val fraction = item.fraction?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    val line = fraction?.let { "$withSpeed · ${(it * 100).toInt()}%" } ?: withSpeed
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BarInset),
    ) {
        Text(
            text = line,
            style = FlText.footnote,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        FlProgressBar(progress = item.fraction)
    }
}
