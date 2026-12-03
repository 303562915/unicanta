package io.github.a303562915.unicanta

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi
import io.github.samolego.canta.core.shizuku.ShizukuServices
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.packages.PackageOperations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 下拉快捷开关：一键冻结 / 解冻「Google 服务」那一组。
 *
 * 只碰 Google 服务（`googleServiceApps`），不碰其他被冻结的包——那正是用户要的"快捷只对谷歌"。
 * 方向由当前状态决定：组里只要有一个还暂停着，点击就是**全部解冻**；一个都没有，就是**全部冻结**。
 *
 * 状态用包服务问一次就够（`getPackagesSuspendedAsUser`），不扫全量应用列表：开关要在下拉栏里
 * 立刻给出答案，等一次 400 个包的扫描不合适。
 */
@RequiresApi(Build.VERSION_CODES.N)
class GoogleFreezeTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val handler = (application as CantaApplication).dependencies.handler
        val packages = googleServiceApps.map { it.packageName }
        scope.launch {
            // root / ADB 通道只有停用，没有暂停位：点了也不能假装做成，直接说清楚。
            if (!handler.supportsSuspending) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        applicationContext,
                        getString(R.string.tile_needs_shizuku),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                return@launch
            }
            val suspended = suspendedAmong(packages)
            val freeze = suspended.isEmpty()
            val installedSet = installedPackages()
            val installed = packages.filter { it in installedSet }
            if (installed.isEmpty()) {
                withContext(Dispatchers.Main) { refreshTile() }
                return@launch
            }
            handler.setSuspendedApps(installed, freeze).collect { /* 结果只看最终状态 */ }
            withContext(Dispatchers.Main) { refreshTile() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** 把下拉栏那一格刷新成组里现在的状态；读不到就按"未冻结"画。 */
    private fun refreshTile() {
        val packages = googleServiceApps.map { it.packageName }
        scope.launch {
            val suspended = suspendedAmong(packages)
            withContext(Dispatchers.Main) {
                qsTile?.apply {
                    state = if (suspended.isNotEmpty()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    label = getString(R.string.tile_google_freeze)
                    icon = Icon.createWithResource(this@GoogleFreezeTileService, R.mipmap.ic_launcher)
                    updateTile()
                }
            }
        }
    }

    /** 组里哪些包现在被暂停；Shizuku 没起来或读不到时按"没有暂停"处理。 */
    private fun suspendedAmong(packages: List<String>): Set<String> = runCatching {
        PackageOperations(ShizukuServices, applicationContext).suspendedAmong(packages)
    }.getOrDefault(emptySet())

    /** 这台设备上真的装着的那些（没装的包发 `pm suspend` 只会白失败）。 */
    private fun installedPackages(): Set<String> {
        val manager = applicationContext.packageManager
        return googleServiceApps.map { it.packageName }.filterTo(HashSet()) { pkg ->
            runCatching { manager.getPackageInfo(pkg, 0) }.isSuccess
        }
    }
}
