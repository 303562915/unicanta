package io.github.samolego.canta.ui.web

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Lucide SVG 图标（ISC License；部分源自 Feather，MIT License；https://github.com/lucide-icons/lucide）。
 * 以官方 24×24 SVG pathData 向量化，统一浏览器工具栏与底部面板。
 */
internal object BrowserIcons {
    val Search = lucide("search", "m21 21-4.34-4.34", "M11 19a8 8 0 1 1 0-16 8 8 0 0 1 0 16")
    val Bookmark = lucide("bookmark", "M17 3a2 2 0 0 1 2 2v15a1 1 0 0 1-1.496.868l-4.512-2.578a2 2 0 0 0-1.984 0l-4.512 2.578A1 1 0 0 1 5 20V5a2 2 0 0 1 2-2z")
    val BookmarkCheck = lucide("bookmark-check", "M17 3a2 2 0 0 1 2 2v15a1 1 0 0 1-1.496.868l-4.512-2.578a2 2 0 0 0-1.984 0l-4.512 2.578A1 1 0 0 1 5 20V5a2 2 0 0 1 2-2z", "m9 10 2 2 4-4")
    val History = lucide("clock-3", "M12 6v6h4", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20")
    val Refresh = lucide("refresh-cw", "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5", "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5")
    val Home = lucide("house", "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8", "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val ArrowLeft = lucide("arrow-left", "m12 19-7-7 7-7", "M19 12H5")
    val ArrowRight = lucide("arrow-right", "M5 12h14", "m12 5 7 7-7 7")
    val Menu = lucide("menu", "M4 5h16", "M4 12h16", "M4 19h16")
    val External = lucide("external-link", "M15 3h6v6", "M10 14 21 3", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6")
    val Share = lucide("share-2", "M18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z", "M6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z", "M18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z", "m8.59 13.51 6.83 3.98", "m15.41 6.51-6.82 3.98")
    val Copy = lucide("copy", "M8 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2Z", "M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2")
    val Trash = lucide("trash", "M10 11v6", "M14 11v6", "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6", "M3 6h18", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2")
    val Close = lucide("x", "M18 6 6 18", "m6 6 12 12")
    val Lock = lucide("lock-keyhole", "M7 10V7a5 5 0 0 1 10 0v3", "M3 10h18v12H3z", "M12 16v.01")
    val CloudUpload = lucide("cloud-upload", "M12 13v8", "M5 16.75A7 7 0 1 1 15.71 9h1.79a4.5 4.5 0 0 1 1.5 8.742", "m9 16 3-3 3 3")
    val CloudDownload = lucide("cloud-download", "M12 21v-8", "M5 16.748A7 7 0 1 1 15.71 9h1.79a4.5 4.5 0 0 1 1.5 8.742", "m9 18 3 3 3-3")
    val Pencil = lucide("pencil", "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z", "m15 5 4 4")
    val Globe = lucide("globe", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20Z", "M2 12h20", "M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10Z")
    val Import = lucide("file-down", "M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.704.706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2z", "M14 2v5a1 1 0 0 0 1 1h5", "M12 18v-6", "m9 15 3 3 3-3")

    private fun lucide(name: String, vararg pathData: String): ImageVector =
        ImageVector.Builder(
            name = "Lucide$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = pathData.flatMap { PathParser().parsePathString(it).toNodes() },
                fill = null,
                stroke = SolidColor(androidx.compose.ui.graphics.Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
}
