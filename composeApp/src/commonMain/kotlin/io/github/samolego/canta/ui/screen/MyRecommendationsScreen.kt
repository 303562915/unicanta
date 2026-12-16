package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.my_recommendations_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import org.jetbrains.compose.resources.stringResource

/**
 * 我的应用推荐：把自己分享过的应用清单单独收在一页。
 *
 * 清单与发布表单复用 [SharePlanSection]（`mineOnly = true`），所以这里看到的就是
 * 「我管理、我分享」的那些清单；点开仍走 [SharedPlanDetailScreen]。
 */
@Composable
fun MyRecommendationsScreen(
    store: SharedPlanStore,
    platform: CantaPlatform,
    author: String = "",
    authorId: String = "",
    model: String = "",
    rom: String = "",
    loadApps: suspend () -> List<AppInfo> = { emptyList() },
    loadIcons: suspend () -> Map<String, ImageBitmap> = { emptyMap() },
    onOpenPlan: (Long) -> Unit = {},
    onNavigateBack: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.my_recommendations_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        SharePlanSection(
            store = store,
            platform = platform,
            author = author,
            authorId = authorId,
            model = model,
            rom = rom,
            loadApps = loadApps,
            loadIcons = loadIcons,
            onOpenPlan = onOpenPlan,
            mineOnly = true,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}
