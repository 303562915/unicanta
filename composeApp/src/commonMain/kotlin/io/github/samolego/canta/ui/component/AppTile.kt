package io.github.samolego.canta.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DisabledByDefault
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.CANTA_PACKAGE_NAME
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.CapabilityVerdict
import io.github.samolego.canta.data.app.PackageCapability
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.copy_package_name_to_clipboard
import io.github.samolego.canta.generated.resources.cap_can_disable
import io.github.samolego.canta.generated.resources.cap_can_remove
import io.github.samolego.canta.generated.resources.cap_cannot_disable
import io.github.samolego.canta.generated.resources.cap_cannot_remove
import io.github.samolego.canta.generated.resources.cap_disable_unsure
import io.github.samolego.canta.generated.resources.cap_remove_unsure
import io.github.samolego.canta.util.CommunityScore
import org.jetbrains.compose.resources.stringResource

/** Vertical air around the text inside a tile; the row itself is as tall as its icon. */
private val TILE_VERTICAL_PADDING = 5.dp

/** Space between the icon, the text block and the checkbox. */
private val TILE_GAP = 10.dp

/**
 * One app in the list: icon, name, package with its badges, selection checkbox.
 *
 * Two lines of text and one 36dp icon, so a phone fits ~11 rows instead of the ~6 a three-line
 * `ListItem` allowed; the badges share the package line and only move onto their own line when
 * the package name left no room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppTile(
    modifier: Modifier = Modifier,
    appInfo: AppInfo,
    score: CommunityScore? = null,
    isSelected: Boolean,
    enabled: Boolean = true,
    onCheckChanged: (Boolean) -> Unit,
    /** 点这一行：弹详情小窗，还是直接开这个应用的详情页，由设置里的开关决定。 */
    onOpen: () -> Unit,
    /** 长按应用卡片的非包名区域；包名自身仍保留长按复制。 */
    onLongPress: (() -> Unit)? = null,
    /**
     * 点包名就复制它：列表里最常被拿去用的就是这串包名（贴到 AI 里问「这个能不能删」）。
     * 给了回调才画复制小图标，没给就还是一行纯文字。
     */
    onCopyPackage: (() -> Unit)? = null,
    showBorder: Boolean = isSelected,
    /**
     * 这行所属的清单是不是「未安装」那一格。原来它决定要不要贴「本来没装」那枚徽标，那一枚已经去掉
     * （标签页自己就叫「未安装」，逐行重复是噪音），这个参数留着只为不打破调用方签名。
     */
    @Suppress("UNUSED_PARAMETER")
    neverInstalled: Boolean = false,
    /** 勾选框能不能点。已选清单里的那些行一律不可点，见 [SelectedAppTile]。 */
    selectable: Boolean = true,
    checkedColor: Color = MaterialTheme.colorScheme.primary,
    checkedBackgroundColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(
        alpha = 0.2f
    ),
    /**
     * 这个包在这台手机上能不能卸、能不能停用（见 [capabilityOf]）。
     *
     * null = 这一格不该说这件事（未安装 / 停用那两格做的是另一个动作），那就一枚标记也不画。
     * 传了就不管能不能做都画出来：只有出问题才出现的提示，读起来像警告；一直摆着才是「这台机器
     * 的脾气」，用户挑包的时候就能避开注定做不成的那些。
     */
    capability: PackageCapability? = null,
    /** Reports this tile's checkbox bounds so the first-run tour can spotlight it. */
    checkboxAnchor: ((Rect) -> Unit)? = null,
) {
    Card(
        modifier = modifier,
        // Flat cards on the page's own surface, with selection carried by the fill and the
        // checkbox: the rest of the app draws its cards this way, so the list matches.
        shape = MaterialTheme.shapes.small,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = if (showBorder) BorderStroke(1.dp, checkedColor) else null,
        colors =
                CardDefaults.cardColors(
                    containerColor =
                            if (isSelected) {
                                checkedBackgroundColor
                            } else {
                                MaterialTheme.colorScheme
                                    .surfaceContainerLow
                                    .copy(alpha = if (enabled) 1f else 0.5f)
                            }
                ),
    ) {
        Row(
            modifier =
                    Modifier.fillMaxWidth()
                            .combinedClickable(
                                onClick = onOpen,
                                onLongClick = onLongPress,
                            )
                            .padding(
                                    start = 10.dp,
                                    end = 2.dp,
                                    top = TILE_VERTICAL_PADDING,
                                    bottom = TILE_VERTICAL_PADDING,
                            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        ) {
            AppIconImage(appInfo, size = APP_TILE_ICON_SIZE)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appInfo.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // 包名连同它后面那个复制图标是一个点击区：轻点跟这一行的别处一样开详情页，
                    // 长按才复制包名。以前轻点在这里就是复制，结果想进详情的人点包名反而被弹一句
                    // 「已复制」，而包名恰好是列表里最像"标题"的那一块。
                    Row(
                        modifier = if (onCopyPackage != null) {
                            Modifier.combinedClickable(
                                onClick = onOpen,
                                onLongClick = onCopyPackage,
                            )
                        } else {
                            Modifier
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = appInfo.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (onCopyPackage != null) {
                            // 图标自己仍然是"复制"这个动作，读屏也照着念：轻点文字开详情、
                            // 长按文字复制，点这一小枚图标复制 —— 三条路各走各的。
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = stringResource(Res.string.copy_package_name_to_clipboard),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(start = 3.dp)
                                    .size(10.dp)
                                    .clickable(onClick = onCopyPackage),
                            )
                        }
                    }
                    if (appInfo.badgeInfo != null) {
                        AppBadge(type = appInfo.badgeInfo!!)
                    }
                    score?.let { CommunityBadge(it.verdict) }
                    if (appInfo.isSystemApp) {
                        SystemBadge()
                    }
                    // 能力标记紧跟「系统应用」：那枚说的是"它是什么"，这两枚说的是"这台机器拿它
                    // 有没有办法"。同一个包在换一台手机、换一条权限之后结论会变，所以它跟着行画，
                    // 而不是写进包里。
                    if (capability != null) {
                        CapabilityChip(
                            label = capability.uninstall.label(
                            allowed = stringResource(Res.string.cap_can_remove),
                            unsure = stringResource(Res.string.cap_remove_unsure),
                            blocked = stringResource(Res.string.cap_cannot_remove),
                        ),
                            verdict = capability.uninstall,
                            icon = Icons.Default.Delete,
                        )
                        CapabilityChip(
                            label = capability.disable.label(
                            allowed = stringResource(Res.string.cap_can_disable),
                            unsure = stringResource(Res.string.cap_disable_unsure),
                            blocked = stringResource(Res.string.cap_cannot_disable),
                        ),
                            verdict = capability.disable,
                            icon = Icons.Default.DisabledByDefault,
                        )
                    }
                    // 暂停（suspend）和停用从列表这侧看是同一件事：都停着、都能恢复，所以同一枚
                    // 徽标；两者的差别（图标在不在桌面）由详情页和「Google 服务」对话框说清。
                    if (appInfo.isDisabled || appInfo.isSuspended) {
                        DisabledBadge()
                    }
                    // 「本来没装」不再画：它原来只出现在「已卸载」这一格，而那一格现在就叫
                    // 「未安装」，一行一行重复标签页的名字只是噪音。这个参数留着是因为
                    // 调用方还在用它算这件事，哪天有别的清单需要才接回来。
                    if (appInfo.packageName == CANTA_PACKAGE_NAME) {
                        CantaBadge()
                    }
                }
            }
            Checkbox(
                checked = isSelected,
                onCheckedChange = onCheckChanged,
                // 一行同时有「点不动」和「选不中」两种状态：unsafe 应用不可动（enabled），
                // 已选清单里的勾选框不可点（selectable）。两个都得过，少一个都有反例。
                enabled = enabled && selectable,
                modifier = Modifier
                    .size(40.dp)
                    .then(
                        if (checkboxAnchor != null) {
                            Modifier.onGloballyPositioned { checkboxAnchor(it.boundsInRoot()) }
                        } else {
                            Modifier
                        },
                    ),
                colors =
                        CheckboxDefaults.colors(
                            checkedColor = checkedColor,
                            uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
            )
        }
    }
}

/**
 * 「可卸 / 卸不了 / 卸?」——三档各自一种颜色，读起来不用先理解规则。
 *
 * 和行里其它徽标同尺寸：一枚多占的宽度都是应用名要让出来的宽度。三档里最要紧的是 [CapabilityVerdict.BLOCKED]，
 * 它用的是 error 色——那一枚出现时，点下去必然失败，那就是这句提示的全部意义。
 */
@Composable
private fun CapabilityChip(label: String, verdict: CapabilityVerdict, icon: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    val color = when (verdict) {
        CapabilityVerdict.ALLOWED -> scheme.secondary
        CapabilityVerdict.UNSURE -> scheme.tertiary
        CapabilityVerdict.BLOCKED -> scheme.error
    }
    AppBadgeContent(label = label, description = label, icon = icon, color = color)
}

/** 「可卸」「卸不了」「卸?」：三档的文字由调用方给，动词不同而已。 */
@Composable
private fun CapabilityVerdict.label(allowed: String, unsure: String, blocked: String): String = when (this) {
    CapabilityVerdict.ALLOWED -> allowed
    CapabilityVerdict.UNSURE -> unsure
    CapabilityVerdict.BLOCKED -> blocked
}

@Composable
fun SelectedAppTile(
    modifier: Modifier = Modifier,
    appInfo: AppInfo,
    score: CommunityScore? = null,
    onCheckChanged: (Boolean) -> Unit,
    onOpen: () -> Unit,
    /** Same meaning as in [AppTile]: tapping the package name copies it. */
    onCopyPackage: (() -> Unit)? = null,
    /** Same meaning as in [AppTile]. */
    neverInstalled: Boolean = false,
) {
    AppTile(
        modifier = modifier,
        appInfo = appInfo,
        score = score,
        isSelected = true,
        showBorder = false,
        onCheckChanged = onCheckChanged,
        onOpen = onOpen,
        onCopyPackage = onCopyPackage,
        // 已选清单里的勾选框要能点：勾上之后想反悔，直接在这里取消这一个的勾，
        // 不必把整份选择清空重来。点行本身仍开应用详情，勾选框是独立的点击区。
        selectable = true,
        neverInstalled = neverInstalled,
        checkedColor = MaterialTheme.colorScheme.error,
        checkedBackgroundColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
    )
}

/** Size app icons are rendered at, both here and by the platform handlers. */
val APP_ICON_SIZE = 48.dp

/**
 * Size the list draws them at. Smaller than [APP_ICON_SIZE] because the row is now one icon
 * tall; the bitmap is only downscaled, so nothing has to be re-rendered.
 */
val APP_TILE_ICON_SIZE = 36.dp

@Composable
fun AppIconImage(
    appInfo: AppInfo,
    size: Dp = APP_ICON_SIZE,
) {
    AppIconImage(
        appIconImage = appInfo.icon,
        contentDescription = appInfo.name,
        size = size,
    )
}

@Composable
fun AppIconImage(
    appIconImage: ImageBitmap?,
    contentDescription: String,
    size: Dp = APP_ICON_SIZE,
) {
    if (appIconImage != null) {
        Image(
            bitmap = appIconImage,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(2.dp).size(size)
        )
    } else {
        Icon(
            imageVector = Icons.Default.Android,
            contentDescription = contentDescription,
            modifier = Modifier.padding(2.dp).size(size)
        )
    }
}
