package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlPalette
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class FloatingPillBarTest {
    private val tabs = listOf(
        BottomBarItem("home", FlGlyphs.dashboard, "Home", true),
        BottomBarItem("rules", FlGlyphs.rules, "Rules", false),
        BottomBarItem("settings", FlGlyphs.settings, "Settings", false),
    )

    @Test
    fun pageColorShowsThroughThePillOnlyWhenGlassIsEnabled() = runComposeUiTest {
        var page by mutableStateOf(Color.Red)
        var glass by mutableStateOf(FlGlass.ofStored(0))
        var capture by mutableStateOf(true)
        var opacity by mutableStateOf<Float?>(null)
        setContent {
            MaterialTheme(colorScheme = FlPalette.light) {
                val backdrop = if (capture) rememberDockBackdrop(glass) else null
                Box(Modifier.size(360.dp, 160.dp).testTag("page"), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxSize().dockBackdrop(backdrop).background(page))
                    FloatingPillBar(tabs, onSelect = {}, glass = glass, backdrop = backdrop, barAlpha = opacity)
                }
            }
        }

        fun sample(background: Color): Color {
            runOnIdle { page = background }
            waitForIdle()
            val pixels = onNodeWithTag("page").captureToImage().toPixelMap()
            // Halfway up the 62 dp pill, in the gap between the last two icons.
            return pixels[pixels.width * 65 / 100, pixels.height * 108 / 160]
        }

        assertEquals(sample(Color.Red), sample(Color.Blue))

        for (mode in listOf(FlGlass.Extreme, FlGlass.Standard)) {
            runOnIdle { glass = mode }
            val red = sample(Color.Red)
            val blue = sample(Color.Blue)
            assertTrue(red.red - blue.red in 0.14f..0.8f, "$mode: $red vs $blue")
            assertTrue(blue.blue - red.blue in 0.14f..0.8f, "$mode: $red vs $blue")
        }
        runOnIdle { opacity = 1f }
        assertEquals(sample(Color.Red), sample(Color.Blue))
        runOnIdle {
            opacity = null
            capture = false
        }
        assertTrue(sample(Color.Red).red - sample(Color.Blue).red in 0.14f..0.35f)
        runOnIdle { glass = FlGlass.None }
        assertEquals(sample(Color.Red), sample(Color.Blue))
    }

    @Test
    fun solidPillStaysOpaqueWhilePressedAndRestoresAfterRelease() = runComposeUiTest {
        var page by mutableStateOf(Color.Red)
        setContent {
            MaterialTheme(colorScheme = FlPalette.light) {
                val backdrop = rememberDockBackdrop(FlGlass.None)
                Box(Modifier.size(360.dp, 160.dp).testTag("page"), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxSize().dockBackdrop(backdrop).background(page))
                    FloatingPillBar(
                        items = tabs.take(1),
                        onSelect = {},
                        glass = FlGlass.None,
                        lensSeeThrough = true,
                        backdrop = backdrop,
                        modifier = Modifier.testTag("dock"),
                    )
                }
            }
        }

        fun sample(background: Color): Color {
            runOnIdle { page = background }
            waitForIdle()
            val pixels = onNodeWithTag("page").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height * 68 / 100]
        }

        assertEquals(sample(Color.Red), sample(Color.Blue))
        fun edge(background: Color): Color {
            runOnIdle { page = background }
            waitForIdle()
            val pixels = onNodeWithTag("page").captureToImage().toPixelMap()
            return pixels[pixels.width * 35 / 100, pixels.height * 68 / 100]
        }
        val idleRed = edge(Color.Red)
        val idleBlue = edge(Color.Blue)
        assertTrue(idleRed.red - idleBlue.red > 0.5f, "idle edge should be outside the pill: $idleRed vs $idleBlue")
        assertTrue(idleBlue.blue - idleRed.blue > 0.5f, "idle edge should be outside the pill: $idleRed vs $idleBlue")

        onNodeWithTag("dock").performTouchInput { down(center) }
        mainClock.advanceTimeBy(500)
        val heldRed = sample(Color.Red)
        val heldBlue = sample(Color.Blue)
        assertEquals(heldRed, heldBlue, "pressed pill must stay opaque: $heldRed vs $heldBlue")
        val heldEdgeRed = edge(Color.Red)
        val heldEdgeBlue = edge(Color.Blue)
        assertTrue(abs(heldEdgeRed.red - heldEdgeBlue.red) < 0.1f, "pressed pill should expand over the edge: $heldEdgeRed vs $heldEdgeBlue")
        assertTrue(abs(heldEdgeRed.blue - heldEdgeBlue.blue) < 0.1f, "pressed pill should expand over the edge: $heldEdgeRed vs $heldEdgeBlue")
        onNodeWithTag("dock").performTouchInput { up() }
        mainClock.advanceTimeBy(500)
        assertEquals(sample(Color.Red), sample(Color.Blue))
        val releasedRed = edge(Color.Red)
        val releasedBlue = edge(Color.Blue)
        assertTrue(releasedRed.red - releasedBlue.red > 0.5f, "released edge should be outside the pill: $releasedRed vs $releasedBlue")
        assertTrue(releasedBlue.blue - releasedRed.blue > 0.5f, "released edge should be outside the pill: $releasedRed vs $releasedBlue")
    }

    @Test
    fun dockedIndicatorStaysOpaqueOnReleaseOrWhenThePressLeavesTheTab() = runComposeUiTest {
        var page by mutableStateOf(Color.Red)
        setContent {
            MaterialTheme(colorScheme = FlPalette.light) {
                val backdrop = rememberDockBackdrop(FlGlass.None)
                Box(Modifier.size(360.dp, 160.dp).testTag("page"), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxSize().dockBackdrop(backdrop).background(page))
                    FloatingPillBar(
                        items = tabs,
                        onSelect = {},
                        style = FlNavBarStyle.Docked,
                        glass = FlGlass.None,
                        lensSeeThrough = true,
                        backdrop = backdrop,
                        modifier = Modifier.testTag("dock"),
                    )
                }
            }
        }

        fun sample(background: Color, x: Float = 1f / 6f): Color {
            runOnIdle { page = background }
            waitForIdle()
            val pixels = onNodeWithTag("page").captureToImage().toPixelMap()
            return pixels[(pixels.width * x).toInt(), pixels.height * 3 / 4]
        }

        assertEquals(sample(Color.Red), sample(Color.Blue))
        assertEquals(sample(Color.Red, x = 0.5f), sample(Color.Blue, x = 0.5f))

        onNodeWithTag("dock").performTouchInput { down(Offset(width / 6f, height / 2f)) }
        mainClock.advanceTimeBy(100)
        val heldRed = sample(Color.Red)
        val heldBlue = sample(Color.Blue)
        assertEquals(heldRed, heldBlue, "pressed indicator must stay opaque: $heldRed vs $heldBlue")
        assertEquals(sample(Color.Red, x = 0.5f), sample(Color.Blue, x = 0.5f))

        onNodeWithTag("dock").performTouchInput { up() }
        assertEquals(sample(Color.Red), sample(Color.Blue))

        onNodeWithTag("dock").performTouchInput { down(Offset(width / 6f, height / 2f)) }
        mainClock.advanceTimeBy(100)
        assertEquals(sample(Color.Red), sample(Color.Blue))
        onNodeWithTag("dock").performTouchInput { moveTo(Offset(width / 6f, -height / 2f)) }
        assertEquals(sample(Color.Red), sample(Color.Blue))
        onNodeWithTag("dock").performTouchInput { up() }
    }

    @Test
    fun dockedBarOccupiesExactlyTheSpaceReservedByThePage() = runComposeUiTest {
        var reservedPx = 0
        setContent {
            val inset = dockedBarInset()
            reservedPx = with(LocalDensity.current) { inset.roundToPx() }
            Box(Modifier.size(360.dp, 160.dp), contentAlignment = Alignment.BottomCenter) {
                FloatingPillBar(tabs, onSelect = {}, style = FlNavBarStyle.Docked, modifier = Modifier.testTag("dock"))
            }
        }
        waitForIdle()
        assertEquals(reservedPx, onNodeWithTag("dock").fetchSemanticsNode().size.height)
    }
}
