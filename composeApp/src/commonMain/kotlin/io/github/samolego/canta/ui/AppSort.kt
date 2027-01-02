package io.github.samolego.canta.ui

import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.sort_google_first
import io.github.samolego.canta.generated.resources.sort_name
import io.github.samolego.canta.generated.resources.sort_package
import org.jetbrains.compose.resources.StringResource

/**
 * 列表的排列方式。默认按名称，和原版 Canta 一样；另外两种是给「冻结池」准备的：
 * 按包名（同一家的包排在一起）和 Google 优先（把快捷开关管的那一组顶到最上面）。
 */
enum class AppSort(val label: StringResource) {
    NAME(Res.string.sort_name),
    PACKAGE(Res.string.sort_package),
    GOOGLE_FIRST(Res.string.sort_google_first),
}

private val googlePackages: Set<String> = googleServiceApps.mapTo(HashSet()) { it.packageName }

/** 这一种排列对应的比较器；同一种排列在每一页结果一致。 */
fun AppSort.comparator(): Comparator<AppInfo> = when (this) {
    AppSort.NAME -> compareBy { it.name.lowercase() }
    AppSort.PACKAGE -> compareBy { it.packageName.lowercase() }
    AppSort.GOOGLE_FIRST -> compareByDescending<AppInfo> { it.packageName in googlePackages }
        .thenBy { it.name.lowercase() }
}
