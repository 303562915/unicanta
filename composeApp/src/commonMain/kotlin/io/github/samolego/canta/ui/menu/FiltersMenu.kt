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
import androidx.compose.material.icons.filled.Person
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
import io.github.samolego.canta.generated.resources.filter_any
import io.github.samolego.canta.generated.resources.filter_category
import io.github.samolego.canta.generated.resources.only_system
import io.github.samolego.canta.generated.resources.only_user
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import org.jetbrains.compose.resources.stringResource

/**
 * 应用列表顶栏那一个筛选按钮：**点一下就打开筛选菜单**，不再循环切状态。
 *
 * 图标只是反映当前在筛什么：九宫格 = 显示全部，机器人 = 只看系统，人形 = 只看用户，
 * 漏斗 = 按分类筛。点它永远是打开菜单，选完再点一下又能换——两步就能换一个筛法。
 *
 * 菜单本身是原版 Canta 那一份的扩展：**上面两行勾选框（仅显示系统应用 / 仅显示用户应用，
 * 二选一，都不勾 = 全部），下面是「分类」列表**（全部 / 未分类 /
 * 推荐卸载 / 进阶 / 专家 / 不安全），**默认展开**，不用再点一下才看得到。
 *
 * 两个维度（[AppListViewModel.onlySystem] / [AppListViewModel.onlyUser] 与
 * [AppListViewModel.selectedFilter]）都能生效，但**不允许叠成空列表**：
 *
 * - 选分类 → 自动取消两个勾选框。分类自己就决定看哪些应用；不取消的话「用户应用」在勾着
 *   系统时一条都出不来，用户看到的就是"选了没反应"（这条反馈就是这么来的）。
 * - 勾上「只看系统 / 只看用户」→ 把分类清回「全部」，理由同上，反过来也一样。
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
     * 选完分类之后叫一声，让页面去做只有它做得到的事：把页翻回「已安装」（分类只在这一页
     * 有东西可看，见 MainScreen 的那个 lambda）。
     */
    onPickFilter: (Filter) -> Unit = {},
) {
    val onlySystem = appListViewModel.onlySystem
    val onlyUser = appListViewModel.onlyUser
    val filter = appListViewModel.selectedFilter
    // 漏斗 = 正在按分类筛（「只看系统 / 只看用户」是另一个维度，不算分类）。
    val filtering = filter != Filter.any
    val scheme = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }

    val description = when {
        filtering -> "分类：${stringResource(filter.label)}"
        onlySystem -> stringResource(Res.string.only_system)
        onlyUser -> stringResource(Res.string.only_user)
        else -> stringResource(Res.string.filter_any)
    }
    val tint = if (filtering || onlySystem || onlyUser) scheme.primary else scheme.onSurface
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
                    onClick = { showMenu = true },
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

                onlyUser -> Icon(
                    imageVector = Icons.Default.Person,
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
            onlyUser = onlyUser,
            selected = filter,
            onToggleSystem = { checked ->
                appListViewModel.onlySystem = checked
                // 勾上「只看系统」就取消「只看用户」并把分类清回「全部」：叠在一起只会得到空列表。
                if (checked) {
                    appListViewModel.onlyUser = false
                    appListViewModel.selectedFilter = Filter.any
                }
            },
            onToggleUser = { checked ->
                appListViewModel.onlyUser = checked
                // 勾上「只看用户」就取消「只看系统」并把分类清回「全部」，理由同上。
                if (checked) {
                    appListViewModel.onlySystem = false
                    appListViewModel.selectedFilter = Filter.any
                }
            },
            onPick = { picked ->
                appListViewModel.selectedFilter = picked
                // 分类自己决定看哪些应用，所以选分类时取消两个勾选框。
                appListViewModel.onlySystem = false
                appListViewModel.onlyUser = false
                showMenu = false
                onPickFilter(picked)
            },
            onDismiss = { showMenu = false },
        )
    }
}

/**
 * 筛选菜单：**上面两个勾选框（仅显示系统应用 / 仅显示用户应用），下面是分类列表，默认展开**。
 *
 * 保留原版 Canta 的顺序：先决定"看哪些应用"，再决定"看哪一类"。分类列表默认展开，
 * 省掉"先点分类再展开"这一步；仍点那个标题可以把列表收起来。
 */
@Composable
private fun FilterMenu(
    expanded: Boolean,
    onlySystem: Boolean,
    onlyUser: Boolean,
    selected: Filter,
    onToggleSystem: (Boolean) -> Unit,
    onToggleUser: (Boolean) -> Unit,
    onPick: (Filter) -> Unit,
    onDismiss: () -> Unit,
) {
    // 每次重新打开菜单都从"分类展开"开始，把「全部 / 用户应用 / …」直接摆在眼前。
    var categoriesOpen by remember(expanded) { mutableStateOf(true) }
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

        // 2) 勾选框：只看用户应用。
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(Res.string.only_user),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Checkbox(checked = onlyUser, onCheckedChange = null)
                }
            },
            onClick = { onToggleUser(!onlyUser) },
        )

        HorizontalDivider()

        // 3) 分类：默认展开，点一下展开/收起。标题固定是「分类」，不重复当前选中的那一项
        // （「全部」已经作为列表第一项摆出来了，再写一遍就是重复）。
        DropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(Res.string.filter_category),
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
                // 勾着「只看系统 / 只看用户」时，分类里的「全部」不算选中——此刻看的不是全部。
                val isSelected = option == selected && !(option == Filter.any && (onlySystem || onlyUser))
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
