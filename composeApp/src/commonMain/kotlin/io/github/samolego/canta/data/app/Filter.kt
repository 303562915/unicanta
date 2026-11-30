package io.github.samolego.canta.data.app

import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.badge_system_name
import io.github.samolego.canta.generated.resources.filter_any
import io.github.samolego.canta.generated.resources.filter_disabled
import io.github.samolego.canta.generated.resources.filter_unclassified
import io.github.samolego.canta.generated.resources.filter_user
import org.jetbrains.compose.resources.StringResource

/**
 * 应用列表的一个分类筛选。
 *
 * @param label 这一类的名字，翻译在打印的地方做。
 * @param shouldShow 判断一个应用算不算这一类的。
 * @param badgeInfo 这一类的徽标；为 null 表示"不按徽标分"（全部 / 用户应用 / 未分类）。
 */
class Filter(
    val label: StringResource,
    val shouldShow: (AppInfo) -> Boolean,
    val badgeInfo: AppBadgeInfo? = null
) {
    companion object {
        /** 全部应用，不做任何筛选。 */
        val any: Filter = Filter(label = Res.string.filter_any, shouldShow = { true })

        /** 只有用户自己装的应用（非系统）。 */
        val user = Filter(label = Res.string.filter_user, shouldShow = { app -> !app.isSystemApp })

        /** 只有系统应用。原版 Canta 的筛选菜单第一项就是它，去掉了只能靠顶栏那个机器人按钮。 */
        val system = Filter(label = Res.string.badge_system_name, shouldShow = { app -> app.isSystemApp })

        /** 名单还没给过级别、也没算出徽标的那些。 */
        val unclassified =
            Filter(label = Res.string.filter_unclassified, shouldShow = { app -> app.badgeInfo == null })

        /** 已经被停用（冻结）的应用。 */
        val disabled = Filter(label = Res.string.filter_disabled, shouldShow = { app -> app.isDisabled })

        /**
         * 所有可选的分类，按列表里出现的顺序：全部、系统应用、用户应用、未分类、已停用，
         * 然后是四个危险级别。
         *
         * SYSTEM 徽标不进后面那四个级别的循环：它已经由 [system] 这一个分类代表了，
         * 两个入口管同一件事只会让人拿不准该点哪个。
         */
        val availableFilters: List<Filter> = buildList {
            add(any)
            add(system)
            add(user)
            add(unclassified)
            add(disabled)
            AppBadgeInfo.entries
                .filter { it != AppBadgeInfo.SYSTEM }
                .forEach { entry ->
                    add(
                        Filter(
                            label = entry.nameRes,
                            shouldShow = { app -> app.badgeInfo == entry },
                            badgeInfo = entry,
                        )
                    )
                }
        }
    }
}