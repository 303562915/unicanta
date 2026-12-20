package io.github.samolego.canta.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlTopBar
import io.github.samolego.canta.ui.fl.FlTopBarHeight

/**
 * The bar of a page opened on top of another: FlClash's compact toolbar — the title
 * centred between a chevron that goes back and whatever the page puts at the end.
 *
 * A page the bottom bar leads to passes no [onNavigateBack]: it is a place of its own,
 * not something opened over another, and FlClash puts no chevron on those.
 */
@Composable
fun ScreenTopBar(
    onNavigateBack: (() -> Unit)? = null,
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    /** Row height below the status bar; pages that float the bar over content go slimmer. */
    height: Dp = FlTopBarHeight,
    /**
     * Whether the title sits in the middle. Root pages keep it at the start.
     *
     * 帖子详情页传 false：那里要照 fluxdo 的原生 `AppBar`（`centerTitle: false`），
     * 标题左对齐、高 56dp，而不是 FlClash 这套"二级页居中 72dp"。
     */
    centered: Boolean = true,
    /** Overrides the title style; see [FlTopBar.titleStyle]. */
    titleStyle: TextStyle? = null,
    /** A small decorative glyph beside the page title. */
    titleGlyph: FlGlyph? = null,
    /** Optional custom title content, used when the page title is a control-like pill. */
    customTitleContent: (@Composable BoxScope.() -> Unit)? = null,
    /** Fills the back button circle, used by the composer chrome. */
    filledBackButton: Boolean = false,
) {
    val titleContent: (@Composable BoxScope.() -> Unit)? = customTitleContent ?: titleGlyph?.let { glyph ->
        {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlGlyphIcon(
                    glyph = glyph,
                    size = 20.dp,
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = title,
                    style = titleStyle ?: if (centered) FlText.headline else FlText.pageTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    FlTopBar(
        title = title,
        centered = centered,
        onBack = onNavigateBack,
        actions = actions,
        height = height,
        titleStyle = titleStyle,
        titleContent = titleContent,
        filledBackButton = filledBackButton,
    )
}
