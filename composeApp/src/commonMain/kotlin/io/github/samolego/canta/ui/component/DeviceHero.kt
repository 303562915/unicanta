package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How tall the picture of the phone is at the top of the safety page. */
private val HERO_HEIGHT = 132.dp

/**
 * The top of the safety page: the phone this page is about, named and counted on a plain band, the
 * page switch ([footer]) right under it, and the picture of the phone below the switch.
 *
 * The picture is decoration and nothing is written on it, so a missing one keeps the layout — the
 * same band of height [HERO_HEIGHT] in muted grey — and the page still reads the same: the switch
 * never moves, whichever way the picture turned out. [showPhoto] turns the band off altogether, for
 * a phone that would rather have the list start higher up: nothing is looked up, decoded or drawn.
 */
@Composable
fun DeviceHero(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    counters: List<Pair<String, String>> = emptyList(),
    /**
     * 计数器前面那一下：安全页把「上传本机方案」放在这里，紧挨着「重启验证」的数字——
     * 上传的入口就长在这组数字旁边，而不是要先切到本机才看得见。
     */
    countersLeading: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    /**
     * 这台机型的照片（调用方按 `device_images.json` 解好的位图）；null = 没有图，只留灰带。
     */
    photo: ImageBitmap? = null,
    /** False hides the picture and keeps its band: the heading and the switch do not move. */
    showPhoto: Boolean = true,
    /**
     * Opens whatever switches the phone this page is about. The name becomes the button: it is the
     * thing the reader is looking at, and a chevron next to it says there is more than one.
     */
    onTitleClick: (() -> Unit)? = null,
    /**
     * The capsule breathes until it has been tapped once: it is the only way to another phone, and
     * a still capsule reads as a label rather than a control. Off after the first tap — a hint that
     * keeps going is a nag — and the caller owns that flag, so it survives leaving the page.
     */
    pulseTitleHint: Boolean = false,
    /** Extra modifier for the title capsule (the first-run tour attaches its bounds reporter). */
    titleModifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val onBand = scheme.onSurface

    // The breathing capsule. Kept to alpha on the capsule the reader already sees: no halo, no
    // expanding ring, nothing that grows past the model name's own outline — a pulse that spills
    // over the band reads as a warning about the phone, which this is not. 2.4s a cycle, slow
    // enough to catch the eye without looking like a loading spinner.
    val hintTransition = rememberInfiniteTransition(label = "scope-hint")
    val hintGlow by hintTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scope-hint-glow",
    )
    val hint = if (pulseTitleHint) hintGlow else 0f
    val capsuleBackground = scheme.primary.copy(alpha = 0.10f + 0.09f * hint)
    val capsuleBorder = scheme.primary.copy(alpha = 0.35f + 0.31f * hint)
    val capsuleAccent = scheme.primary.copy(alpha = 0.72f + 0.28f * hint)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .background(
                // A colourless gradient: the hero is a backdrop, not a badge.
                Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainerHigh,
                        scheme.surfaceContainerHighest,
                    )
                )
            ),
    ) {
        // What the page knows about the phone, above the switch and off the picture.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                // No rounded clip on the text column: a clip here used to cut the last glyph of
                // the system line as it reached the column's edge.
                modifier = Modifier.weight(1f),
            ) {
                if (onTitleClick != null) {
                    // The name is the way to another phone, and now it looks like one: a capsule
                    // drawn around the name, with the word "切换" and a chevron in it. The tap
                    // target is that capsule and nothing else — the system line under it is text
                    // to read, and a reader aiming at the name used to switch the phone by
                    // brushing the line below it.
                    //
                    // The hint is two characters, not four: the capsule shares the band with the
                    // counters, and every dp the hint takes is a dp the model name loses — a long
                    // name ("Galaxy Z Fold8") would be the first thing to go under an ellipsis.
                    Row(
                        modifier = Modifier
                            .then(titleModifier)
                            .heightIn(min = 30.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(capsuleBackground)
                            .border(1.dp, capsuleBorder, RoundedCornerShape(percent = 50))
                            .clickable(onClick = onTitleClick)
                            .padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = onBand,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "切换",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = capsuleAccent,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = capsuleAccent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                } else {
                    Text(
                        text = title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = onBand,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                countersLeading?.invoke()
                counters.forEach { (value, caption) ->
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = value,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = onBand,
                        )
                        Text(
                            text = caption,
                            fontSize = 9.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        // The page switch, on the band rather than on the photo.
        if (footer != null) {
            footer()
            Spacer(Modifier.height(8.dp))
        }
        // The picture itself, under the switch: the photo band of the page. Turned off it takes no
        // room at all — the band was only there to hold the picture, and a phone that turned the
        // picture off did it to get the list higher up the page.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (showPhoto) HERO_HEIGHT else 0.dp)
                .background(scheme.surfaceContainerHighest),
        ) {
            photo?.let { bitmap ->
                Image(
                    bitmap = bitmap,
                    contentDescription = title,
                    // 以高度为基准：竖图按整个带高完整显示、宽度随比例，不把上下裁掉。
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.matchParentSize(),
                )
                // A photograph needs its bottom edge softened, so the content under it does not
                // look cut off; a missing one needs nothing.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.55f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.35f),
                            )
                        )
                )
            }
        }
    }
}
