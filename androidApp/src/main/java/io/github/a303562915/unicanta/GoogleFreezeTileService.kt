package io.github.a303562915.unicanta

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi
import io.github.samolego.canta.core.AndroidCantaHandler
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.DhizukuCantaHandler
import io.github.samolego.canta.core.shizuku.ShizukuServices
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.packages.PackageOperations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 下拉快捷开关：一键冻结 / 解冻「Google 服务」那一组。
 *
 * 只碰 Google 服务（`googleServiceApps`），不碰其他被冻结的包——那正是用户要的"快捷只对谷歌"。
 * 方向由当前状态决定：组里只要有一个还暂停着，点击就是**全部解冻**；一个都没有，就是**全部冻结**。
 *
 * 通道在这里是**显式挑**的，不走 `PrivilegeChain`：那条链在第一次 `loadApps` 之前 `active` 还是
 * root（未 prepare），`supportsSuspending` 会假性为 false，磁贴点了就像没反应。这里直接看
 * Shizuku / Dhizuku 谁授权了，谁在就用谁。
 */
@RequiresApi(Build.VERSION_CODES.N)
class GoogleFreezeTileService : TileService() {

    /**
     * 不跟着 TileService 的销毁走：面板一收，系统可能很快 `onDestroy`，而这次点击的冻结还没跑完。
     * 一个几秒钟的一次性任务，用 detached scope 比被取消安全。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val packages = googleServiceApps.map { it.packageName }
        scope.launch {
            val handler = suspendHandler()
            if (handler == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(applicationContext, R.string.tile_needs_shizuku, Toast.LENGTH_SHORT).show()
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

    /** 有 Shizuku 用 Shizuku，否则 Dhizuku；都没有返回 null。 */
    private fun suspendHandler(): CantaHandler? {
        val runtime = AndroidCantaHandler(applicationContext)
        return when {
            runtime.isAuthorized -> runtime
            else -> DhizukuCantaHandler(applicationContext, runtime)
                .takeIf { it.isAuthorized }
        }
    }

    /** 组里哪些包现在被暂停；读不到时按"没有暂停"处理。 */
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
