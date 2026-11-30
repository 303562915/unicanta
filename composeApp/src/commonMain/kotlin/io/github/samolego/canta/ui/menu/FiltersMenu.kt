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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import io.github.samolego.canta.generated.resources.filter_pick_category
import io.github.samolego.canta.generated.resources.filter_show_system
import io.github.samolego.canta.generated.resources.only_system
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * 应用列表顶栏那一个筛选按钮：**一个点击，四个状态，循环**。
 *
 * ```
 * 机器人 ──点──▶ 九宫格 ──点──▶ 筛选菜单 ──选一类──▶ 漏斗
 *  只看系统       显示全部      勾选框 + 分类         按分类筛
 *   ▲                         （这是一次动作，          │
 *   └──────────────────── 点一下清掉 ─────────────────┘
 * ```
 *
 * 菜单本身就是原版 Canta 那一份：**上面一行勾选框「仅显示系统应用」，下面一行「分类 ▾」
 * 展开分类列表**（全部 / 用户应用 / 未分类 / 已停用 / 推荐卸载 / 进阶 / 专家 / 不安全）。
 *
 * 两个维度（[AppListViewModel.onlySystem] 与 [AppListViewModel.selectedFilter]）都能生效，
 * 但**不允许叠成空列表**：
 *
 * - 选分类 → 自动取消勾选。分类自己就决定看哪些应用；不取消的话「用户应用」在勾着系统时
 *   一条都出不来，用户看到的就是"选了没反应"（这条反馈就是这么来的）。
 * - 勾上「只看系统」→ 把分类清回「全部」，理由同上，反过来也一样。
 *
 * 三个 tab（已安装 / 未安装 / 已停用）共用同一份筛选状态，所以切 tab 时选中的分类留着，
 * 只是每页按自己能匹配上的条目筛（「已停用」那一类由列表页负责翻到对应 tab）。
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
    // 漏斗 = 正在按分类筛（「只看系统」是另一个维度，不算分类）。
    val filtering = filter != Filter.any
    val scheme = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }

    val description = when {
        filtering -> "分类：${stringResource(filter.label)}"
        onlySystem -> stringResource(Res.string.filter_show_system)
        else -> stringResource(Res.string.filter_pick_category)
    }
    val tint = if (filtering || onlySystem) scheme.primary else scheme.onSurface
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
                            // 分类筛完再点：清掉分类、回到只看系统，漏斗 → 机器人，闭环。
                            filtering -> {
                                appListViewModel.selectedFilter = Filter.any
                                appListViewModel.onlySystem = true
                            }
                            onlySystem -> appListViewModel.onlySystem = false
                            // 全部 → 筛选菜单。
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

                onlySystem -> Icon(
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
        FilterMenu(
            expanded = showMenu,
            onlySystem = onlySystem,
            selected = filter,
            onToggleSystem = { checked ->
                appListViewModel.onlySystem = checked
                // 勾上「只看系统」就把分类清回「全部」：两个维度叠在一起只会得到空列表。
                if (checked) appListViewModel.selectedFilter = Filter.any
            },
            onPick = { picked ->
                appListViewModel.selectedFilter = picked
                // 分类自己决定看哪些应用，所以选分类时取消「只看系统」。
                appListViewModel.onlySystem = false
                showMenu = false
                onPickFilter(picked)
            },
            onDismiss = { showMenu = false },
        )
    }
}

/**
 * 筛选菜单：**第一行是勾选框（仅显示系统应用），第二行是分类，点开才出分类列表**。
 *
 * 这是原版 Canta 的形态，保留它的顺序：先决定"看哪些应用"，再决定"看哪一类"。
 * 用 DropdownMenu 而不是对话框：它是"在列表上换一个看法"，选完立刻看到结果，不该盖住整页。
 */
@Composable
private fun FilterMenu(
    expanded: Boolean,
    onlySystem: Boolean,
    selected: Filter,
    onToggleSystem: (Boolean) -> Unit,
    onPick: (Filter) -> Unit,
    onDismiss: () -> Unit,
) {
    // 每次重新打开菜单都从"分类收起"开始，别把上一轮展开的样子留在那儿。
    var categoriesOpen by remember(expanded) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.width(220.dp),
    ) {
        // 1) 勾选框：只看系统应用。
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(Res.string.only_system),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // 整行都能点，勾选框只当指示器，所以 onCheckedChange 传 null。
                    Checkbox(checked = onlySystem, onCheckedChange = null)
                }
            },
            onClick = { onToggleSystem(!onlySystem) },
        )

        HorizontalDivider()

        // 2) 分类：点一下展开/收起。
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(selected.label),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Icon(
                        imageVector = if (categoriesOpen) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            onClick = { categoriesOpen = !categoriesOpen },
        )

        if (categoriesOpen) {
            Filter.availableFilters.forEach { option ->
                // 勾着「只看系统」时，分类里的「全部」不算选中——此刻看的不是全部。
                val isSelected = option == selected && !(option == Filter.any && onlySystem)
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                        ) {
                            Text(
                                text = stringResource(option.label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isSelected) scheme.primary else scheme.onSurface,
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = scheme.primary,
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
}
