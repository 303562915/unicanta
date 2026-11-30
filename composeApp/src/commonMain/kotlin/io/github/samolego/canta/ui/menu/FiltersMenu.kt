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
import io.github.samolego.canta.generated.resources.filter_pick_category
import io.github.samolego.canta.generated.resources.filter_show_system
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * 应用列表顶栏那一个筛选按钮：**一个点击，四个状态**。
 *
 * ```
 * 机器人 ──点──▶ 九宫格 ──点──▶ 分类面板 ──选一类──▶ 漏斗
 *   ▲  只看系统     显示全部        │                     │
 *   │                              │                     │
 *   └──── 面板第一项「系统应用」◀───┴──── 点漏斗再开面板 ◀──┘
 * ```
 *
 * 1. 机器人（亮）= [Filter.system]，只看系统应用。装上应用就是这个状态（与原版 Canta 一致）。
 * 2. 九宫格 = [Filter.any]，系统 + 用户应用都在。
 * 3. 在「全部」上再点一下 → 弹分类面板：全部 / 系统应用 / 用户应用 / 未分类 / 已停用 /
 *    推荐卸载 / 进阶 / 专家 / 不安全。**面板点外面关掉就停在「全部」**——用户刚点的就是
 *    「全部」，把它退回只看系统是在跟人对着干；想再选就再点一下。
 * 4. 选中一类 → 漏斗（带色）。
 *
 * **分类选着的时候再点，也是开面板，不是清掉分类。** 之前那一下是"清掉分类、退回机器人"，
 * 于是选完一类之后这颗按钮就只剩"撤销"一个用处：想换一类得先撤销、再点一次回全部、再点一次
 * 才见到面板，三步之外还容易把刚才那类点没了。清空分类这件事改由面板第一项「全部」（或
 * 「系统应用」）承担：那个动作是"我选这一类"，说得清；按钮上的那一下则是"我要换一个看法"。
 *
 * 「看哪些应用」和「按哪一类筛」是同一件事，只有 [AppListViewModel.selectedFilter] 一个状态，
 * 没有并行的 `onlySystem` 布尔：两个开关同时生效时会出现「只看系统 + 用户应用 = 空列表」，
 * 用户看到的就是"选了没反应"。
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
    val filter = appListViewModel.selectedFilter
    // 漏斗 = 选中的是「分类」，不是「看哪些应用」的那两个视图。
    val filtering = filter != Filter.any && filter != Filter.system
    val scheme = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }

    val description = when {
        filtering -> "分类：${stringResource(filter.label)}"
        filter == Filter.system -> stringResource(Res.string.filter_show_system)
        else -> stringResource(Res.string.filter_pick_category)
    }
    val tint = if (filter == Filter.system) scheme.primary else scheme.onSurface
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
                        // 只有「只看系统」这一格是直接前进到「全部」的；其余两种（全部、已选
                        // 某一类）都打开面板。**已选分类时不再清空**——那一下以前是回到机器人，
                        // 于是选完一类这颗按钮就等于"撤销"，想换一类得撤销两次才见到面板。
                        if (filter == Filter.system) {
                            appListViewModel.selectedFilter = Filter.any
                        } else {
                            showMenu = true
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                filtering -> Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = description,
                    tint = scheme.primary,
                    modifier = Modifier.size(24.dp),
                )

                filter == Filter.system -> Icon(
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
            // 关掉面板只收起面板：视图留在「全部」，那是用户点进来的地方。
            onDismiss = { showMenu = false },
            onPick = { picked ->
                appListViewModel.selectedFilter = picked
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