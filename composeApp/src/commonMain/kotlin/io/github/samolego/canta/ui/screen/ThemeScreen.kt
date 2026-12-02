package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.settings_group_theme
import io.github.samolego.canta.generated.resources.theme_accent
import io.github.samolego.canta.generated.resources.theme_mode
import io.github.samolego.canta.generated.resources.theme_mode_auto
import io.github.samolego.canta.generated.resources.theme_mode_dark
import io.github.samolego.canta.generated.resources.theme_mode_light
import io.github.samolego.canta.generated.resources.theme_mode_system
import io.github.samolego.canta.generated.resources.theme_like_sound
import io.github.samolego.canta.generated.resources.theme_like_sound_desc
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.SwitchSettingsItem
import io.github.samolego.canta.ui.fl.FlAccent
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlThemeMode
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.relativeLuminance
import io.github.samolego.canta.ui.fl.scheme
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import io.github.samolego.canta.util.LikeSoundGate
import io.github.samolego.canta.util.rememberLikeSound
import org.jetbrains.compose.resources.stringResource

/** Side inset inside a card: the same 14dp the rows of the settings lists use. */
private val ThemeRowInset = 14.dp

/** Diameter of one accent swatch's tap area, and of the dot drawn inside it. */
private val AccentSwatchSize = 44.dp
private val AccentDotSize = 32.dp

/** Space between two cards. */
private val ThemeGroupGap = 12.dp

/** The phone preview, a 9:17 sketch at a quarter of a handset. */
private val PhoneWidth = 148.dp
private val PhoneHeight = 262.dp

/** The mode thumbnails, drawn at the size of a list row's leading slot. */
private val ModeThumbWidth = 42.dp
private val ModeThumbHeight = 54.dp
private val ModeThumbCorner = 10.dp

/**
 * The theme page, laid out the way FlClash's theme page is: a live phone preview up top,
 * then the dark-mode choice as a list of thumbnail rows, then the accent swatches, then the
 * like sound. The one difference Compose allows: nothing here has to be recreated for the
 * change to take — the theme is applied above the navigation, so picking a color repaints
 * every page, this one included, the moment the value is stored.
 */
@Composable
fun ThemeScreen(
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
) {
    val themeAccent by settingsViewModel.themeAccent.collectAsStateWithLifecycle()
    val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    val likeSoundOn by settingsViewModel.likeSound.collectAsStateWithLifecycle()
    val accent = FlAccent.ofArgb(themeAccent)

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.settings_group_theme),
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 24.dp)
        ) {
            SettingsGroup { ThemePhonePreview() }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_mode)) {
                ThemeModeChoices(
                    accent = accent,
                    selected = FlThemeMode.ofStored(themeMode),
                    onSelect = { settingsViewModel.saveThemeMode(it.stored) },
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_accent)) {
                ThemeAccentPicker(
                    selected = accent,
                    onSelect = { settingsViewModel.saveThemeAccent(it.argb) },
                )
            }

            // 点赞提示音：出厂关（见 AppSettingsProto.likeSound）。打开的那一下当场响一声，
            // 不必先去点一条方案才知道它是什么声音；关掉就不再响。
            val likeSound = rememberLikeSound()
            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup {
                SwitchSettingsItem(
                    title = stringResource(Res.string.theme_like_sound),
                    description = stringResource(Res.string.theme_like_sound_desc),
                    checked = likeSoundOn,
                    onCheckedChange = { on ->
                        settingsViewModel.saveLikeSound(on)
                        // 闸门当场改：这一声试听走的就是点赞时那条路，不需要等设置流回来。
                        LikeSoundGate.enabled = on
                        if (on) likeSound.play()
                    },
                    divider = false,
                )
            }
        }
    }
}

/**
 * A phone-shaped sketch of the home page, filled with the current scheme: the primary card
 * shows the accent, the paper around it shows the dark mode, both already applied to this
 * very page. It is FlClash's `ThemeLivePreview`, drawn with Compose boxes instead of a
 * custom painter.
 */
@Composable
private fun ThemePhonePreview() {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ThemeRowInset, vertical = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(vertical = 22.dp)
                .width(PhoneWidth)
                .height(PhoneHeight)
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.background)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                .padding(10.dp),
        ) {
            // A title pill and an accent dot stand in for the app bar.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(9.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface.copy(alpha = 0.4f)),
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            // The accent card, the one thing that changes when a swatch is picked.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(scheme.onPrimary),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            // Three list rows standing in for the rest of the page.
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(FlSurfaceLevel.Card.colorOf(scheme)),
                )
                if (index < 2) Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

/**
 * The dark-mode choice as FlClash draws it: one row per option, a little screen thumbnail on
 * the left and a check on the right. The thumbnails are derived from the real light and dark
 * schemes of the current accent, so they show exactly what each mode would look like.
 */
@Composable
private fun ThemeModeChoices(
    accent: FlAccent,
    selected: FlThemeMode,
    onSelect: (FlThemeMode) -> Unit,
) {
    val modes = listOf(
        FlThemeMode.System to stringResource(Res.string.theme_mode_system),
        FlThemeMode.Light to stringResource(Res.string.theme_mode_light),
        FlThemeMode.Dark to stringResource(Res.string.theme_mode_dark),
        FlThemeMode.Auto to stringResource(Res.string.theme_mode_auto),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        modes.forEachIndexed { index, (mode, label) ->
            ModeChoiceRow(
                thumb = { ModeThumb(accent, mode) },
                label = label,
                selected = mode == selected,
                onClick = { onSelect(mode) },
                divider = index < modes.lastIndex,
            )
        }
    }
}

/** One row of [ThemeModeChoices]: a thumbnail, a label, and a check on the chosen one. */
@Composable
private fun ModeChoiceRow(
    thumb: @Composable () -> Unit,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    divider: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { this.selected = selected }
                .clickable(role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = ThemeRowInset, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            thumb()
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                FlGlyphIcon(
                    glyph = FlGlyphs.check,
                    size = 18.dp,
                    tint = scheme.primary,
                    fill = 1f,
                )
            }
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = ThemeRowInset),
                thickness = 0.6.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
    }
}

/**
 * A thumbnail of one dark-mode choice: a page in its light scheme, its dark scheme, or a
 * split of the two — diagonal for "system", horizontal for "by time" — with the accent as a
 * floating pill. Drawn on a canvas because the split needs a clip path.
 */
@Composable
private fun ModeThumb(accent: FlAccent, mode: FlThemeMode) {
    val (light, dark) = remember(accent) { accent.scheme(dark = false) to accent.scheme(dark = true) }
    Canvas(
        modifier = Modifier.size(ModeThumbWidth, ModeThumbHeight),
    ) {
        val corner = CornerRadius(ModeThumbCorner.toPx())
        drawRoundRect(color = light.background, cornerRadius = corner)
        if (mode == FlThemeMode.System || mode == FlThemeMode.Auto) {
            val clip = Path().apply {
                if (mode == FlThemeMode.System) {
                    moveTo(size.width * 0.62f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(size.width * 0.38f, size.height)
                } else {
                    moveTo(0f, size.height * 0.5f)
                    lineTo(size.width, size.height * 0.5f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                }
                close()
            }
            clipPath(clip) { drawRect(dark.background) }
        } else if (mode == FlThemeMode.Dark) {
            drawRect(dark.background)
        }
        // The floating accent pill, the one thing every mode keeps.
        drawRoundRect(
            color = accent.color,
            topLeft = Offset(size.width * 0.3f, size.height * 0.66f),
            size = Size(size.width * 0.4f, size.height * 0.2f),
            cornerRadius = CornerRadius(size.height * 0.1f),
        )
    }
}

/**
 * The accent swatches, in a card of their own. Each one is a bare dot — no caption, the way
 * FlClash draws them — and the selected one is ringed with its own color and checked rather
 * than filled with a badge over the dot. The dots flow and wrap so the last row is never
 * stretched on a narrow screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeAccentPicker(selected: FlAccent, onSelect: (FlAccent) -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ThemeRowInset, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlAccent.entries.forEach { accent ->
            AccentSwatch(
                accent = accent,
                selected = accent == selected,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun AccentSwatch(
    accent: FlAccent,
    selected: Boolean,
    onSelect: (FlAccent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = accent.color
    // The check has to read on amber and lime as well as on indigo.
    val check = if (color.relativeLuminance() > 0.45f) Color(0xFF16181D) else Color.White
    // FlClash pops the check in with a back-out; a spring reads close enough without the
    // overshoot overshooting the dot.
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "swatch-check",
    )
    val label = stringResource(Res.string.theme_accent) + " " + accent.label
    Box(
        modifier = modifier
            .size(AccentSwatchSize)
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .clickable(role = Role.RadioButton) { onSelect(accent) },
        contentAlignment = Alignment.Center,
    ) {
        // A ring in the dot's own color, standing off it the way FlClash's does.
        if (selected) {
            Box(
                modifier = Modifier
                    .size(AccentSwatchSize)
                    .border(2.5.dp, color, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(AccentDotSize)
                .clip(CircleShape)
                .background(color),
        )
        if (selected) {
            FlGlyphIcon(
                glyph = FlGlyphs.check,
                size = 18.dp,
                tint = check,
                fill = 1f,
                modifier = Modifier.scale(checkScale),
            )
        }
    }
}
