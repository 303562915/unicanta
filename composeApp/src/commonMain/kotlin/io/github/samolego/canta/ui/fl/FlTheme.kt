package io.github.samolego.canta.ui.fl

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The scheme the app is drawing with, for the few places that need more than Material's roles. */
val LocalFlColorScheme = staticCompositionLocalOf { FlPalette.light }

/** Corner radii, from the sheet down to a chip, in FlClash's scale. */
val FlShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Canta's theme: FlClash's palette, type scale and shapes, in the platform's dark mode.
 *
 * There is no Material You here on purpose — the app draws the colors FlClash's default
 * accent generates, so it looks the same on every phone and matches the reference on the
 * ones that would otherwise tint themselves after the wallpaper. The one accent the user
 * picks in the settings is the app's own choice, not the wallpaper's: see [FlAccent].
 */
@Composable
fun FlTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** The accent picked in the settings; [FlAccent.Default] is FlClash's own table. */
    accent: FlAccent = FlAccent.Default,
    /**
     * 直接用的色板；`null` 就按 [accent] + [darkTheme] 算。
     *
     * 纯黑模式从这里进来：它要在 accent 派生出的深色色板上再把纸换成 `#000000`，
     * 那是 [FlAccent] 不知道的事（见 [pureBlack]）。
     */
    scheme: ColorScheme? = null,
    /** 直接用的字体档；默认 [FlTypography]。换字体从这里进来（见 [withFamily]）。 */
    typography: Typography = FlTypography,
    content: @Composable () -> Unit,
) {
    val resolved = scheme ?: accent.scheme(darkTheme)
    CompositionLocalProvider(LocalFlColorScheme provides resolved) {
        MaterialTheme(
            colorScheme = resolved,
            typography = typography,
            shapes = FlShapes,
            content = content,
        )
    }
}

/** The success fill of the current scheme. */
@Composable
fun successColor(): Color =
    if (LocalFlColorScheme.current.isDark) FlPalette.darkSuccess else FlPalette.lightSuccess

/** The warning fill of the current scheme. */
@Composable
fun warningColor(): Color =
    if (LocalFlColorScheme.current.isDark) FlPalette.darkWarning else FlPalette.lightWarning
