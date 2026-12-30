package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.samolego.canta.data.community.TitleItem
import io.github.samolego.canta.data.community.TitleStore
import io.github.samolego.canta.data.community.UserTitle
import io.github.samolego.canta.data.community.consumeNewTitleUnlocks
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ts_unlock_collect
import io.github.samolego.canta.generated.resources.ts_unlock_continue
import io.github.samolego.canta.generated.resources.ts_unlock_kicker
import io.github.samolego.canta.generated.resources.ts_unlock_message
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 应用启动后检查一次当前身份的新称号；新解锁会在全局弹出揭示动画。 */
@Composable
fun TitleUnlockWatcher(store: TitleStore?, owner: String) {
    var pending by remember { mutableStateOf<List<TitleItem>>(emptyList()) }
    LaunchedEffect(store, owner) {
        if (store == null || owner.isBlank()) return@LaunchedEffect
        val cached = store.cachedTitles(owner)
        if (cached != null) {
            val unlocked = consumeNewTitleUnlocks(owner, cached)
            if (unlocked.isNotEmpty()) pending = (pending + unlocked).distinctBy { it.key }
        }
        val fresh = store.titlesFor(owner) ?: return@LaunchedEffect
        val unlocked = consumeNewTitleUnlocks(owner, fresh)
        if (unlocked.isNotEmpty()) pending = (pending + unlocked).distinctBy { it.key }
    }
    if (pending.isNotEmpty()) {
        TitleUnlockOverlay(titles = pending, onDismiss = { pending = emptyList() })
    }
}

/** 新称号解锁的全屏揭示层：光环、放射光束、弹簧入场和逐个展示。 */
@Composable
fun TitleUnlockOverlay(titles: List<TitleItem>, onDismiss: () -> Unit) {
    if (titles.isEmpty()) return
    var index by remember(titles) { mutableIntStateOf(0) }
    val title = titles.getOrNull(index.coerceIn(0, titles.lastIndex)) ?: return
    val color = titleColorOf(title.variant)
    val appear = remember(title.key) { Animatable(0f) }
    LaunchedEffect(title.key) {
        appear.snapTo(0f)
        appear.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 220f))
    }
    val transition = rememberInfiniteTransition(label = "title-unlock")
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "title-unlock-pulse",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 12000, easing = LinearEasing)),
        label = "title-unlock-rotation",
    )
    val advance = {
        if (index < titles.lastIndex) index += 1 else onDismiss()
    }
    Dialog(
        onDismissRequest = advance,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        FullscreenDialogWindow(backgroundIsDark = true)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.88f),
                            color.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.94f),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.matchParentSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.42f
                for (ray in 0 until 28) {
                    val angle = ((ray * (360.0 / 28.0)) + rotation) * PI / 180.0
                    val inner = radius * 0.42f
                    val outer = radius * (0.90f + 0.10f * pulse)
                    drawLine(
                        color = color.copy(alpha = 0.10f + 0.18f * pulse),
                        start = Offset(
                            center.x + (cos(angle) * inner).toFloat(),
                            center.y + (sin(angle) * inner).toFloat(),
                        ),
                        end = Offset(
                            center.x + (cos(angle) * outer).toFloat(),
                            center.y + (sin(angle) * outer).toFloat(),
                        ),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(color.copy(alpha = 0.10f * pulse), radius = radius * 0.76f, center = center)
                drawCircle(color.copy(alpha = 0.08f * pulse), radius = radius * 0.56f, center = center)
            }
            Column(
                modifier = Modifier
                    .padding(horizontal = 28.dp)
                    .graphicsLayer {
                        alpha = appear.value
                        translationY = (1f - appear.value) * 36.dp.toPx()
                        scaleX = 0.72f + 0.28f * appear.value
                        scaleY = 0.72f + 0.28f * appear.value
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.ts_unlock_kicker),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp),
                    color = Color.White.copy(alpha = 0.76f),
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(20.dp))
                Box(
                    modifier = Modifier
                        .size(150.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.34f), Color.Transparent),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(94.dp)
                            .clip(CircleShape)
                            .background(color.copy(alpha = 0.26f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title.label.take(1).ifBlank { "✦" },
                            fontSize = 46.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = title.label,
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 32.sp),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(7.dp))
                TitleChip(
                    title = UserTitle(key = title.key, label = title.label, variant = title.variant),
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = title.desc.ifBlank { title.how },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = stringResource(Res.string.ts_unlock_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                )
                if (titles.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${index + 1} / ${titles.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.58f),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = advance,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = color),
                ) {
                    Text(
                        text = stringResource(
                            if (index < titles.lastIndex) Res.string.ts_unlock_continue else Res.string.ts_unlock_collect,
                        ),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
