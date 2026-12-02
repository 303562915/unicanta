package io.github.samolego.canta.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.samolego.canta.ui.fl.FlAccent
import io.github.samolego.canta.ui.fl.FlColorStyle
import io.github.samolego.canta.ui.fl.FlFontFamily
import io.github.samolego.canta.ui.fl.FlTheme
import io.github.samolego.canta.ui.fl.FlTypography
import io.github.samolego.canta.ui.fl.pureBlack
import io.github.samolego.canta.ui.fl.scheme
import io.github.samolego.canta.ui.fl.withFamily
import io.github.samolego.canta.ui.locale.AppLocaleOverride

/** 这一棵树被缩放到的字号倍数；1 表示没有自定义（跟随系统无障碍字号）。 */
val LocalTextScale = staticCompositionLocalOf { 1f }

/**
 * Canta's theme. The palette, type scale and shapes are FlClash's, seeded with its
 * default accent `#007AFF`: the app looks the same on every phone rather than tinting
 * itself after the wallpaper. [accentColor] is the color picked in the settings — preset, custom or
 * read from the system — which only re-derives the accent roles and leaves the surfaces where\n * FlClash put them.
 *
 * [appLocale] 是设置里手动挑的界面语言（`zh-CN`、`en`…），`null` 表示跟随系统；见
 * [io.github.samolego.canta.ui.locale.AppLocale]。它顺手挂在这里，而不是在 `CantaApp` 里再包一层：
 * 换语言要把整页按新语言重起一遍，而这一层本来就是"整页"的入口，接线只有一处。
 *
 * 另外三件也挂在这一层，理由相同——它们都要**整棵树**一起变，而不是某一页自己画：
 * [pureBlack] 把深色那套的纸换成纯黑；[fontFamily] 换掉每一档字体的族；
 * [textScale] 缩放整棵树的字号（`null` = 跟随系统）。
 */
@Composable
fun CantaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 当前生效的种子色：预设、自定义或系统取色解出来的那一支（见 `resolveAccent`）。 */
    accentColor: Color = FlAccent.Default.color,
    appLocale: String? = null,
    pureBlack: Boolean = false,
    colorStyle: FlColorStyle = FlColorStyle.Vivid,
    fontFamily: FlFontFamily = FlFontFamily.System,
    textScale: Float? = null,
    content: @Composable () -> Unit
) {
    AppLocaleOverride(appLocale) {
        // 纯黑只对深色那一边有意义：浅色页面上把纸换成黑，读出来的不是"纯黑模式"而是坏界面。
        val scheme = remember(accentColor, darkTheme, pureBlack, colorStyle) {
            val base = accentColor.scheme(darkTheme, colorStyle)
            if (darkTheme && pureBlack) base.pureBlack() else base
        }
        val typography = remember(fontFamily) {
            fontFamily.family?.let { FlTypography.withFamily(it) } ?: FlTypography
        }
        val scale = textScale ?: 1f
        CompositionLocalProvider(LocalTextScale provides scale) {
            // 字号：只动 fontScale，密度本身不变——dp 尺寸、圆角、间距都还是原样，
            // 变的只有"一个字算多大"，这正是系统无障碍字号做的事。
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, density.fontScale * scale)
            ) {
                FlTheme(
                    darkTheme = darkTheme,
                    scheme = scheme,
                    typography = typography,
                    content = content,
                )
            }
        }
    }
}
