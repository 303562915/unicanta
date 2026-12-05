package io.github.samolego.canta.ui

import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.tab_disabled
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.generated.resources.tab_installed
import io.github.samolego.canta.generated.resources.tab_records
import io.github.samolego.canta.generated.resources.tab_uninstalled
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphs
import org.jetbrains.compose.resources.StringResource

/**
 * The app lists: installed apps (to uninstall), uninstalled ones (to reinstall) and frozen ones
 * (to unfreeze).
 */
enum class AppsType(val glyph: FlGlyph, val label: StringResource) {
    INSTALLED(FlGlyphs.resources, Res.string.tab_installed),
    UNINSTALLED(FlGlyphs.profiles, Res.string.tab_uninstalled),
    DISABLED(FlGlyphs.block, Res.string.tab_disabled),

    /**
     * 冻结池：只收被 suspend 的包。不在 [AppsTab] 的滑动页里——它从右上角菜单点开，
     * 是一页"专门收拾那些暂停着的应用"的地方，不占主页的格子。
     */
    FROZEN(FlGlyphs.lock, Res.string.tab_frozen);

    /**
     * Whether [app] belongs on this list. The three lists partition the apps: a frozen app is not
     * on the installed one (its action there is removal, which is not what is wanted for it), and
     * an app removed for the user stays on the uninstalled list even if its frozen flag is still
     * set, because that is the list whose action brings it back.
     *
     * "Frozen" means a person switched it off ([AppInfo.isDisabledByUser]) or paused it
     * ([AppInfo.isSuspended]); a preload the ROM ships disabled is neither frozen nor
     * installed-and-working here, so it stays on the installed list, where its own badge says it is
     * off — the frozen page would otherwise claim a decision the user never made (Device Lock
     * Controller, carrier preloads). 「已停用」那一页同样默认不收它们：设置页打开
     * 「显示系统停用的应用」才把系统自动停用的包一并列出来（见 `AppSettingsProto.showDisabledApps`）。
     */
    fun matches(app: AppInfo): Boolean = when (this) {
        INSTALLED -> !app.isUninstalled && !app.isDisabledByUser && !app.isSuspended
        UNINSTALLED -> app.isUninstalled
        DISABLED -> (app.isDisabledByUser || app.isSuspended) && !app.isUninstalled
        // 冻结池只收暂停：停用的包不在这里出现，它属于「已停用」那一格。
        FROZEN -> app.isSuspended && !app.isUninstalled
    }
}

/** What the action on this tab records: an uninstall, a reinstall, an unfreeze. */
val AppsType.operationKind: OperationKind
    get() = when (this) {
        AppsType.INSTALLED -> OperationKind.UNINSTALL
        AppsType.UNINSTALLED -> OperationKind.REINSTALL
        AppsType.DISABLED -> OperationKind.ENABLE
        // 冻结池的动作就是解冻；ENABLE 在 suspend 模式下映射成 unsuspend。
        AppsType.FROZEN -> OperationKind.ENABLE
    }

/**
 * The pages of the app list, in the order they are swiped through: what is installed, what is
 * uninstalled, the record of what Canta did to them, and what is disabled.
 *
 * The records page used to sit second (between the two install lists); it is moved after them so
 * it no longer splits the lists apart: the three app lists (installed / uninstalled / disabled)
 * are read first, then the log of what moved between them.
 */
enum class AppsTab(
    val glyph: FlGlyph,
    val label: StringResource,
    /** The list this page shows, or null for the records page, which is not a list of apps. */
    val appsType: AppsType?,
) {
    INSTALLED(FlGlyphs.resources, Res.string.tab_installed, AppsType.INSTALLED),
    UNINSTALLED(FlGlyphs.profiles, Res.string.tab_uninstalled, AppsType.UNINSTALLED),
    RECORDS(FlGlyphs.requests, Res.string.tab_records, null),
    // Last, so the three lists that came before keep their page indexes (a preset applied from
    // another page falls back to the first one).
    DISABLED(FlGlyphs.block, Res.string.tab_disabled, AppsType.DISABLED),
}
