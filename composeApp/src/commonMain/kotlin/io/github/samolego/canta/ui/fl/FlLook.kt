package io.github.samolego.canta.ui.fl

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/**
 * FlClash's theme page, the half that is not the accent and the dark mode: the bar's shape,
 * its glass, the tab animation, the paper's blackness, the typeface and the text size.
 *
 * Every one of them is a plain stored number or string, read through a `when` in the settings
 * file — same as `FlThemeMode` — so an install that never opened the page keeps exactly what
 * it had.
 */

/**
 * 色彩风格（FlClash 主题页「主题色」那张卡下面的「色彩风格」）。
 *
 * 它和"主题色"是两件事：色相由色板决定，**这一格决定同一支色相有多艳、主色落在哪个亮度带**。
 * flclash 把它交给 `seededColorScheme`；这里由 `FlAccent.scheme` 自己派生（见 `accented`）。
 */
enum class FlColorStyle(val stored: Int) {
    /** 出厂：饱和度兜底 0.45，主色在 34–52% 亮度带。 */
    Vivid(0),
    /** 柔和：饱和度压到六成，亮带收窄，整体更像低饱和的高级灰调。 */
    Tonal(1),
    /** 内容：以种子自己的饱和度为底（只兜 0.30），主色可以更暗或更亮。 */
    Content(2),
    /** 单色：几乎抽掉色相，只剩明度差。 */
    Monochrome(3);

    companion object {
        fun ofStored(value: Int): FlColorStyle =
            entries.firstOrNull { it.stored == value } ?: Vivid
    }
}

/** 底栏形态，照 FlClash 主题页的「导航栏样式」：悬浮胶囊 / 停靠整条。 */
enum class FlNavBarStyle(val stored: Int) {
    Floating(0),
    Docked(1);

    companion object {
        fun ofStored(value: Int): FlNavBarStyle =
            entries.firstOrNull { it.stored == value } ?: Floating
    }
}

/**
 * 液态玻璃强度，照 FlClash 的「液态玻璃」三档。
 *
 * 0 是出厂、也是这一页以前唯一的样子（半透明底 + 顶部高光 + 一圈亮边）；
 * 关是实底；超强则更透、光边更亮、选中胶囊更像一块浮起来的玻璃。
 */
enum class FlGlass(val stored: Int) {
    Standard(0),
    None(1),
    Ultra(2);

    companion object {
        fun ofStored(value: Int): FlGlass = entries.firstOrNull { it.stored == value } ?: Standard
    }
}

/** 底栏各页之间的切换动画，照 FlClash 的「选项卡动画」：滑动 / 淡入。 */
enum class FlTabAnimation(val stored: Int) {
    Fade(0),
    Slide(1);

    companion object {
        fun ofStored(value: Int): FlTabAnimation = entries.firstOrNull { it.stored == value } ?: Fade
    }
}

/**
 * 界面字体。空串是系统那一套；另外三个是 Compose 自带的通用族 —— 它们在任何平台上都解析得到，
 * 不像打包字体那样要为两个字重各塞一份文件。
 *
 * 存的是族名（`serif`）而不是枚举序号：以后加字体，序号一挪，已经选过的人会被换到别的字体上。
 */
enum class FlFontFamily(val stored: String, val id: String) {
    System("", "system"),
    Serif("serif", "serif"),
    Monospace("monospace", "monospace"),
    Cursive("cursive", "cursive");

    /** The Compose family this draws with; [System] is `null`, i.e. leave the styles alone. */
    val family: FontFamily?
        get() = when (this) {
            System -> null
            Serif -> FontFamily.Serif
            Monospace -> FontFamily.Monospace
            Cursive -> FontFamily.Cursive
        }

    companion object {
        fun ofStored(value: String): FlFontFamily =
            entries.firstOrNull { it.stored == value.trim().lowercase() } ?: System
    }
}

/** 文本缩放的上下限与步长，照 FlClash 的 0.85–1.30、每档 0.05。 */
const val MinTextScale = 0.85f
const val MaxTextScale = 1.30f
const val TextScaleStep = 0.05f

/** 存的百分比（85–130）换成倍数；0 或越界的值当 1（系统那一档）。 */
fun textScaleOf(percent: Int): Float = when {
    percent <= 0 -> 1f
    else -> (percent / 100f).coerceIn(MinTextScale, MaxTextScale)
}

/** 倍数换回存的百分比，落在 [MinTextScale]–[MaxTextScale] 之内。 */
fun textScalePercentOf(scale: Float): Int =
    (scale.coerceIn(MinTextScale, MaxTextScale) * 100).toInt()

/**
 * The dark scheme with its paper turned to true black, which is what FlClash's 「纯黑模式」 does:
 * only the surfaces go black, the ink stays where it was, so text keeps its contrast and the
 * accent still reads. The raised levels keep a little separation (`#0A0A0A`…`#1C1C1C`) because
 * a card that is also `#000000` disappears into the page it sits on.
 */
fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF1F1F1F),
    surfaceBright = Color(0xFF262626),
    surfaceDim = Color(0xFF000000),
    surfaceVariant = Color(0xFF1A1A1A),
)

/** Every type role of [FlTypography] in [family], so one choice reaches every page. */
fun Typography.withFamily(family: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = family)
    return Typography(
        displayLarge = displayLarge.f(),
        displayMedium = displayMedium.f(),
        displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(),
        headlineMedium = headlineMedium.f(),
        headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(),
        titleMedium = titleMedium.f(),
        titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(),
        bodyMedium = bodyMedium.f(),
        bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(),
        labelMedium = labelMedium.f(),
        labelSmall = labelSmall.f(),
    )
}
