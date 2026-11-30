package io.github.samolego.canta.ui.menu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.Filter
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.filter_show_all
import io.github.samolego.canta.generated.resources.filter_show_system
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * 应用列表顶栏那一个筛选按钮：**一个点击，四个状态，循环**。
 *
 * 1. 亮着的机器人 = 只显示系统应用（分类是「全部」）。
 * 2. 点一下 → 暗着的九宫格 = 显示全部（系统 + 用户应用）。
 * 3. 再点一下 → **打开分类面板**：全部 / 系统应用 / 用户应用 / 未分类 / 已停用 /
 *    推荐卸载 / 进阶 / 专家 / 不安全。面板被点外面关掉也回到状态 1。
 * 4. 选一个分类 → 图标变成漏斗、带颜色，表示"正在按分类筛"。
 * 5. 再点一下 → 清掉分类、回到状态 1（机器人），于是 系统 → 全部 → 面板 → 分类 → 系统 绕回原点。
 *
 * 选分类时会**顺手把「只看系统应用」关掉**：分类自己就决定了看哪些应用，再叠加一层
 * 「只看系统」的话，「用户应用」「未分类」这类分类会一条都出不来（用户反馈的
 * 「选了没反应，还是只有系统应用」就是这个）。
 *
 * 三个 tab（已安装 / 未安装 / 已停用）共用同一份筛选状态，所以切 tab 时选中的分类留着，
 * 只是每页按自己能匹配上的条目筛。
 *
 * 几何、按压动画与 [io.github.samolego.canta.ui.fl.FlBarButton] 逐项一致，混在顶栏里看不出区别。
 */
@Composable
fun FilterToggleButton(
    appListViewModel: AppListViewModel,
    /**
     * 选完分类之后叫一声，让页面去做只有它做得到的事：「已停用」这个分类只在已停用那一页
     * 有东西可看，列表页得把页翻过去（见 MainScreen 的那个 lambda）。
     */
    onPickFilter: (Filter) -> Unit = {},
) {
    val onlySystem = appListViewModel.onlySystem
    val filter = appListViewModel.selectedFilter
    // 分类生效 = 选中的是除「全部 / 系统应用」以外的分类。这两个不是"按分类筛"，是看哪些应用。
    val filtering = filter != Filter.any && filter != Filter.system
    val systemView = !filtering && (filter == Filter.system || onlySystem)
    val scheme = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }

    val description = when {
        filtering -> "分类：${stringResource(filter.label)}"
        systemView -> stringResource(Res.string.filter_show_system)
        else -> stringResource(Res.string.filter_show_all)
    }
    val tint = if (filtering || systemView) scheme.primary else scheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "filter-button-press",
    )
    Box {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(44.dp)
                .scale(pressScale)
                .clip(CircleShape)
                .drawBehind { drawCircle(FlSurfaceLevel.Page.raised.colorOf(scheme)) }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = description,
                    onClick = {
                        when {
                            // 分类筛完再点：清掉分类、同时退回只看系统，状态 4 → 状态 1，闭环。
                            filtering -> {
                                appListViewModel.selectedFilter = Filter.any
                                appListViewModel.onlySystem = true
                            }
                            // 只看系统 → 全部（系统 + 用户）。
                            systemView -> {
                                appListViewModel.selectedFilter = Filter.any
                                appListViewModel.onlySystem = false
                            }
                            // 全部 → 分类面板（状态 3）。
                            else -> showMenu = true
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                filtering -> Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = description,
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )

                systemView -> Icon(
                    imageVector = Icons.Default.Android,
                    contentDescription = description,
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )

                else -> Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = description,
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        CategoryFilterMenu(
            expanded = showMenu,
            selected = filter,
            // 没选分类就关掉面板：退回状态 1，别停在"全部"上反复弹面板。
            onDismiss = {
                showMenu = false
                appListViewModel.selectedFilter = Filter.any
                appListViewModel.onlySystem = true
            },
            onPick = { picked ->
                appListViewModel.selectedFilter = picked
                // 分类自己决定看哪些应用；不关掉「只看系统」的话，「用户应用」「未分类」
                // 这些分类会被再过滤一遍，列表看起来就是"选了没反应"。
                appListViewModel.onlySystem = false
                showMenu = false
                onPickFilter(picked)
            },
        )
    }
}

/**
 * 分类面板：一行一个分类，当前那个打勾。
 *
 * 用 DropdownMenu 而不是对话框：它是"在列表上换一个看法"，选完立刻看到结果，不该盖住整页。
 */
@Composable
private fun CategoryFilterMenu(
    expanded: Boolean,
    selected: Filter,
    onDismiss: () -> Unit,
    onPick: (Filter) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.width(200.dp),
    ) {
        Filter.availableFilters.forEach { option ->
            val isSelected = option == selected
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(option.label),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                onClick = { onPick(option) },
            )
        }
    }
}