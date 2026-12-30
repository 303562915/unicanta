package io.github.samolego.canta.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.APP_NAME
import io.github.samolego.canta.data.app.Filter
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.clear_search
import io.github.samolego.canta.generated.resources.more_options
import io.github.samolego.canta.generated.resources.search
import io.github.samolego.canta.generated.resources.search_apps
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSearchField
import io.github.samolego.canta.ui.fl.FlTopBar
import io.github.samolego.canta.ui.menu.FilterToggleButton
import io.github.samolego.canta.ui.menu.MoreOptionsMenu
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * The root page's bar: FlClash's page toolbar, with the app's name as its large title
 * and the app list's own actions as round buttons at its end. Searching swaps the title
 * for a field on the raised surface, which is where FlClash puts a search that fills the
 * bar.
 */
@Composable
fun CantaTopBar(
    openBadgesInfoDialog: () -> Unit,
    navigateToPage: (route: String) -> Unit,
    appListViewModel: AppListViewModel,
    /** 选完分类的出口：列表页用它把「已停用」那一类翻到已停用页去。 */
    onPickFilter: (Filter) -> Unit = {},
    /** 列表行上「可卸 / 可停」那两枚标记开着没有；开关就在右上角那个菜单里。 */
    capabilityBadgesOn: Boolean = false,
    onToggleCapabilityBadges: () -> Unit = {},
    /** First-run tour anchors; reports the search button so it can be spotlighted. */
    guideAnchors: MainGuideAnchors? = null,
) {
    var showMoreOptionsMenu by remember { mutableStateOf(false) }
    // 初始展开态跟「有没有搜索词」走：离开列表页再回来时，searchQuery 还在（搜索不主动清空），
    // 有词就把搜索框展开显示，别让列表静默走搜索分支、看起来像筛选坏了。
    var searchActive by remember { mutableStateOf(appListViewModel.searchQuery.isNotEmpty()) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    FlTopBar(
        title = APP_NAME,
        titleContent = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                if (!searchActive) {
                    Text(
                        text = APP_NAME,
                        style = FlText.pageTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AnimatedVisibility(
                    visible = searchActive,
                    enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
                    exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FlSearchField(
                        value = appListViewModel.searchQuery,
                        onValueChange = { appListViewModel.searchQuery = it },
                        focusRequester = searchFocusRequester,
                        placeholder = stringResource(Res.string.search_apps),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        actions = {
            Box(
                modifier = Modifier.onGloballyPositioned {
                    guideAnchors?.search = it.boundsInRoot()
                },
            ) {
                FlBarButton(
                    glyph = if (searchActive) FlGlyphs.close else FlGlyphs.search,
                    contentDescription = stringResource(
                        if (searchActive) Res.string.clear_search else Res.string.search
                    ),
                    onClick = {
                        if (searchActive) {
                            appListViewModel.searchQuery = ""
                            searchActive = false
                        } else {
                            searchActive = true
                            guideAnchors?.onSearchClicked?.invoke()
                        }
                    },
                )
            }
            // 筛选按钮：图标反映当前筛法，点一下打开筛选菜单（勾选框 + 分类，默认展开）。
            FilterToggleButton(appListViewModel = appListViewModel, onPickFilter = onPickFilter)
            FlBarButton(
                glyph = FlGlyphs.more,
                contentDescription = stringResource(Res.string.more_options),
                selected = showMoreOptionsMenu,
                onClick = { showMoreOptionsMenu = !showMoreOptionsMenu },
            )

            MoreOptionsMenu(
                showMenu = showMoreOptionsMenu,
                showBadgeInfoDialog = openBadgesInfoDialog,
                navigateToPage = navigateToPage,
                onDismiss = { showMoreOptionsMenu = false },
            )
        },
    )

    LaunchedEffect(searchActive) {
        if (searchActive) {
            withFrameNanos { }
            searchFocusRequester.requestFocus()
            keyboard?.show()
        }
    }
}

@Composable
private fun SearchFieldVisibility(
    visible: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End),
        exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End),
        modifier = modifier,
    ) {
        FlSearchField(
            value = value,
            onValueChange = onValueChange,
            focusRequester = focusRequester,
            placeholder = stringResource(Res.string.search_apps),
            modifier = Modifier.width(212.dp),
        )
    }
}
