package io.github.samolego.canta.ui.menu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
 * 二选一，都不勾 = 全部），下面直接铺分类 chips**（全部 / 未分类 / 推荐卸载 / 进阶 / 专家 /
 * 不安全），全部可见，不用再展开。
 *
 * 两个维度（[AppListViewModel.onlySystem] / [AppListViewModel.onlyUser] 与
 * [AppListViewModel.selectedFilter]）**正交叠加、互不清除**：勾着「仅显示用户应用」再点
 * 「推荐卸载」，看到的就是"用户应用里推荐卸载的"；勾选框只决定系统/用户范围，chips 只决定
 * 分类，谁都不去动对方。上一版选一边就清另一边，两个维度永远叠不起来——用户说的
 * 「又勾选又选择那个做不到」指的就是这个。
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

    val description = listOfNotNull(
        if (filtering) "分类：${stringResource(filter.label)}" else null,
        when {
            onlySystem -> stringResource(Res.string.only_system)
            onlyUser -> stringResource(Res.string.only_user)
            else -> null
        },
    ).joinToString(" · ").ifEmpty { stringResource(Res.string.filter_any) }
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
                // 两个勾选框互斥（系统/用户本来就不能同选），但**不动分类**：分类是另一维度，
                // 勾「只看系统」再点「推荐卸载」，看的就是系统应用里推荐卸载的那些。
                if (checked) appListViewModel.onlyUser = false
            },
            onToggleUser = { checked ->
                appListViewModel.onlyUser = checked
                if (checked) appListViewModel.onlySystem = false
            },
            onPick = { picked ->
                // 也不动勾选框：两个维度各管一段，叠加才筛得出「用户应用 + 某分类」。
                appListViewModel.selectedFilter = picked
                showMenu = false
                onPickFilter(picked)
            },
            onDismiss = { showMenu = false },
        )
    }
}

/**
 * 筛选菜单：**上面两个勾选框（仅显示系统应用 / 仅显示用户应用），下面直接铺分类 chips**。
 *
 * 分类是一组 chips，直接铺成多行、全部可见，不搞「展开/收起」；样式与推荐页的分类栏一致。
 * 勾选框与 chips **各管一个维度、互不清除**，叠加生效（见 [FilterToggleButton] 的说明）。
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
        // 系统 / 用户应用做成并列的双选卡片：状态、图标与说明一眼可辨，选中态不依赖单独的勾。
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "应用范围",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppScopeOption(
                    label = stringResource(Res.string.only_system),
                    icon = Icons.Default.Android,
                    selected = onlySystem,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleSystem(!onlySystem) },
                )
                AppScopeOption(
                    label = stringResource(Res.string.only_user),
                    icon = Icons.Default.Person,
                    selected = onlyUser,
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleUser(!onlyUser) },
                )
            }
        }

        HorizontalDivider()

        // 3) 分类：chips 直接铺成多行，全部可见，不搞「展开/收起」。选中态只看分类这一维，
        //    勾选框高不高兴勾都不影响它——两个维度各自都能看出来。
        FilterCategoryRail(
            selected = selected,
            onPick = onPick,
        )
    }
}

@Composable
private fun AppScopeOption(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .height(84.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) scheme.primaryContainer else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/**
 * 分类 chips：直接铺成多行，全部可见，不搞「展开/收起」——筛选就是要一眼看到所有分类。
 * 样式照搬推荐页的 [CategoryRail]（同一套 chip 圆角、配色）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterCategoryRail(
    selected: Filter,
    onPick: (Filter) -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (option in Filter.availableFilters) {
            FilterCategoryChip(
                label = stringResource(option.label),
                selected = option == selected,
                onClick = { onPick(option) },
            )
        }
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
