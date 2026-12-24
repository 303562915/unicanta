package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.CdkAccount
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.checkin_button
import io.github.samolego.canta.generated.resources.checkin_button_busy
import io.github.samolego.canta.generated.resources.checkin_button_done
import io.github.samolego.canta.generated.resources.checkin_day_one
import io.github.samolego.canta.generated.resources.checkin_day_seven
import io.github.samolego.canta.generated.resources.checkin_day_thirty
import io.github.samolego.canta.generated.resources.checkin_day_unit
import io.github.samolego.canta.generated.resources.checkin_legend_missed
import io.github.samolego.canta.generated.resources.checkin_legend_signed
import io.github.samolego.canta.generated.resources.checkin_legend_today
import io.github.samolego.canta.generated.resources.checkin_milestone_status
import io.github.samolego.canta.generated.resources.checkin_milestone_title
import io.github.samolego.canta.generated.resources.checkin_month_label
import io.github.samolego.canta.generated.resources.checkin_next_month
import io.github.samolego.canta.generated.resources.checkin_prev_month
import io.github.samolego.canta.generated.resources.checkin_reminder_hint
import io.github.samolego.canta.generated.resources.checkin_reminder_title
import io.github.samolego.canta.generated.resources.checkin_retry
import io.github.samolego.canta.generated.resources.checkin_rules_body
import io.github.samolego.canta.generated.resources.checkin_rules_title
import io.github.samolego.canta.generated.resources.checkin_signed_days
import io.github.samolego.canta.generated.resources.checkin_streak_title
import io.github.samolego.canta.generated.resources.checkin_title
import io.github.samolego.canta.generated.resources.checkin_today_done
import io.github.samolego.canta.generated.resources.checkin_today_pending
import io.github.samolego.canta.generated.resources.checkin_total_days
import io.github.samolego.canta.generated.resources.checkin_unavailable
import io.github.samolego.canta.generated.resources.checkin_weekdays
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.util.BeijingTime
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * 每日签到页：沿用商城钱包里的同一份 [CdkAccount] 和同一个签到回调，不另起一套数据。
 *
 * 截图里的签到页包含连签概览、本月里程碑、提醒、日历和规则；这里按同一套结构排版，
 * 但数据只取后端真实提供的 streak / checkedInToday / checkinPoints / reward，不伪造流量奖励。
 */
@Composable
internal fun DailyCheckInScreen(
    account: CdkAccount?,
    reading: Boolean,
    error: String?,
    busy: Boolean,
    reminderEnabled: Boolean,
    onReminderChanged: (Boolean) -> Unit,
    onCheckIn: () -> Unit,
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.checkin_title),
                onNavigateBack = onNavigateBack,
            )
        },
        bottomBar = {
            if (account != null) {
                Surface(color = scheme.surface) {
                    Button(
                        onClick = onCheckIn,
                        enabled = !busy && !account.checkedInToday,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(
                            imageVector = if (account.checkedInToday) Icons.Default.CheckCircle else Icons.Default.DateRange,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                account.checkedInToday -> stringResource(Res.string.checkin_button_done)
                                busy -> stringResource(Res.string.checkin_button_busy)
                                else -> stringResource(Res.string.checkin_button)
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
    ) { padding ->
        when {
            account == null && reading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            account == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = error ?: stringResource(Res.string.checkin_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onRetry) {
                        Text(stringResource(Res.string.checkin_retry))
                    }
                }
            }

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Spacer(modifier = Modifier.height(4.dp))
                StreakCard(account)
                MilestoneCard(account)
                ReminderCard(reminderEnabled, onReminderChanged)
                CalendarCard(account)
                RulesCard(account.reward)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun CheckInCard(content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
private fun StreakCard(account: CdkAccount) {
    val scheme = MaterialTheme.colorScheme
    val totalDays = if (account.reward > 0 && account.checkinPoints > 0) {
        (account.checkinPoints / account.reward).toInt()
    } else {
        account.streak
    }
    CheckInCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.DateRange,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(Res.string.checkin_streak_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = account.streak.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.onSurface,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(Res.string.checkin_day_unit),
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
            Surface(
                color = scheme.secondaryContainer,
                shape = RoundedCornerShape(percent = 50),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.DateRange,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = scheme.primary,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (account.checkedInToday) Res.string.checkin_today_done else Res.string.checkin_today_pending,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(Res.string.checkin_total_days, maxOf(totalDays, account.streak)),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MilestoneCard(account: CdkAccount) {
    val scheme = MaterialTheme.colorScheme
    val streak = account.streak.coerceIn(0, 30)
    val reached = when {
        account.streak >= 30 -> 2
        account.streak >= 7 -> 1
        else -> 0
    }
    CheckInCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.checkin_milestone_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = stringResource(Res.string.checkin_milestone_status, reached, streak),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        MilestoneTrack(streak)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(Res.string.checkin_day_one),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.checkin_day_seven),
                style = MaterialTheme.typography.labelSmall,
                color = if (streak >= 7) scheme.primary else scheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.checkin_day_thirty),
                style = MaterialTheme.typography.labelSmall,
                color = if (streak >= 30) scheme.primary else scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MilestoneTrack(streak: Int) {
    val scheme = MaterialTheme.colorScheme
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp),
    ) {
        val y = size.height / 2f
        val start = 8.dp.toPx()
        val end = size.width - 8.dp.toPx()
        val trackWidth = 8.dp.toPx()
        drawLine(
            color = scheme.surfaceContainerHighest,
            start = Offset(start, y),
            end = Offset(end, y),
            strokeWidth = trackWidth,
            cap = StrokeCap.Round,
        )
        val fraction = (streak / 30f).coerceIn(0f, 1f)
        if (fraction > 0f) {
            drawLine(
                color = scheme.primary,
                start = Offset(start, y),
                end = Offset(start + (end - start) * fraction, y),
                strokeWidth = trackWidth,
                cap = StrokeCap.Round,
            )
        }
        fun marker(x: Float, reached: Boolean) {
            val radius = 9.dp.toPx()
            if (reached) {
                drawCircle(scheme.primary, radius, Offset(x, y))
                val check = 2.dp.toPx()
                drawLine(
                    color = Color.White,
                    start = Offset(x - 3.dp.toPx(), y),
                    end = Offset(x - 1.dp.toPx(), y + check),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(x - 1.dp.toPx(), y + check),
                    end = Offset(x + 3.dp.toPx(), y - check),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                drawCircle(scheme.surfaceContainerHighest, radius, Offset(x, y))
                drawCircle(scheme.surfaceContainerLow, radius - 3.dp.toPx(), Offset(x, y))
            }
        }
        marker(start + (end - start) * (7f / 30f), streak >= 7)
        marker(end, streak >= 30)
    }
}

@Composable
private fun ReminderCard(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val reminderTitle = stringResource(Res.string.checkin_reminder_title)
    CheckInCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsNone,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.primary,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = reminderTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.checkin_reminder_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = reminderTitle },
            )
        }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun CalendarCard(account: CdkAccount) {
    val scheme = MaterialTheme.colorScheme
    val today = remember { Clock.System.now().toLocalDateTime(BeijingTime.zone).date }
    var monthOffset by remember { mutableIntStateOf(0) }
    val monthStart = remember(today, monthOffset) {
        LocalDate(today.year, today.monthNumber, 1).plus(monthOffset, DateTimeUnit.MONTH)
    }
    val daysInMonth = remember(monthStart) {
        monthStart.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY).dayOfMonth
    }
    val signedDays = remember(today, account.streak, account.checkedInToday) {
        val days = mutableSetOf<LocalDate>()
        var cursor = if (account.checkedInToday) today else today.minus(1, DateTimeUnit.DAY)
        repeat(account.streak.coerceAtLeast(0)) {
            days += cursor
            cursor = cursor.minus(1, DateTimeUnit.DAY)
        }
        days
    }
    val monthSigned = signedDays.count { it.year == monthStart.year && it.monthNumber == monthStart.monthNumber }
    val weekdays = stringResource(Res.string.checkin_weekdays).split(" ")
    val prevMonthLabel = stringResource(Res.string.checkin_prev_month)
    val nextMonthLabel = stringResource(Res.string.checkin_next_month)
    val firstWeekday = monthStart.dayOfWeek.ordinal
    val cells = remember(monthStart, daysInMonth, firstWeekday) {
        val list = mutableListOf<LocalDate?>()
        repeat(firstWeekday) { list += null }
        for (day in 1..daysInMonth) {
            list += LocalDate(monthStart.year, monthStart.monthNumber, day)
        }
        list
    }

    CheckInCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { monthOffset-- },
                modifier = Modifier.semantics { contentDescription = prevMonthLabel },
            ) {
                FlGlyphIcon(
                    glyph = FlGlyphs.chevronBack,
                    size = 18.dp,
                    tint = scheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.checkin_month_label, monthStart.year, monthStart.monthNumber),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(Res.string.checkin_signed_days, monthSigned),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(scheme.secondaryContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            IconButton(
                onClick = { monthOffset++ },
                modifier = Modifier.semantics { contentDescription = nextMonthLabel },
            ) {
                FlGlyphIcon(
                    glyph = FlGlyphs.chevronForward,
                    size = 18.dp,
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdays.forEach { weekday ->
                Text(
                    text = weekday,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        cells.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    Box(
                        modifier = Modifier.weight(1f).height(42.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (date != null) {
                            DayCell(date = date, today = today, signed = date in signedDays)
                        }
                    }
                }
                repeat(7 - week.size) {
                    Spacer(modifier = Modifier.weight(1f).height(42.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LegendDot(
                color = scheme.primary,
                label = stringResource(Res.string.checkin_legend_signed),
            )
            LegendDot(
                color = scheme.surfaceContainerHighest,
                label = stringResource(Res.string.checkin_legend_missed),
            )
            LegendDot(
                color = scheme.surface,
                border = scheme.primary,
                label = stringResource(Res.string.checkin_legend_today),
            )
        }
    }
}

@Composable
private fun DayCell(date: LocalDate, today: LocalDate, signed: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val isToday = date == today
    val isFuture = date > today
    val shape = CircleShape
    val signedLabel = stringResource(Res.string.checkin_legend_signed)
    val todayLabel = stringResource(Res.string.checkin_legend_today)
    val description = buildString {
        append(date.dayOfMonth)
        if (signed) append(" ").append(signedLabel)
        if (isToday) append(" ").append(todayLabel)
    }
    val textColor = when {
        signed -> scheme.onPrimary
        isToday -> scheme.primary
        isFuture -> scheme.onSurfaceVariant.copy(alpha = 0.38f)
        else -> scheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .background(if (signed) scheme.primary else Color.Transparent)
            .semantics { contentDescription = description }
            .then(
                if (isToday && !signed) {
                    Modifier.border(1.dp, scheme.primary, shape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday || signed) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String, border: Color? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
                .then(
                    if (border != null) {
                        Modifier.border(1.dp, border, CircleShape)
                    } else {
                        Modifier
                    },
                ),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RulesCard(reward: Int) {
    val scheme = MaterialTheme.colorScheme
    CheckInCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(Res.string.checkin_rules_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.checkin_rules_body, reward),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}
