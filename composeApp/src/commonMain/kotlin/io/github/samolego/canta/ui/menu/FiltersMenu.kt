package io.github.samolego.canta.ui.menu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.app.Filter
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.filter_any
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
 * 筛选菜单：**上面两个勾选框（仅显示系统应用 / 仅显示用户应用），下面是分类 chips**。
 *
 * 分类不再是一列竖向的列表，改成横向一排 chips（优先一行、可滑动），最前面一个「展开」，
 * 点一下铺成多行把「全部 / 未分类 / 推荐卸载 / 进阶 / 专家 / 不安全」全摆出来——样式与推荐页
 * 的分类栏一致。选分类仍会自动取消两个勾选框，反之亦然（见 [FilterToggleButton] 的说明）。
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
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.width(280.dp),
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

        // 3) 分类：横向一排 chips（优先一行，可滑动），最前面是「展开」，铺开后像推荐页那样多行全显。
        FilterCategoryRail(
            selected = selected,
            // 「全部」只在没勾「只看系统 / 只看用户」时才算选中。
            anyActive = !(onlySystem || onlyUser),
            onPick = onPick,
        )
    }
}

/**
 * 分类 chips：横向一排（优先一行、可滑动）+ 最前面「展开」，展开后铺成多行。
 * 样式照搬推荐页的 [CategoryRail]（同一套 chip 圆角、配色与「展开/收起」控件）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterCategoryRail(
    selected: Filter,
    /** 「全部」这一刻算不算选中：没勾「只看系统 / 只看用户」时才为 true。 */
    anyActive: Boolean,
    onPick: (Filter) -> Unit,
) {
    val filters = Filter.availableFilters
    var expanded by remember { mutableStateOf(false) }

    if (expanded) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterCategoryToggle(expanded = true, onClick = { expanded = false })
            for (option in filters) {
                FilterCategoryChip(
                    label = stringResource(option.label),
                    selected = option == selected && !(option == Filter.any && !anyActive),
                    onClick = { onPick(option) },
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterCategoryToggle(expanded = false, onClick = { expanded = true })
            for (option in filters) {
                FilterCategoryChip(
                    label = stringResource(option.label),
                    selected = option == selected && !(option == Filter.any && !anyActive),
                    onClick = { onPick(option) },
                )
            }
        }
    }
}

/** 分类栏最前面的「展开 / 收起」控件，样式与推荐页一致（secondaryContainer 底 + 小箭头）。 */
@Composable
private fun FilterCategoryToggle(expanded: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(scheme.secondaryContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (expanded) "收起" else "展开",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSecondaryContainer,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = if (expanded) "▴" else "▾",
            fontSize = 9.sp,
            color = scheme.onSecondaryContainer,
        )
    }
}

/** 一个分类 chip，样式与推荐页一致（选中 primary 底，未选中 raised 底）。 */
@Composable
private fun FilterCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
    }
}
