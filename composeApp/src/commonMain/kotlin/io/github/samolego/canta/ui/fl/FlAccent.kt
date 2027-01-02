package io.github.samolego.canta.ui.fl

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * The accent colors the settings page offers: the twelve the reference app (tv) ships, the same
 * hues in the same order.
 *
 * [Blue] is FlClash's own `#007AFF`, i.e. the seed [FlPalette] was generated from, so a fresh
 * install draws exactly the palette in that file. Every other accent is derived from the base
 * scheme at runtime ([scheme]) instead of being precomputed: twelve seeds × two schemes would be
 * 24 hand-checked tables, and the derivation only touches the accent roles, which is what "theme
 * color" means — the paper the app is printed on stays FlClash's.
 */
enum class FlAccent(val argb: Int) {
    Blue(0xFF007AFF.toInt()),
    Red(0xFFF44336.toInt()),
    Orange(0xFFFF9800.toInt()),
    Amber(0xFFFFC107.toInt()),
    Lime(0xFFCDDC39.toInt()),
    Green(0xFF4CAF50.toInt()),
    Teal(0xFF009688.toInt()),
    Cyan(0xFF00BCD4.toInt()),
    Indigo(0xFF3F51B5.toInt()),
    Purple(0xFF9C27B0.toInt()),
    DeepPurple(0xFF673AB7.toInt()),
    Pink(0xFFE91E63.toInt());

    val color: Color get() = Color(argb)

    /** `#007AFF`: the label of a swatch, which carries no text of its own. */
    val label: String get() = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    companion object {
        /** What the app draws before anyone picks something: the FlClash accent. */
        val Default = Blue

        /** A stored ARGB value; 0 (nothing stored yet) and unknown values fall back to [Default]. */
        fun ofArgb(argb: Int): FlAccent = entries.firstOrNull { it.argb == argb } ?: Default
    }
}

/** The dark-mode choices of the settings page, in the order they are shown and stored. */
enum class FlThemeMode(val stored: Int) {
    System(0),
    Light(1),
    Dark(2),

    /**
     * 跟着一天的时段走：白天浅色、晚上深色（见 `isNightNow`）。给"不想手动切、也不想让系统
     * 定时任务管"的人用——很多 ROM 的「日落切换」要么没给、要么按日出日落算得偏，这里按钟点算。
     */
    Auto(3);

    companion object {
        fun ofStored(value: Int): FlThemeMode = entries.firstOrNull { it.stored == value } ?: System
    }
}

/**
 * The scheme this accent draws with, [dark] selecting the side.
 *
 * The default accent answers with [FlPalette]'s own tables, byte for byte: the app must look
 * exactly as it did before the setting existed until someone changes it.
 */
fun FlAccent.scheme(
    dark: Boolean,
    style: FlColorStyle = FlColorStyle.Vivid,
): ColorScheme = color.scheme(dark, style)

/**
 * 任意一支种子色的色板：预设色板之外，主题页的「自定义」和「跟随系统」也从这里进来。
 *
 * [FlAccent.Default]（FlClash 的 `#007AFF`）配 [FlColorStyle.Vivid] 时原样返回
 * [FlPalette] 自己的那两张表，一个字节都不差——没换过主题的安装看起来必须和以前完全一样。
 */
fun Color.scheme(
    dark: Boolean,
    style: FlColorStyle = FlColorStyle.Vivid,
): ColorScheme {
    val base = if (dark) FlPalette.dark else FlPalette.light
    if (this == FlAccent.Default.color && style == FlColorStyle.Vivid) return base
    return base.accented(this, dark, style)
}

/**
 * [base] with its accent roles re-derived from [seed]; surfaces, outlines and the error role are
 * left alone, so a card still sits on the same paper whatever the accent is.
 *
 * The tones follow FlClash's own relationship to its seed rather than Material's strict HCT
 * ladder: a light-mode primary lands in the 34–52% lightness band (bright enough to read as the
 * accent, dark enough for white ink on it), its container is the same hue washed out to near
 * paper, and the dark side mirrors that with a raised primary and a sunken container.
 */
private fun ColorScheme.accented(
    seed: Color,
    dark: Boolean,
    style: FlColorStyle,
): ColorScheme {
    val hsl = seed.toHsl()
    val hue = hsl.hue
    // 色系只改两件事：饱和度怎么算、主色落在哪个亮度带。其余角色照旧从这两个数派生，
    // 所以四档之间切，看到的差别正好是"这个主题有多艳、多亮"。
    val sat = when (style) {
        // 近灰的种子没有色相可放，饱和度兜一个下限，填色才看得见。
        FlColorStyle.Vivid -> hsl.saturation.coerceAtLeast(0.45f)
        FlColorStyle.Tonal -> (hsl.saturation * 0.62f).coerceAtLeast(0.16f)
        FlColorStyle.Content -> hsl.saturation.coerceAtLeast(0.30f)
        FlColorStyle.Monochrome -> 0.025f
    }
    val lightBand = when (style) {
        FlColorStyle.Vivid -> 0.34f..0.52f
        FlColorStyle.Tonal -> 0.38f..0.50f
        FlColorStyle.Content -> 0.30f..0.56f
        FlColorStyle.Monochrome -> 0.32f..0.46f
    }
    val darkBand = when (style) {
        FlColorStyle.Vivid -> 0.60f..0.78f
        FlColorStyle.Tonal -> 0.58f..0.72f
        FlColorStyle.Content -> 0.56f..0.80f
        FlColorStyle.Monochrome -> 0.62f..0.80f
    }
    return if (!dark) {
        val primary = hslToColor(hue, sat, hsl.lightness.coerceIn(lightBand.start, lightBand.endInclusive))
        copy(
            primary = primary,
            onPrimary = inkOn(primary),
            primaryContainer = hslToColor(hue, sat * 0.55f, 0.88f),
            onPrimaryContainer = hslToColor(hue, sat, 0.22f),
            inversePrimary = hslToColor(hue, sat, 0.72f),
            secondary = hslToColor(hue, sat * 0.42f, 0.36f),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = hslToColor(hue, sat * 0.55f, 0.82f),
            onSecondaryContainer = hslToColor(hue, sat * 0.80f, 0.20f),
            surfaceTint = primary,
        )
    } else {
        val primary = hslToColor(hue, sat, hsl.lightness.coerceIn(darkBand.start, darkBand.endInclusive))
        copy(
            primary = primary,
            onPrimary = inkOn(primary),
            primaryContainer = hslToColor(hue, sat * 0.75f, 0.30f),
            onPrimaryContainer = hslToColor(hue, sat * 0.60f, 0.90f),
            inversePrimary = hslToColor(hue, sat, 0.44f),
            secondary = hslToColor(hue, sat * 0.48f, 0.74f),
            onSecondary = hslToColor(hue, sat, 0.16f),
            secondaryContainer = hslToColor(hue, sat * 0.55f, 0.28f),
            onSecondaryContainer = hslToColor(hue, sat * 0.50f, 0.84f),
            surfaceTint = primary,
        )
    }
}

/** Which ink reads on [fill]: near-black on the bright accents (amber, lime), white elsewhere. */
private fun inkOn(fill: Color): Color =
    if (fill.relativeLuminance() > 0.45f) Color(0xFF16181D) else Color(0xFFFFFFFF)

/**
 * Perceived brightness of a color, 0–1.
 *
 * Compose 1.12 removed `Color.luminance()`, and this is the one thing the theme needed out of it:
 * which ink a fill can carry.
 */
fun Color.relativeLuminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/** A color as hue (0–360°), saturation and lightness (both 0–1). */
data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

fun Color.toHsl(): Hsl {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val lightness = (max + min) / 2f
    val delta = max - min
    if (delta <= 0f) return Hsl(0f, 0f, lightness)
    val saturation = if (lightness > 0.5f) delta / (2f - max - min) else delta / (max + min)
    val hue = when (max) {
        red -> (green - blue) / delta + if (green < blue) 6f else 0f
        green -> (blue - red) / delta + 2f
        else -> (red - green) / delta + 4f
    } * 60f
    return Hsl(hue, saturation, lightness)
}

/** HSL（色相 0–360、饱和/明度 0–1）拼回一支色；取色器三根滑块用它。 */
fun hslToColor(hue: Float, saturation: Float, lightness: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val l = lightness.coerceIn(0f, 1f)
    val chroma = (1f - abs(2f * l - 1f)) * s
    val second = chroma * (1f - abs((h / 60f) % 2f - 1f))
    val (r, g, b) = when {
        h < 60f -> Triple(chroma, second, 0f)
        h < 120f -> Triple(second, chroma, 0f)
        h < 180f -> Triple(0f, chroma, second)
        h < 240f -> Triple(0f, second, chroma)
        h < 300f -> Triple(second, 0f, chroma)
        else -> Triple(chroma, 0f, second)
    }
    val m = l - chroma / 2f
    return Color(r + m, g + m, b + m)
}