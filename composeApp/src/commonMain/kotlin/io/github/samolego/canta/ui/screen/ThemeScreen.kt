package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.ui.fl.toHsl
import io.github.samolego.canta.ui.fl.hslToColor
import io.github.samolego.canta.ui.fl.Hsl
import io.github.samolego.canta.ui.component.CantaDialog
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.generated.resources.theme_lens_see_through
import io.github.samolego.canta.generated.resources.theme_lens_see_through_desc
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.settings_group_theme
import io.github.samolego.canta.generated.resources.theme_accent_system
import io.github.samolego.canta.generated.resources.theme_accent_custom
import io.github.samolego.canta.generated.resources.theme_custom_color
import io.github.samolego.canta.generated.resources.theme_custom_hue
import io.github.samolego.canta.generated.resources.theme_custom_saturation
import io.github.samolego.canta.generated.resources.theme_custom_lightness
import io.github.samolego.canta.generated.resources.theme_custom_hex
import io.github.samolego.canta.generated.resources.common_cancel
import io.github.samolego.canta.generated.resources.common_confirm
import io.github.samolego.canta.generated.resources.theme_accent
import io.github.samolego.canta.generated.resources.theme_font
import io.github.samolego.canta.generated.resources.theme_font_cursive
import io.github.samolego.canta.generated.resources.theme_font_monospace
import io.github.samolego.canta.generated.resources.theme_font_serif
import io.github.samolego.canta.generated.resources.theme_font_system
import io.github.samolego.canta.generated.resources.theme_glass_none
import io.github.samolego.canta.generated.resources.theme_glass_standard
import io.github.samolego.canta.generated.resources.theme_glass_extreme
import io.github.samolego.canta.generated.resources.theme_color_style
import io.github.samolego.canta.generated.resources.theme_style_content
import io.github.samolego.canta.generated.resources.theme_style_monochrome
import io.github.samolego.canta.generated.resources.theme_style_tonal
import io.github.samolego.canta.generated.resources.theme_style_vivid
import io.github.samolego.canta.generated.resources.theme_like_sound
import io.github.samolego.canta.generated.resources.theme_like_sound_desc
import io.github.samolego.canta.generated.resources.theme_liquid_glass
import io.github.samolego.canta.generated.resources.theme_mode
import io.github.samolego.canta.generated.resources.theme_mode_auto
import io.github.samolego.canta.generated.resources.theme_mode_dark
import io.github.samolego.canta.generated.resources.theme_mode_light
import io.github.samolego.canta.generated.resources.theme_mode_system
import io.github.samolego.canta.generated.resources.theme_nav_bar_docked
import io.github.samolego.canta.generated.resources.theme_nav_bar_floating
import io.github.samolego.canta.generated.resources.theme_nav_bar_style
import io.github.samolego.canta.generated.resources.theme_nav_opacity
import io.github.samolego.canta.generated.resources.theme_nav_opacity_auto
import io.github.samolego.canta.generated.resources.theme_pure_black
import io.github.samolego.canta.generated.resources.theme_pure_black_on
import io.github.samolego.canta.generated.resources.theme_pure_black_standard
import io.github.samolego.canta.generated.resources.theme_back_animation
import io.github.samolego.canta.generated.resources.theme_back_animation_card
import io.github.samolego.canta.generated.resources.theme_back_animation_off
import io.github.samolego.canta.generated.resources.theme_tab_animation
import io.github.samolego.canta.generated.resources.theme_tab_animation_fade
import io.github.samolego.canta.generated.resources.theme_tab_animation_slide
import io.github.samolego.canta.generated.resources.theme_text_scale
import io.github.samolego.canta.generated.resources.theme_text_scale_custom
import io.github.samolego.canta.generated.resources.theme_text_scale_preview
import io.github.samolego.canta.generated.resources.theme_text_scale_system
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.SwitchSettingsItem
import io.github.samolego.canta.ui.fl.FlAccent
import io.github.samolego.canta.ui.fl.FlAccentChoice
import io.github.samolego.canta.ui.fl.FlAccentSource
import io.github.samolego.canta.ui.fl.FlColorStyle
import io.github.samolego.canta.ui.fl.FlFontFamily
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlBackAnimation
import io.github.samolego.canta.ui.fl.FlTabAnimation
import io.github.samolego.canta.ui.fl.FlThemeMode
import io.github.samolego.canta.ui.fl.MaxTextScale
import io.github.samolego.canta.ui.fl.hexOf
import io.github.samolego.canta.ui.fl.parseHex
import io.github.samolego.canta.ui.fl.resolveAccent
import io.github.samolego.canta.ui.fl.MinTextScale
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.pureBlack
import io.github.samolego.canta.ui.fl.relativeLuminance
import io.github.samolego.canta.ui.fl.scheme
import io.github.samolego.canta.ui.fl.textScaleOf
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import io.github.samolego.canta.ui.component.dockGlassTint
import io.github.samolego.canta.util.LikeSoundGate
import io.github.samolego.canta.util.rememberLikeSound
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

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

/**
 * 选择缩略图的尺寸，照 FlClash 的 `MiniScreenThumb`：**只有 30dp 高**。
 *
 * 一开始我按 42×54 画（一整块竖屏），四组下来整页比 flclash 高一截——它那张缩略图其实只是
 * 手机底部的一小条，高 30、宽按 96:66 折算，行高也就 56dp 左右。这里照它的比例来。
 */
private val ThumbWidth = 44.dp
private val ThumbHeight = 30.dp
private val ThumbCorner = 7.dp

/**
 * The theme page, laid out and worded the way FlClash's theme page is: a live phone preview,
 * then the dark-mode rows, the pure-black switch, the accent swatches, the bar's shape, the
 * tab animation, the bar's glass, the typeface and the text size — then the like sound.
 *
 * 每一组都是同一形状：左边一个缩略图标出"这一档长什么样"，右边一个勾标出当前那一档；
 * 点一下即存、即生效（主题挂在导航之上，存下那一刻整棵树重画）。
 */
@Composable
fun ThemeScreen(
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    /** 系统强调色（ARGB，0 = 这台机器没有）；桌面 / 网页恒为 0，见 `CantaPlatform.systemAccentArgb`。 */
    systemAccentArgb: Int = 0,
) {
    val themeAccent by settingsViewModel.themeAccent.collectAsStateWithLifecycle()
    val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    val pureBlackMode by settingsViewModel.pureBlackMode.collectAsStateWithLifecycle()
    val dockedNavBar by settingsViewModel.dockedNavBar.collectAsStateWithLifecycle()
    val tabAnimation by settingsViewModel.tabAnimation.collectAsStateWithLifecycle()
    val backAnimation by settingsViewModel.backAnimation.collectAsStateWithLifecycle()
    val liquidGlass by settingsViewModel.liquidGlass.collectAsStateWithLifecycle()
    val navBarOpacity by settingsViewModel.navBarOpacity.collectAsStateWithLifecycle()
    val fontFamily by settingsViewModel.fontFamily.collectAsStateWithLifecycle()
    val textScalePercent by settingsViewModel.textScalePercent.collectAsStateWithLifecycle()
    val customTextScale by settingsViewModel.customTextScale.collectAsStateWithLifecycle()
    val colorStyle by settingsViewModel.colorStyle.collectAsStateWithLifecycle()
    val customAccent by settingsViewModel.customAccent.collectAsStateWithLifecycle()
    val followSystemAccent by settingsViewModel.followSystemAccent.collectAsStateWithLifecycle()
    val lensSeeThrough by settingsViewModel.lensSeeThrough.collectAsStateWithLifecycle()
    val likeSoundOn by settingsViewModel.likeSound.collectAsStateWithLifecycle()
    // 主题色现在有三种来源（预设 / 自定义 / 跟随系统），这里按当前设置解出"是哪一类、哪一支"；
    // 系统色读不到时 `resolveAccent` 已经退回默认蓝，这里不必再判一次。
    val systemAccent = systemAccentArgb
    val accentChoice = remember(themeAccent, customAccent, followSystemAccent, systemAccent) {
        resolveAccent(themeAccent, customAccent, followSystemAccent, systemAccent)
    }
    val accent = FlAccent.ofArgb(themeAccent)
    val style = FlColorStyle.ofStored(colorStyle)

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
            ThemePhonePreview(pureBlackMode)

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_mode), glyph = FlGlyphs.sun) {
                ThemeModeChoices(
                    accent = accent,
                    style = style,
                    pureBlackMode = pureBlackMode,
                    selected = FlThemeMode.ofStored(themeMode),
                    onSelect = { settingsViewModel.saveThemeMode(it.stored) },
                )
            }

            // 纯黑：只在深色那一边有意义，浅色模式下两格缩略图画出来几乎一样 —— 那是对的，
            // 因为浅色绝不会被换成黑底（见 `CantaTheme`）。
            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_pure_black), glyph = FlGlyphs.circleHalf) {
                LookChoices(
                    choices = listOf(
                        LookChoice(
                            key = "standard",
                            label = stringResource(Res.string.theme_pure_black_standard),
                            selected = !pureBlackMode,
                            onClick = { settingsViewModel.savePureBlackMode(false) },
                            thumb = { BlackThumb(accent, style, pureBlack = false) },
                        ),
                        LookChoice(
                            key = "black",
                            label = stringResource(Res.string.theme_pure_black_on),
                            selected = pureBlackMode,
                            onClick = { settingsViewModel.savePureBlackMode(true) },
                            thumb = { BlackThumb(accent, style, pureBlack = true) },
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_accent), glyph = FlGlyphs.palette) {
                var pickerOpen by remember { mutableStateOf(false) }
                ThemeAccentPicker(
                    selection = accentChoice,
                    presetFallback = accent,
                    customArgb = customAccent,
                    onSelectPreset = { settingsViewModel.saveThemeAccent(it.argb) },
                    onSelectSystem = { settingsViewModel.saveFollowSystemAccent(true) },
                    onCustom = { pickerOpen = true },
                )
                if (pickerOpen) {
                    CustomColorDialog(
                        initial = accentChoice.color,
                        onDismiss = { pickerOpen = false },
                        onConfirm = { argb ->
                            pickerOpen = false
                            settingsViewModel.saveCustomAccent(argb)
                        },
                    )
                }
            }

            // 色彩风格：同一支色相，四种"有多艳"。flclash 把它放在主题色那张卡的下方，
            // 由 `seededColorScheme` 吃；这里由 `FlAccent.scheme` 自己派生（见 `accented`）。
            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_color_style), glyph = FlGlyphs.sliders) {
                LookChoices(
                    choices = listOf(
                        FlColorStyle.Vivid to stringResource(Res.string.theme_style_vivid),
                        FlColorStyle.Tonal to stringResource(Res.string.theme_style_tonal),
                        FlColorStyle.Content to stringResource(Res.string.theme_style_content),
                        FlColorStyle.Monochrome to stringResource(Res.string.theme_style_monochrome),
                    ).map { (each, label) ->
                        LookChoice(
                            key = "style-${each.stored}",
                            label = label,
                            selected = each == style,
                            onClick = { settingsViewModel.saveColorStyle(each.stored) },
                            thumb = { StyleThumb(accent, each) },
                        )
                    },
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_nav_bar_style), glyph = FlGlyphs.navbar) {
                LookChoices(
                    choices = listOf(
                        LookChoice(
                            key = "floating",
                            label = stringResource(Res.string.theme_nav_bar_floating),
                            selected = !dockedNavBar,
                            onClick = { settingsViewModel.saveDockedNavBar(false) },
                            thumb = { BarThumb(accent, style, docked = false) },
                        ),
                        LookChoice(
                            key = "docked",
                            label = stringResource(Res.string.theme_nav_bar_docked),
                            selected = dockedNavBar,
                            onClick = { settingsViewModel.saveDockedNavBar(true) },
                            thumb = { BarThumb(accent, style, docked = true) },
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_tab_animation), glyph = FlGlyphs.refresh) {
                LookChoices(
                    choices = listOf(
                        LookChoice(
                            key = "slide",
                            label = stringResource(Res.string.theme_tab_animation_slide),
                            selected = FlTabAnimation.ofStored(tabAnimation) == FlTabAnimation.Slide,
                            onClick = { settingsViewModel.saveTabAnimation(FlTabAnimation.Slide.stored) },
                            thumb = { TabThumb(accent, style, slide = true) },
                        ),
                        LookChoice(
                            key = "fade",
                            label = stringResource(Res.string.theme_tab_animation_fade),
                            selected = FlTabAnimation.ofStored(tabAnimation) == FlTabAnimation.Fade,
                            onClick = { settingsViewModel.saveTabAnimation(FlTabAnimation.Fade.stored) },
                            thumb = { TabThumb(accent, style, slide = false) },
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_back_animation), glyph = FlGlyphs.refresh) {
                LookChoices(
                    choices = listOf(
                        LookChoice(
                            key = "off",
                            label = stringResource(Res.string.theme_back_animation_off),
                            selected = FlBackAnimation.ofStored(backAnimation) == FlBackAnimation.Off,
                            onClick = { settingsViewModel.saveBackAnimation(FlBackAnimation.Off.stored) },
                            thumb = { BackThumb(accent, style, slide = false, off = true) },
                        ),
                        LookChoice(
                            key = "card",
                            label = stringResource(Res.string.theme_back_animation_card),
                            selected = FlBackAnimation.ofStored(backAnimation) == FlBackAnimation.Card,
                            onClick = { settingsViewModel.saveBackAnimation(FlBackAnimation.Card.stored) },
                            thumb = { BackThumb(accent, style, slide = false, card = true) },
                        ),
                        LookChoice(
                            key = "slide",
                            label = stringResource(Res.string.theme_tab_animation_slide),
                            selected = FlBackAnimation.ofStored(backAnimation) == FlBackAnimation.Slide,
                            onClick = { settingsViewModel.saveBackAnimation(FlBackAnimation.Slide.stored) },
                            thumb = { BackThumb(accent, style, slide = true) },
                        ),
                        LookChoice(
                            key = "fade",
                            label = stringResource(Res.string.theme_tab_animation_fade),
                            selected = FlBackAnimation.ofStored(backAnimation) == FlBackAnimation.Fade,
                            onClick = { settingsViewModel.saveBackAnimation(FlBackAnimation.Fade.stored) },
                            thumb = { BackThumb(accent, style, slide = false) },
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_liquid_glass), glyph = FlGlyphs.droplet) {
                LookChoices(
                    choices = listOf(
                        LookChoice(
                            key = "none",
                            label = stringResource(Res.string.theme_glass_none),
                            selected = FlGlass.ofStored(liquidGlass) == FlGlass.None,
                            onClick = { settingsViewModel.saveLiquidGlass(FlGlass.None.stored) },
                            thumb = { GlassThumb(FlGlass.None) },
                        ),
                        LookChoice(
                            key = "standard",
                            label = stringResource(Res.string.theme_glass_standard),
                            selected = FlGlass.ofStored(liquidGlass) == FlGlass.Standard,
                            onClick = { settingsViewModel.saveLiquidGlass(FlGlass.Standard.stored) },
                            thumb = { GlassThumb(FlGlass.Standard) },
                        ),
                        LookChoice(
                            key = "extreme",
                            label = stringResource(Res.string.theme_glass_extreme),
                            selected = FlGlass.ofStored(liquidGlass) == FlGlass.Extreme,
                            onClick = { settingsViewModel.saveLiquidGlass(FlGlass.Extreme.stored) },
                            thumb = { GlassThumb(FlGlass.Extreme) },
                        ),
                    ),
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_nav_opacity), glyph = FlGlyphs.droplet) {
                NavBarOpacityChoices(navBarOpacity) { settingsViewModel.saveNavBarOpacity(it) }
            }

            if (!dockedNavBar && FlGlass.ofStored(liquidGlass) != FlGlass.None) {
                Spacer(modifier = Modifier.height(ThemeGroupGap))
                SettingsGroup {
                    SwitchSettingsItem(
                        title = stringResource(Res.string.theme_lens_see_through),
                        description = stringResource(Res.string.theme_lens_see_through_desc),
                        checked = lensSeeThrough,
                        onCheckedChange = { settingsViewModel.saveLensSeeThrough(it) },
                        divider = false,
                    )
                }
            }
            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_font), glyph = FlGlyphs.heading) {
                val families = listOf(
                    FlFontFamily.System to stringResource(Res.string.theme_font_system),
                    FlFontFamily.Serif to stringResource(Res.string.theme_font_serif),
                    FlFontFamily.Monospace to stringResource(Res.string.theme_font_monospace),
                    FlFontFamily.Cursive to stringResource(Res.string.theme_font_cursive),
                )
                LookChoices(
                    choices = families.map { (family, label) ->
                        LookChoice(
                            key = family.id,
                            label = label,
                            selected = FlFontFamily.ofStored(fontFamily) == family,
                            onClick = { settingsViewModel.saveFontFamily(family.stored) },
                            thumb = { FontThumb(family) },
                        )
                    },
                )
            }

            Spacer(modifier = Modifier.height(ThemeGroupGap))
            SettingsGroup(title = stringResource(Res.string.theme_text_scale), glyph = FlGlyphs.bold) {
                TextScaleChoices(
                    percent = textScalePercent,
                    custom = customTextScale,
                    onCustom = { settingsViewModel.saveCustomTextScale(it) },
                    onPercent = { settingsViewModel.saveTextScalePercent(it) },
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
 * shows the accent, the paper around it shows the dark mode (and the pure-black choice), both
 * already applied to this very page. It is FlClash's `ThemeLivePreview`, drawn with Compose
 * boxes instead of a custom painter.
 */
@Composable
private fun ThemePhonePreview(pureBlackMode: Boolean) {
    val scheme = MaterialTheme.colorScheme
    // 预览里的"纸"照纯黑开关走：这样在浅色模式下也能看出那一步是把深色那套的纸换成黑。
    val paper = if (pureBlackMode) Color.Black else scheme.background
    val card = FlSurfaceLevel.Card.colorOf(scheme)
    val tile = FlSurfaceLevel.Inset.colorOf(scheme)
    // 一块卡片装一台手机，就这一层：以前是"分组卡片里再套一块预览卡片"，看着像两个框。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 13.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(158.dp)
                .height(258.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(paper)
                .padding(10.dp),
        ) {
            // 顶栏：标题条 + 两颗圆按钮。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface.copy(alpha = 0.55f)),
                )
                Spacer(modifier = Modifier.weight(1f))
                repeat(2) {
                    Box(
                        modifier = Modifier
                            .padding(start = 5.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(tile),
                    )
                }
            }
            Spacer(modifier = Modifier.height(9.dp))
            // 主卡：整块填主题色，一眼就看出"换了色"。左圈 + 两条字 + 右边一颗开关。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.primary)
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(scheme.onPrimary.copy(alpha = 0.24f)),
                )
                Spacer(modifier = Modifier.width(7.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(scheme.onPrimary),
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(scheme.onPrimary.copy(alpha = 0.62f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .width(30.dp)
                        .height(17.dp)
                        .clip(CircleShape)
                        .background(scheme.onPrimary.copy(alpha = 0.35f)),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(2.dp)
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(scheme.primary),
                    )
                }
            }
            Spacer(modifier = Modifier.height(7.dp))
            // 两张并排的小格：速度和流量那种。
            Row(modifier = Modifier.fillMaxWidth()) {
                repeat(2) { index ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .then(if (index == 0) Modifier else Modifier.padding(start = 7.dp))
                            .clip(RoundedCornerShape(11.dp))
                            .background(card)
                            .padding(7.dp),
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(scheme.onSurfaceVariant.copy(alpha = 0.45f)),
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .width(30.dp)
                                    .height(9.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary.copy(alpha = if (index == 0) 0.55f else 1f)),
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(7.dp))
            // 一条带头像的行 + 一颗主色按钮。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(card)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(scheme.primary.copy(alpha = 0.85f)),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.5f)),
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .width(30.dp)
                        .height(15.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                )
            }
            Spacer(modifier = Modifier.height(7.dp))
            // 底下几行列表，越往下越淡，读作"还有内容"。
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(card.copy(alpha = 1f - index * 0.18f)),
                )
                if (index < 2) Spacer(modifier = Modifier.height(5.dp))
            }
        }
    }
}
/**
 * One row of a choice group: a thumbnail, a label, and a check on the chosen one.
 *
 * 缩略图是 `@Composable () -> Unit` 而不是一个枚举：每一组画的东西都不一样（页面、底栏、
 * 两张错开的页、四道竖纹），而这个类只负责"一行"这件事。
 */
private class LookChoice(
    val key: String,
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val thumb: @Composable () -> Unit,
)

/**
 * FlClash's `PreviewChoiceGroup`: one row per option, the option drawn as a thumbnail on the
 * left and a check on the right. Every "pick one of these" group on this page uses it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookChoices(choices: List<LookChoice>) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        maxItemsInEachRow = choices.size.coerceAtMost(4),
    ) {
        choices.forEach { choice ->
            ChoiceRow(
                modifier = Modifier.weight(1f),
                thumb = choice.thumb,
                label = choice.label,
                selected = choice.selected,
                onClick = choice.onClick,
            )
        }
    }
}

@Composable
private fun ChoiceRow(
    modifier: Modifier = Modifier,
    thumb: @Composable () -> Unit,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .padding(3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 76.dp)
            .padding(horizontal = 3.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            thumb()
            if (selected) {
                FlGlyphIcon(
                    glyph = FlGlyphs.check,
                    size = 14.dp,
                    tint = scheme.primary,
                    fill = 1f,
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
            color = scheme.onSurface,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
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
    style: FlColorStyle,
    pureBlackMode: Boolean,
    selected: FlThemeMode,
    onSelect: (FlThemeMode) -> Unit,
) {
    val modes = listOf(
        FlThemeMode.System to stringResource(Res.string.theme_mode_system),
        FlThemeMode.Light to stringResource(Res.string.theme_mode_light),
        FlThemeMode.Dark to stringResource(Res.string.theme_mode_dark),
        FlThemeMode.Auto to stringResource(Res.string.theme_mode_auto),
    )
    LookChoices(
        choices = modes.map { (mode, label) ->
            LookChoice(
                key = "mode-${mode.stored}",
                label = label,
                selected = mode == selected,
                onClick = { onSelect(mode) },
                thumb = { ModeThumb(accent, style, mode, pureBlackMode) },
            )
        },
    )
}

/**
 * A thumbnail of one dark-mode choice: a page in its light scheme, its dark scheme, or a
 * split of the two — diagonal for "system", horizontal for "by time" — with the accent as a
 * floating pill. Drawn on a canvas because the split needs a clip path.
 */
@Composable
private fun ModeThumb(
    accent: FlAccent,
    style: FlColorStyle,
    mode: FlThemeMode,
    pureBlackMode: Boolean,
) {
    val (light, dark) = remember(accent, style, pureBlackMode) {
        val darkScheme = accent.scheme(dark = true, style = style)
            .let { if (pureBlackMode) it.pureBlack() else it }
        accent.scheme(dark = false, style = style) to darkScheme
    }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        val corner = CornerRadius(ThumbCorner.toPx())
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

/** 纯黑那一组的缩略图：一张深色页面，纯黑那格连卡片和页面的分界都收进黑里。 */
@Composable
private fun BlackThumb(accent: FlAccent, style: FlColorStyle, pureBlack: Boolean) {
    val scheme = remember(accent, style, pureBlack) {
        val dark = accent.scheme(dark = true, style = style)
        if (pureBlack) dark.pureBlack() else dark
    }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        val corner = CornerRadius(ThumbCorner.toPx())
        drawRoundRect(color = scheme.background, cornerRadius = corner)
        // 两张卡：纯黑下它们比纸只亮一点点，标准下亮得多——这就是这一格要人看出来的差别。
        repeat(2) { index ->
            drawRoundRect(
                color = if (pureBlack) {
                    scheme.surfaceContainer
                } else {
                    scheme.surfaceContainerHigh
                },
                topLeft = Offset(size.width * 0.14f, size.height * (0.16f + index * 0.3f)),
                size = Size(size.width * 0.72f, size.height * 0.22f),
                cornerRadius = CornerRadius(size.height * 0.06f),
            )
        }
        drawRoundRect(
            color = accent.color,
            topLeft = Offset(size.width * 0.14f, size.height * 0.76f),
            size = Size(size.width * 0.34f, size.height * 0.12f),
            cornerRadius = CornerRadius(size.height * 0.06f),
        )
    }
}

/**
 * 底栏那一组的缩略图：悬浮是两边留空的一颗胶囊，停靠是贴着底边的一整条；
 * 里面那块亮的是选中的格子。
 */
@Composable
private fun BarThumb(accent: FlAccent, style: FlColorStyle, docked: Boolean) {
    val scheme = remember(accent, style) { accent.scheme(dark = false, style = style) }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        drawRoundRect(
            color = scheme.surfaceContainerLow,
            cornerRadius = CornerRadius(ThumbCorner.toPx()),
        )
        val barHeight = size.height * 0.24f
        val barTop = size.height - barHeight - if (docked) 0f else size.height * 0.06f
        val left = if (docked) 0f else size.width * 0.08f
        val right = if (docked) size.width else size.width * 0.92f
        val barCorner = if (docked) 0f else barHeight / 2f
        drawRoundRect(
            color = scheme.surfaceContainerHighest,
            topLeft = Offset(left, barTop),
            size = Size(right - left, barHeight),
            cornerRadius = CornerRadius(barCorner),
        )
        // 选中那一格：悬浮时是胶囊，停靠时是圆角块。
        val slot = (right - left) / 3f
        val lensWidth = slot * 0.8f
        val lensHeight = barHeight * 0.62f
        drawRoundRect(
            color = accent.color,
            topLeft = Offset(
                left + slot * 0.5f + (slot - lensWidth) / 2f,
                barTop + (barHeight - lensHeight) / 2f,
            ),
            size = Size(lensWidth, lensHeight),
            cornerRadius = CornerRadius(if (docked) lensHeight / 3f else lensHeight / 2f),
        )
    }
}

/** 返回动画的专属预览：旧页面留在后面，当前页面向右退走；淡入模式则两页原位交叠。 */
@Composable
private fun BackThumb(
    accent: FlAccent,
    style: FlColorStyle,
    slide: Boolean,
    card: Boolean = false,
    off: Boolean = false,
) {
    val scheme = remember(accent, style) { accent.scheme(dark = false, style = style) }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        drawRoundRect(
            color = scheme.surfaceContainerLow,
            cornerRadius = CornerRadius(ThumbCorner.toPx()),
        )
        val pageWidth = size.width * 0.5f
        val pageHeight = size.height * 0.62f
        val top = size.height * 0.16f
        if (off) {
            // Both pages remain in place: the transition is disabled.
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.1f, top),
                size = Size(size.width * 0.8f, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.85f),
                topLeft = Offset(size.width * 0.1f, top),
                size = Size(size.width * 0.8f, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
        } else if (card) {
            // The returning page remains behind while the foreground page scales down.
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.1f, top),
                size = Size(size.width * 0.8f, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.85f),
                topLeft = Offset(size.width * 0.18f, top + pageHeight * 0.08f),
                size = Size(size.width * 0.64f, pageHeight * 0.84f),
                cornerRadius = CornerRadius(size.height * 0.1f),
            )
        } else if (slide) {
            // Back stack is visible underneath; the top page is moving out toward the right.
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.1f, top),
                size = Size(pageWidth, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.85f),
                topLeft = Offset(size.width * 0.4f, top),
                size = Size(pageWidth, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
        } else {
            // Fade leaves both pages in the same place, with the returning page underneath.
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.18f, top),
                size = Size(size.width * 0.64f, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.45f),
                topLeft = Offset(size.width * 0.22f, top + pageHeight * 0.12f),
                size = Size(size.width * 0.56f, pageHeight * 0.76f),
                cornerRadius = CornerRadius(size.height * 0.06f),
            )
        }
    }
}

/** 选项卡动画那一组：滑动是两张错开的页，淡入是两张叠着、后者半透明。 */
@Composable
private fun TabThumb(accent: FlAccent, style: FlColorStyle, slide: Boolean) {
    val scheme = remember(accent, style) { accent.scheme(dark = false, style = style) }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        drawRoundRect(
            color = scheme.surfaceContainerLow,
            cornerRadius = CornerRadius(ThumbCorner.toPx()),
        )
        val pageWidth = size.width * 0.5f
        val pageHeight = size.height * 0.62f
        val top = size.height * 0.16f
        if (slide) {
            // 旧页停在左边、新页刚推进来：看得到两页的边。
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.1f, top),
                size = Size(pageWidth, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.85f),
                topLeft = Offset(size.width * 0.46f, top),
                size = Size(pageWidth, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
        } else {
            // 淡入：同一格位置，新旧两层叠在一起，各让一半。
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(size.width * 0.18f, top),
                size = Size(size.width * 0.64f, pageHeight),
                cornerRadius = CornerRadius(size.height * 0.07f),
            )
            drawRoundRect(
                color = accent.color.copy(alpha = 0.45f),
                topLeft = Offset(size.width * 0.22f, top + pageHeight * 0.12f),
                size = Size(size.width * 0.56f, pageHeight * 0.76f),
                cornerRadius = CornerRadius(size.height * 0.06f),
            )
        }
    }
}

/**
 * 液态玻璃那一组：同一条底栏画在四道竖纹上，透不透一眼就看出来。
 *
 * 缩略图不画真玻璃（那要真的模糊），画的是"底下那四道竖纹还能看见多少"——这就是三档的差别。
 */
@Composable
private fun GlassThumb(glass: FlGlass) {
    val scheme = MaterialTheme.colorScheme
    val tint = remember(scheme, glass) {
        if (glass == FlGlass.None) scheme.surfaceContainerHighest
        else scheme.dockGlassTint(hasBackdrop = true, barAlpha = null)
    }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        drawRoundRect(
            color = scheme.surfaceContainerLow,
            cornerRadius = CornerRadius(ThumbCorner.toPx()),
        )
        // 底下的内容：四道竖纹。
        repeat(4) { index ->
            drawRect(
                color = scheme.primary.copy(alpha = 0.35f),
                topLeft = Offset(size.width * (0.1f + index * 0.22f), size.height * 0.12f),
                size = Size(size.width * 0.12f, size.height * 0.5f),
            )
        }
        val barTop = size.height * 0.3f
        val barHeight = size.height * 0.34f
        // Standard frosts the whole sample. Extreme retains a sharp layer under the haze.
        if (glass == FlGlass.Standard) {
            drawRoundRect(
                color = scheme.surfaceContainerLow.copy(alpha = 0.55f),
                topLeft = Offset(size.width * 0.08f, barTop),
                size = Size(size.width * 0.84f, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f),
            )
        }
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.08f, barTop),
            size = Size(size.width * 0.84f, barHeight),
            cornerRadius = CornerRadius(barHeight / 2f),
        )
        if (glass != FlGlass.None) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.35f),
                topLeft = Offset(size.width * 0.08f, barTop),
                size = Size(size.width * 0.84f, barHeight),
                cornerRadius = CornerRadius(barHeight / 2f),
                style = Stroke(width = 1.4f),
            )
        }
    }
}

/** 旧版保存过的百分比也能在这里切回自动，零值只代表跟随玻璃档位。 */
@Composable
private fun NavBarOpacityChoices(percent: Int, onChange: (Int) -> Unit) {
    var draft by remember(percent) { mutableStateOf<Float?>(null) }
    val custom = percent > 0
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        FlSegmentedControl(
            segments = listOf(
                FlSegment("auto", stringResource(Res.string.theme_nav_opacity_auto)),
                FlSegment("custom", stringResource(Res.string.theme_text_scale_custom)),
            ),
            selectedIndex = if (custom) 1 else 0,
            onSelect = { index ->
                if (index == 0) onChange(0) else if (!custom) onChange(60)
            },
            insetHorizontal = ThemeRowInset,
        )
        if (custom) {
            val current = draft ?: percent.coerceIn(20, 100).toFloat()
            Row(
                modifier = Modifier.padding(horizontal = ThemeRowInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = current,
                    onValueChange = { draft = it },
                    onValueChangeFinished = { draft?.let { onChange(it.roundToInt()) } },
                    valueRange = 20f..100f,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${current.roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
    }
}

/** 色彩风格那一组的缩略图：同一支色相，按这一档派生出的主色 + 它上面的墨色圆点。 */
@Composable
private fun StyleThumb(accent: FlAccent, style: FlColorStyle) {
    val scheme = remember(accent, style) { accent.scheme(dark = false, style = style) }
    Canvas(modifier = Modifier.size(ThumbWidth, ThumbHeight)) {
        drawRoundRect(
            color = scheme.primary,
            cornerRadius = CornerRadius(ThumbCorner.toPx()),
        )
        drawCircle(
            color = scheme.onPrimary,
            radius = size.minDimension * 0.18f,
            center = Offset(size.width * 0.5f, size.height * 0.5f),
        )
    }
}
/** 字体那一组：各画一个「Aa」，用那一档的族。 */
@Composable
private fun FontThumb(family: FlFontFamily) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(ThumbWidth, ThumbHeight)
            .clip(RoundedCornerShape(ThumbCorner))
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val resolved = family.family
        val base = MaterialTheme.typography.headlineSmall
        Text(
            text = "Aa",
            style = if (resolved != null) base.copy(fontFamily = resolved) else base,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
    }
}

/**
 * 字号那一组：跟系统 / 自定义两格，下面一根滑块和一行当场会变的预览。
 *
 * 滑块拖动时只改本地值，松手才写设置：每动一格都落盘会在拖动过程中写几十次文件，
 * 而屏幕上那一行本来就是即时预览，不需要等设置回来。
 */
@Composable
private fun TextScaleChoices(
    percent: Int,
    custom: Boolean,
    onCustom: (Boolean) -> Unit,
    onPercent: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var draft by remember { mutableStateOf<Float?>(null) }
    val current = draft ?: textScaleOf(percent)

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        FlSegmentedControl(
            segments = listOf(
                FlSegment("system", stringResource(Res.string.theme_text_scale_system)),
                FlSegment("custom", stringResource(Res.string.theme_text_scale_custom)),
            ),
            selectedIndex = if (custom) 1 else 0,
            onSelect = { onCustom(it == 1) },
            insetHorizontal = ThemeRowInset,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ThemeRowInset, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.theme_text_scale_preview),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = (13 * current).sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(current * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Slider(
                value = current,
                onValueChange = { if (custom) draft = it },
                onValueChangeFinished = {
                    val value = draft
                    draft = null
                    if (value != null) onPercent((value * 100).toInt())
                },
                enabled = custom,
                valueRange = MinTextScale..MaxTextScale,
                // 0.05 一档：85、90、…、130 一共 9 个区间，所以中间 8 个刻度。
                steps = 8,
            )
        }
    }
}
/**
 * 色板：第一格「跟随系统」，中间十二支预设，最后一格「自定义」。
 *
 * 和 flclash 一致的地方：预设是裸圆点、选中那格用**自己的颜色**做外圈、勾压在小圆上；
 * 第一格带一支取色管角标，表示"这支不是我给的，是系统的"。
 * 最后一格是我们多出来的出口：flclash 是长按色板弹"编辑/删除"，这里换成永不消失的「+」，
 * 免得用户把十二支都删空之后没有入口再调。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeAccentPicker(
    selection: FlAccentChoice,
    presetFallback: FlAccent,
    customArgb: Int,
    onSelectPreset: (FlAccent) -> Unit,
    onSelectSystem: () -> Unit,
    onCustom: () -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ThemeRowInset, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 跟随系统：没有系统色时画成当前这一支，并在无障碍描述里说明"这台机器没有系统色"。
        AccentSwatch(
            color = if (selection.source == FlAccentSource.System) {
                selection.color
            } else {
                MaterialTheme.colorScheme.primary
            },
            label = stringResource(Res.string.theme_accent_system),
            selected = selection.source == FlAccentSource.System,
            eyedropper = true,
            onClick = onSelectSystem,
        )
        FlAccent.entries.forEach { preset ->
            AccentSwatch(
                color = preset.color,
                label = stringResource(Res.string.theme_accent) + " " + preset.label,
                selected = selection.source == FlAccentSource.Preset && selection.preset == preset,
                onClick = { onSelectPreset(preset) },
            )
        }
        val customColor = if (customArgb != 0) Color(customArgb) else presetFallback.color
        AccentSwatch(
            color = customColor,
            label = stringResource(Res.string.theme_accent_custom),
            selected = selection.source == FlAccentSource.Custom,
            plus = true,
            onClick = onCustom,
        )
    }
}

@Composable
private fun AccentSwatch(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    eyedropper: Boolean = false,
    plus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // The check has to read on amber and lime as well as on indigo.
    val check = if (color.relativeLuminance() > 0.45f) Color(0xFF16181D) else Color.White
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "swatch-check",
    )
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(AccentSwatchSize)
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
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
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> FlGlyphIcon(
                    glyph = FlGlyphs.check,
                    size = 18.dp,
                    tint = check,
                    fill = 1f,
                    modifier = Modifier.scale(checkScale),
                )
                plus -> FlGlyphIcon(
                    glyph = FlGlyphs.add,
                    size = 18.dp,
                    tint = check,
                    fill = 1f,
                )
            }
        }
        if (eyedropper) {
            // 取色管角标：这一格的颜色不是我们给的，是从系统里取来的。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                FlGlyphIcon(
                    glyph = FlGlyphs.eye,
                    size = 11.dp,
                    tint = scheme.onSurface,
                )
            }
        }
    }
}

/**
 * 取色器：色相 / 饱和度 / 明度三根滑块 + 十六进制输入 + 一支实时预览。
 *
 * 不用第三方调色盘：这里要的是"能挑出一支能当主题色的色"，三根滑块加一个手输的十六进制
 * 就够，而且不引入一个新依赖。十六进制那一格是手输的主入口——从截图里取色的人拿到的是
 * `#RRGGBB`，不是滑块上的位置。
 */
@Composable
private fun CustomColorDialog(
    initial: Color,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val start = remember(initial) { initial.toHsl() }
    var hue by remember { mutableStateOf(start.hue) }
    var saturation by remember { mutableStateOf(start.saturation) }
    var lightness by remember { mutableStateOf(start.lightness) }
    var hexField by remember { mutableStateOf(hexOf(initial)) }
    val color = hslToColor(hue, saturation, lightness)
    // 手输优先：正当的十六进制就以它为准，滑块回填，两边不打架。
    LaunchedEffect(hexField) {
        parseHex(hexField)?.let { argb ->
            val parsed = Color(argb).toHsl()
            if (parsed != Hsl(hue, saturation, lightness)) {
                hue = parsed.hue
                saturation = parsed.saturation
                lightness = parsed.lightness
            }
        }
    }
    val hexValid = parseHex(hexField) != null

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.theme_custom_color),
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.common_cancel))
            }
            TextButton(
                onClick = { onConfirm((parseHex(hexField) ?: color.toArgb())) },
                enabled = hexValid,
            ) {
                Text(stringResource(Res.string.common_confirm))
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(color),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = hexOf(color),
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        // 滑块一动就把十六进制那一格跟着改：两边是同一支色的两种写法，谁改都该看到另一边。
        ColorSlider(stringResource(Res.string.theme_custom_hue), hue, 0f, 360f) {
            hue = it
            hexField = hexOf(hslToColor(hue, saturation, lightness))
        }
        ColorSlider(stringResource(Res.string.theme_custom_saturation), saturation, 0f, 1f) {
            saturation = it
            hexField = hexOf(hslToColor(hue, saturation, lightness))
        }
        ColorSlider(stringResource(Res.string.theme_custom_lightness), lightness, 0f, 1f) {
            lightness = it
            hexField = hexOf(hslToColor(hue, saturation, lightness))
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = hexField,
            onValueChange = { hexField = it.take(9) },
            label = { Text(stringResource(Res.string.theme_custom_hex)) },
            isError = !hexValid,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ColorSlider(
    label: String,
    value: Float,
    from: Float,
    to: Float,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Slider(
            value = value.coerceIn(from, to),
            onValueChange = onChange,
            valueRange = from..to,
            modifier = Modifier.weight(1f),
        )
    }
}
