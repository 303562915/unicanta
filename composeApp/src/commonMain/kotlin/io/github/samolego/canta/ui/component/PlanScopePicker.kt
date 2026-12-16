package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.github.samolego.canta.data.community.CatalogBuild
import io.github.samolego.canta.data.community.CatalogFailureKind
import io.github.samolego.canta.data.community.CatalogModel
import io.github.samolego.canta.data.community.FamilyGroup
import io.github.samolego.canta.data.community.PEOPLE_COUNT_THRESHOLD
import io.github.samolego.canta.data.community.groupedByFamily
import io.github.samolego.canta.data.community.peopleSuffix
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.psp_all
import io.github.samolego.canta.generated.resources.psp_all_models
import io.github.samolego.canta.generated.resources.psp_all_versions
import io.github.samolego.canta.generated.resources.psp_back_models
import io.github.samolego.canta.generated.resources.psp_close
import io.github.samolego.canta.generated.resources.psp_close_search
import io.github.samolego.canta.generated.resources.psp_loading_models
import io.github.samolego.canta.generated.resources.psp_model_end
import io.github.samolego.canta.generated.resources.psp_model_people
import io.github.samolego.canta.generated.resources.psp_model_plans
import io.github.samolego.canta.generated.resources.psp_no_models
import io.github.samolego.canta.generated.resources.psp_no_models_empty
import io.github.samolego.canta.generated.resources.psp_no_models_offline
import io.github.samolego.canta.generated.resources.psp_no_models_refused
import io.github.samolego.canta.generated.resources.psp_no_models_unreadable
import io.github.samolego.canta.generated.resources.psp_note
import io.github.samolego.canta.generated.resources.psp_pick_model
import io.github.samolego.canta.generated.resources.psp_retry
import io.github.samolego.canta.generated.resources.psp_search_package
import io.github.samolego.canta.generated.resources.psp_this_device
import io.github.samolego.canta.generated.resources.psp_this_device_own
import io.github.samolego.canta.generated.resources.psp_versions_note
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.ui.component.dataAgeText

/**
 * Which phone's plans the page is showing.
 *
 * [All] is the widest scope and the one a young community needs: every verified plan, whatever the
 * phone, so a fresh install (or a model nobody has uploaded for yet) is not an empty page. The next
 * case is this phone, matched exactly (model, codename, ROM and version). The last is a model the
 * community has plans for, optionally narrowed to one of its builds — something a visitor looks at
 * *before* owning the phone, or when a plan for the same phone was uploaded on a different build.
 */
sealed interface PlanScope {
    /** Every model at once: what the community removes most, before there is a phone to match. */
    data object All : PlanScope

    /** This phone, exactly as `plans_for` matches it. */
    data object ThisPhone : PlanScope

    /** Another model; [build] null means every build the backend knows of it. */
    data class Other(val model: CatalogModel, val build: CatalogBuild? = null) : PlanScope
}

/** What the scope calls itself on the page: "全部机型", "本机", or the model's name. */
@Composable
fun PlanScope.label(ownLabel: String): String = when (this) {
    PlanScope.All -> stringResource(Res.string.psp_all_models)
    PlanScope.ThisPhone -> if (ownLabel.isBlank()) stringResource(Res.string.psp_this_device) else ownLabel
    is PlanScope.Other -> model.label
}

/**
 * 存进设置的写法：`型号 | 版本 key | 营销名 | 品牌`，全部机型是空串，「本机」是 `|||`。
 *
 * 老写法只有 `型号 | 版本`。新写法把**判定顶部那行字要用的东西一起存下来**，这是这次改动的关键：
 *
 *  * 以前顶部显示什么，靠「拿存下的型号回目录里反查那一条」。目录是异步来的、返回时会重拉，
 *    目录一空 / 一变动，反查就失败，顶部当场换一台机器 —— 用户说的「切换过来是啥意思」。
 *  * 现在存的是**选择本身**：型号、版本、营销名、品牌。页面不再需要问目录"我选的是哪台"，
 *    顶部那行字直接来自这份记忆。用户不点胶囊，它就一直是那一台。
 *
 * 老写法（只有两段）仍然能读，读到时按两段处理并回目录反查一次；那次失败也只退到「该型号的
 * 全部版本」，不会退成「全部机型」。
 */
private const val SCOPE_SEPARATOR = "|"

/**
 * 「本机」在设置里存成什么样：型号、版本、营销名、品牌四段全空，只留三个分隔符。
 *
 * 公开出来是因为调用方（规则页）要做「不查目录就能认下的两个范围」这件事：空串 = 全部机型，
 * 这一串 = 本机，其余才是他机。两处各写一个分隔符迟早会写歪一个。
 */
const val SCOPE_THIS_PHONE = "$SCOPE_SEPARATOR$SCOPE_SEPARATOR$SCOPE_SEPARATOR"

fun PlanScope.toStoredValue(): String = when (this) {
    PlanScope.All -> ""
    PlanScope.ThisPhone -> SCOPE_THIS_PHONE
    // 营销名和品牌也存：顶部那行字（"Redmi K70"）就靠它，不必再回目录找工作那一行。
    is PlanScope.Other -> listOf(
        model.model,
        build?.key ?: "",
        model.marketName,
        model.brand,
    ).joinToString(SCOPE_SEPARATOR) { it.replace(SCOPE_SEPARATOR, "/") }
}

/**
 * 把 [toStoredValue] 存下来的那串东西还原成范围。
 *
 * 关键点：**这份记忆自己就能说明"选了哪台"，不必等目录**（[storedScopeOf] 会优先用它）。
 * 只有在老写法（2 段）、或存的时候没带营销名/品牌时，才需要 [models] 来补齐显示名与 build —
 * 而那时候目录缺失也不会退成「全部机型」，最多是显示零售编号。
 *
 * 匹配是**大小写不敏感**的：型号在目录里是按 `lowercase()` 分组的，精确比等会让「返回之后又变成
 * 全部机型」每重拉一次目录就复现一次。
 */
fun planScopeOfStored(stored: String, models: List<CatalogModel>): PlanScope {
    val raw = stored.trim()
    if (raw.isEmpty()) return PlanScope.All
    val parts = raw.split(SCOPE_SEPARATOR)
    val rawModel = parts.getOrNull(0).orEmpty()
    // 「本机」：四段全空（新写法 `|||`）或老写法的单分隔符。
    if (rawModel.isEmpty() && parts.drop(1).all { it.isEmpty() }) return PlanScope.ThisPhone
    if (rawModel.isEmpty()) return PlanScope.All
    val storedKey = parts.getOrNull(1).orEmpty()
    // 老写法与"目录缺失"共用这一条：用记忆里的型号去目录里找工作那一行，取它的 build 与名字。
    val catalogModel = models.firstOrNull { it.model.equals(rawModel, ignoreCase = true) }
        ?: models.firstOrNull { it.label.equals(rawModel, ignoreCase = true) }
    val storedMarket = parts.getOrNull(2).orEmpty()
    val storedBrand = parts.getOrNull(3).orEmpty()
    // 目录里没有这台机器时**不再退回全部机型**：记忆本身就是用户的选择，照着它显示。
    val model = catalogModel ?: CatalogModel(
        brand = storedBrand,
        model = rawModel,
        marketName = storedMarket.ifBlank { rawModel },
    )
    if (storedKey.isEmpty()) return PlanScope.Other(model)
    // 版本 key 优先按记忆里的原文比；目录里没有这台机器时直接把选择立起来（老写法存的就是这个 key），
    // 这样顶部那行字仍然说得出"HyperOS 16.0.3"，而不是退到「全部版本」。
    val build = model.builds.firstOrNull { it.key.equals(storedKey, ignoreCase = true) }
        ?: decodeBuildKey(storedKey, model, model.marketName)
    return PlanScope.Other(model, build)
}

/**
 * 老写法只存了 `rom/版本号/build` 三段而没有整行：[model] 的 builds 里找不到时，用它把选择直接
 * 立起来，让顶部那行字仍然说得出"HyperOS 16.0.3"，而不是退到「全部版本」。
 */
private fun decodeBuildKey(key: String, model: CatalogModel, marketName: String): CatalogBuild? {
    val parts = key.split("/")
    if (parts.size < 3) return null
    return CatalogBuild(
        brand = model.brand,
        model = model.model,
        marketName = marketName,
        rom = parts[0],
        romVersion = parts[1].toIntOrNull() ?: 0,
        romBuild = parts.drop(2).joinToString("/"),
    )
}

/**
 * 「只靠记忆就能认出来」的那部分：不查目录。
 *
 * 规则页首帧、以及从详情页返回的那一帧，要的就是这个 —— 顶部左上角显示哪台，由上一次的选择说了算，
 * 不由"目录到了没有"说了算。目录缺席时它给的 `Other` 已经带着完整型号与名字，`builds` 是空的，
 * 所以胶囊行在目录回来之前不会画版本胶囊（画出来也点不了），但**名字是对的**，不会换台。
 */
fun storedScopeOf(stored: String): PlanScope = planScopeOfStored(stored, emptyList())

/**
 * 「这一份列表」的标识，给滚动位置记忆当键用（见 `rememberRememberedListState`）。
 *
 * 三个范围是**三份不同的列表**（`plansAll` / `plansFor` / `plansForModel`），它们的第 N 行不是同一条
 * 方案、也不是同一个包。位置必须按这里分开存，否则换一台机型、再从详情页返回，列表会被恢复成另一份
 * 列表的行号——看上去正是「返回之后顺序跳到下面去了」。键里不带空格与冒号以外的分隔符，避免和
 * `scroll:` 前缀打架。
 */
fun PlanScope.memoryKey(): String = when (this) {
    PlanScope.All -> "all"
    PlanScope.ThisPhone -> "this"
    // 同一台机器的不同 build 各有自己的方案，位置也要分开：`rom/版本/build` 已经能区分它们。
    is PlanScope.Other -> "other:" + model.model + (build?.key?.let { ":" + it } ?: "")
}

/** The build part of the scope: only another model has a separate build chip. */
@Composable
fun PlanScope.buildLabel(): String? = when (this) {
    PlanScope.All -> null
    PlanScope.ThisPhone -> null
    is PlanScope.Other -> build?.versionLabel ?: stringResource(Res.string.psp_all_versions)
}

/**
 * 顶部那两颗动作图标：「搜索也认介绍」与「搜索」。
 *
 * 两颗紧挨着「应用 / 方案」切换，一行只放一行字，上下留白也就跟着小下来了。
 * 抽成一个函数是因为两个按钮的形状/配色是一套语言，分散写迟早会走样。
 */
@Composable
fun ScopeActionIcons(
    searching: Boolean,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    /** 「全」亮没亮：搜索要不要连介绍一起认。**出厂亮着**，见 `AppSettingsProto.searchWithDescriptions`。 */
    descriptions: Boolean = true,
    /** null 不画：没有这条规则的页面不该多一颗按钮。 */
    onToggleDescriptions: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggleDescriptions != null) {
            IconButton(onClick = onToggleDescriptions, modifier = Modifier.size(34.dp)) {
                // 汉字加一圈描边：关着是空心圆环，点亮变成实心圆——和页面其它胶囊同一套语言。
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (descriptions) colors.primary else colors.surface)
                        .border(
                            width = 1.dp,
                            color = if (descriptions) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.55f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.psp_all),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (descriptions) colors.onPrimary else colors.onSurfaceVariant,
                    )
                }
            }
        }
        IconButton(onClick = onSearch, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (searching) Icons.Default.Close else Icons.Default.Search,
                contentDescription = stringResource(
            if (searching) Res.string.psp_close_search else Res.string.psp_search_package,
        ),
                modifier = Modifier.size(18.dp),
                // Muted, not primary: the page switch beside it is the loud thing on this line.
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * 版本号那一行：当前机型的所有系统版本，横向滚动，选中哪个下面就是哪一份列表。
 *
 * 这一行**只说版本号**：机型已经在上面（`DeviceHero` 的标题胶囊）选过，再在这儿重复一次
 * 机型名只是让人以为有两处不同的东西要切。机型胶囊去掉之后，行里也就不需要那颗箭头了，
 * 整行高度、上下留白一起收窄，列表能更高一点。
 *
 * 胶囊矮一档（`dense`）：10sp 字配 26dp 高，手指仍然好点，但三行顶栏加起来不再占掉半屏。
 *
 * 目录还没回来 / 这个范围没有版本时整行不画：一行空白比没有这一行更让人困惑。
 *
 * **「本机」也画这一行**（[ownBuilds] 给的就是本机型号在目录里的那些 build）：同一台手机的各
 * 个系统版本各有各的方案，混在一份列表里只会让人问「这两条为什么版本不一样」。范围说的是
 * 「哪台手机」，版本胶囊只在这台手机内部再筛一层，所以它不写设置、也不改 [PlanScope]。
 *
 * [onSelectBuild] 直接切版本（null = 全部版本），重载由调用方负责 —— 这里只报告点了什么。
 */
@Composable
fun PlanScopeBar(
    scope: PlanScope,
    onSelectBuild: (CatalogBuild?) -> Unit,
    modifier: Modifier = Modifier,
    /** 「本机」范围下的版本来源：本机型号在目录里的那一行；空则不画这一行。 */
    ownBuilds: List<CatalogBuild> = emptyList(),
    /** 「本机」范围下当前筛中的版本；null = 全部版本。 */
    ownBuild: CatalogBuild? = null,
) {
    val openedScope = scope as? PlanScope.Other
    val thisPhone = scope == PlanScope.ThisPhone
    // One entry per build: a LazyRow key has to be unique, and the client groups builds by
    // (rom, version, build) rather than trusting the row count the backend sent. Two builds of one
    // major version ("16.0.3", "16.0.501") are two entries here — that is the whole point.
    val builds = (if (thisPhone) ownBuilds else openedScope?.model?.builds.orEmpty()).distinctBy { it.key }
    val currentBuild = if (thisPhone) ownBuild else openedScope?.build
    val selectedBuildIndex = builds.indexOfFirst { build ->
        currentBuild != null && currentBuild.key == build.key
    }
    // 状态提到早退之前：这一行可能在「有版本 / 没有版本」之间来回切，滚动位置不该跟着重来。
    val buildRowState = rememberLazyListState()
    // Keyed on the model as well as the index: two phones can both have their selected build at
    // position 2, and an index-only key would leave the second one's capsule off screen.
    val rowKey = if (thisPhone) "this" else openedScope?.model?.model
    LaunchedEffect(rowKey, selectedBuildIndex) {
        if (builds.isEmpty()) return@LaunchedEffect
        // 第一个胶囊是「全部版本」，所以选中项的序号要 +1。
        buildRowState.animateScrollToItem(if (selectedBuildIndex >= 0) selectedBuildIndex + 1 else 0)
    }
    if (builds.isEmpty()) return
    LazyRow(
        state = buildRowState,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
    ) {
        // 「全部版本」现在必须自己占一格：机型胶囊走了，原来"再点一次当前版本就回到全部"的
        // 那个入口跟着没了，没有这一格就退不回去。
        item(key = "all-builds") {
            ScopeChip(
                text = stringResource(Res.string.psp_all_versions),
                selected = currentBuild == null,
                onClick = { onSelectBuild(null) },
                outlined = true,
                dense = true,
            )
        }
        items(builds, key = { it.key }) { build ->
            val selected = currentBuild != null && currentBuild.key == build.key
            ScopeChip(
                text = build.versionLabel,
                selected = selected,
                // Tapping the selected build again steps back to every build of the model.
                onClick = { onSelectBuild(if (selected) null else build) },
                outlined = true,
                dense = true,
            )
        }
    }
}

/**
 * The picker, drawn as a sheet that comes up from the bottom of the screen with the whole list in
 * it: every model the backend has plans for, grouped by family, with how many people joined each
 * one — printed only when it is more than a handful — and, one level down, the builds of the model
 * that was opened.
 *
 * A sheet rather than a centred box: the phone is held in one hand and the chip that opened this
 * sits at the bottom of the page, so the list arrives under the thumb instead of above it, and the
 * page behind it stays visible as a dimmed band on top. It is drawn to 92% of the height on
 * purpose — the model list grows with the community, and a peek-sized sheet turns the choice into a
 * scrollbar inside a window smaller than the page it came from. It is a dialog, not
 * `ModalBottomSheet`, for the same reason the upload sheet is one: the platform sheet would take
 * the scroll of the list over to drag itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScopeDialog(
    models: List<CatalogModel>,
    ownLabel: String,
    loading: Boolean,
    scope: PlanScope,
    onSelect: (PlanScope) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    /**
     * 这份机型目录是什么时候从后端拿到的（本机毫秒），0 = 还没拿到过。
     *
     * 为什么要显示：目录是**实时查后端**的（`plan_catalog`），而「我刚上传了一台手机，
     * 这里却没有它」是这个选择器最常被质疑的一件事。把「几分钟前同步的」写在标题右边，
     * 一眼就能分出是「后端里确实还没有」还是「我手上这份是旧的，点重试」。
     */
    syncedAt: Long = 0L,
    /**
     * 上一次拉目录为什么是空的。默认 [CatalogFailureKind.None]，也就是"后端确实没有"。
     * 调用方拿到的是 null（没答上）还是被拒绝，决定了空状态该说哪一句。
     */
    catalogFailure: CatalogFailureKind = CatalogFailureKind.None,
    /** 被后端拒绝时的原话，用于把原因直接摆到用户眼前，而不是让他猜。 */
    catalogError: String? = null,
) {
    var opened by remember { mutableStateOf<CatalogModel?>(null) }
    val current = opened
    // 机型列表的滚动位置提到对话框这一层：点进一台机器看版本、再按「‹ 机型」返回时，`ModelPicker`
    // 本来会整个离开组合，它内部 `remember` 出来的 `LazyListState` 跟着一起没了 —— 于是「往下翻了
    // 半天、点进去看一眼、退回来又从第一个机型开始」。现在状态在分支外面，跨这一来一回活着；
    // 键也落了盘，对话框整个关掉再打开仍停在原来那一行。
    val modelListState = rememberRememberedListState("scope:models")
    // 时间自己走：对话框可能开着好一会儿，写死一个数字会慢慢变成假话。
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000L)
            now = currentTimeMillis()
        }
    }

    BasicAlertDialog(
        // The system back button steps one level down before it closes the sheet: at "builds of a
        // model" a back press used to throw the whole sheet away, taking the reader back to the
        // page instead of to the model list they came from.
        onDismissRequest = { if (opened != null) opened = null else onDismiss() },
        // The dialog owns the window: a platform-default dialog width would clip the chips row
        // after the first few models and cap the list at a third of the screen.
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // The scrim covers only the band the sheet does not: a full-screen scrim under the
            // sheet itself meant a tap on any part of the sheet with no handler of its own — the
            // rounded corner notches, the gap beside the title, the hint lines right above the
            // chips — fell through to it and closed the whole sheet. Now the only thing that
            // closes it by tapping is the dimmed area the reader can actually see.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(1f - SHEET_HEIGHT_FRACTION)
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        // The same one-level step as the back button: the scrim is the "outside"
                        // of the sheet, but it is also still inside the picker.
                        onClick = { if (opened != null) opened = null else onDismiss() },
                    ),
            )
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = FlSurfaceLevel.Block.colorOf(MaterialTheme.colorScheme),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(SHEET_HEIGHT_FRACTION),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    SheetGrip(onClose = onDismiss)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (current != null) {
                            TextButton(onClick = { opened = null }) { Text(stringResource(Res.string.psp_back_models)) }
                        }
                        Text(
                            text = if (current == null) stringResource(Res.string.psp_pick_model) else current.label,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = if (current == null) 8.dp else 2.dp, end = 12.dp),
                        )
                        // 标题右边这一格：这份目录有多新。
                        //
                        // 只在「一级（选机型）」显示：进了某台机器的 build 列表之后，看的是同一份
                        // 目录的下一层，时间一样，再写一遍只是重复。转圈时不写 —— 那时候还没有
                        // 「什么时候同步的」这回事，写个 0 秒前是假的。
                        if (current == null && !loading && syncedAt > 0L) {
                            Text(
                                text = dataAgeText(now - syncedAt),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                            )
                        }
                    }
                    HorizontalDivider()

                    if (current == null) {
                        ModelPicker(
                            models = models,
                            ownLabel = ownLabel,
                            loading = loading,
                            scope = scope,
                            onOpenModel = { opened = it },
                            onRetry = onRetry,
                            onSelectAll = { onSelect(PlanScope.All) },
                            onSelectThisPhone = { onSelect(PlanScope.ThisPhone) },
                            failure = catalogFailure,
                            failureReason = catalogError,
                            listState = modelListState,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        BuildPicker(
                            model = current,
                            scope = scope,
                            onSelect = onSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** How tall the sheet is: most of the screen, so the list is the list and not a peek at it. */
private const val SHEET_HEIGHT_FRACTION: Float = 0.92f

/**
 * The sheet's grip line and the way out. The pill is decoration only — the surface does not follow
 * a drag here, because the list inside is the thing being scrolled — so the close button beside it
 * is what a finger reaching for the top of the sheet finds.
 */
@Composable
private fun SheetGrip(onClose: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 40.dp, height = 4.dp)
                .background(
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                    RoundedCornerShape(50),
                ),
        )
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(32.dp),
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = stringResource(Res.string.psp_close),
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 说明见 [CatalogFailureKind]：三种"空列表"各自对应一句能指导下一步动作的话。 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPicker(
    models: List<CatalogModel>,
    ownLabel: String,
    loading: Boolean,
    scope: PlanScope,
    onOpenModel: (CatalogModel) -> Unit,
    onRetry: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectThisPhone: () -> Unit,
    failure: CatalogFailureKind = CatalogFailureKind.None,
    failureReason: String? = null,
    /** 滚动位置由调用方持有：点进一台机器再返回、整个对话框关掉再开，都停在原处。 */
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        Text(
            // The one thing a visitor must know before the list: choosing a phone here only changes
            // what is *read*. Nothing is blocked later, whichever phone the plan came from.
            text = stringResource(Res.string.psp_note),
            fontSize = 10.sp,
            lineHeight = 14.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 10.dp),
        )
        FlowRow(
            modifier = Modifier.padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The widest scope first, and the one a young community starts on: every plan the
            // backend has, before this phone has a single one of its own.
            ScopeChip(
                text = stringResource(Res.string.psp_all_models),
                selected = scope == PlanScope.All,
                onClick = onSelectAll,
            )
            ScopeChip(
                text = stringResource(Res.string.psp_this_device_own, ownLabel.ifBlank { "-" }),
                selected = scope == PlanScope.ThisPhone,
                onClick = onSelectThisPhone,
            )
        }
        Spacer(Modifier.height(8.dp))

        when {
            loading && models.isEmpty() -> Text(
                text = stringResource(Res.string.psp_loading_models),
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            )

            models.isEmpty() -> Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                Text(
                    // 空列表有三种成因，各自对应一句能指导下一步动作的话：
                    // 没连上 → 去检查网络/代理；被拒绝 → 把后端那句原话摆出来；真没有 → 说明刚上传的要等。
                    text = when (failure) {
                        CatalogFailureKind.Unreachable -> stringResource(Res.string.psp_no_models_offline)
                        CatalogFailureKind.Unreadable -> stringResource(Res.string.psp_no_models_unreadable)
                        CatalogFailureKind.Refused -> {
                            val reason = failureReason
                            if (reason.isNullOrBlank()) stringResource(Res.string.psp_no_models)
                            else stringResource(Res.string.psp_no_models_refused, reason)
                        }
                        CatalogFailureKind.None -> stringResource(Res.string.psp_no_models_empty)
                    },
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    text = stringResource(Res.string.psp_retry),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            else -> LazyColumn(
                // The whole remaining height: the list is the page, not a peek at it.
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(models.groupedByFamily(), key = { it.family.name }) { group ->
                    FamilyBlock(
                        group = group,
                        scope = scope,
                        onOpenModel = onOpenModel,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FamilyBlock(
    group: FamilyGroup,
    scope: PlanScope,
    onOpenModel: (CatalogModel) -> Unit,
) {
    Column {
        Text(
            text = "${stringResource(group.family.titleRes)} · ${group.models.size}",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 5.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            group.models.forEach { model ->
                ScopeChip(
                    // Free width per chip: a model is one word, a count is an aside, and a grid of
                    // equal boxes would waste the page on the short names.
                    text = model.label + peopleSuffix(model.people),
                    selected = scope is PlanScope.Other && scope.model.model == model.model,
                    onClick = { onOpenModel(model) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuildPicker(
    model: CatalogModel,
    scope: PlanScope,
    onSelect: (PlanScope) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val selectedBuild = (scope as? PlanScope.Other)?.takeIf { it.model.model == model.model }?.build

    Column(modifier = modifier) {
        Text(
            text = stringResource(Res.string.psp_versions_note),
            fontSize = 10.sp,
            lineHeight = 14.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        )
        FlowRow(
            modifier = Modifier.padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ScopeChip(
                text = stringResource(Res.string.psp_all_versions) + peopleSuffix(model.people),
                selected = selectedBuild == null,
                onClick = { onSelect(PlanScope.Other(model, null)) },
            )
            model.builds.forEach { build ->
                ScopeChip(
                    text = build.versionLabel + peopleSuffix(build.people),
                    selected = selectedBuild?.key == build.key,
                    onClick = { onSelect(PlanScope.Other(model, build)) },
                )
            }
        }
        Text(
            // The same line as the chips above: no "12 人加入" while the chip itself stays quiet.
            text = stringResource(Res.string.psp_model_plans, model.label, model.plans) +
                if (model.people > PEOPLE_COUNT_THRESHOLD) {
                    stringResource(Res.string.psp_model_people, model.people)
                } else {
                    stringResource(Res.string.psp_model_end)
                },
            fontSize = 10.sp,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp),
        )
    }
}

/** One chip of the picker: the model, the build, or this phone. */
@Composable
private fun ScopeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    /** The chip opens a list: the arrow says so, and the chip stops looking like a label. */
    chevron: Boolean = false,
    /** Drawn as an outline instead of a filled capsule: a filter, not the page's subject. */
    outlined: Boolean = false,
    /** 矮一档：10sp 字配 26dp 高，用在顶部那行版本胶囊上，让整条顶栏不至于占掉半屏。 */
    dense: Boolean = false,
    /** Room for the caller to cap the width, so a long model name cannot own the row. */
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        outlined && selected -> colors.primary.copy(alpha = 0.12f)
        outlined -> Color.Transparent
        selected -> colors.primary
        else -> colors.surfaceContainerHighest
    }
    // Filled capsule: the label sits on the primary colour. Outline capsule: the label sits on the
    // page, where primary itself is too thin at 11sp — the accent lives in the border and arrow.
    val content = when {
        selected && !outlined -> colors.onPrimary
        else -> colors.onSurface
    }
    val shape = RoundedCornerShape(percent = 50)
    Row(
        // The capsule is the whole tap target and a comfortable one to hit: a label with 4dp of
        // padding reads as text, and text is what nobody thinks to tap. 32dp, not 40: these chips
        // come in rows under the page band, and at 40 they read as a second band of their own and
        // push the list down the page.
        modifier = modifier
            .heightIn(min = if (dense) 26.dp else 32.dp)
            // Clipped before the tap: an unclipped ripple draws a square inside a capsule.
            .clip(shape)
            .background(container, shape)
            .then(
                if (outlined) {
                    // 0.6, not 0.4: this border sits on the hero's own band, and a 40% primary
                    // line over it is close to invisible in the dark theme — the capsule would
                    // stop reading as a control at all.
                    Modifier.border(1.dp, colors.primary.copy(alpha = 0.60f), shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(
                start = 10.dp,
                end = if (chevron) 7.dp else 10.dp,
                top = if (dense) 3.dp else 5.dp,
                bottom = if (dense) 3.dp else 5.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (chevron) {
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = content,
            )
        }
    }
}
