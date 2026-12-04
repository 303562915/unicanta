package io.github.a303562915.unicanta

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import io.github.samolego.canta.core.AndroidCantaHandler
import io.github.samolego.canta.core.dhizuku.DhizukuPrivilege
import io.github.samolego.canta.data.app.googleServiceApps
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
 * 点击不在这里执行冻结：磁贴服务是系统短暂绑定出来的壳，面板一收就可能被销毁，协程跟着被取消。
 * 这里只起一个透明 Activity（`GoogleFreezeActionActivity`），由它在正常生命周期里做完并 toast。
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
        collapseTo(GoogleFreezeActionActivity::class.java)
    }

    // 长按**没有**回调：`android.service.quicksettings.TileService` 没有 onLongClick（写过一版，
    // 编译报 "overrides nothing"）。系统对磁贴的长按只会打开这一格的设置页，应用收不到事件；
    // 想「点一下就进 App」只能把 onClick 本身改成打开 Activity（现在是冻结/解冻，保持原样）。
    /** 把面板收起并启动 [activity]；Android 14 起要求走 PendingIntent。 */
    private fun collapseTo(activity: Class<*>) {
        val intent = Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    /** 把下拉栏那一格刷新成组里现在的状态；读不到就按"未冻结"画。 */
    private fun refreshTile() {
        val packages = googleServiceApps.map { it.packageName }
        scope.launch {
            val suspended = readSuspended(packages)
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

    /** 组里哪些包现在被暂停：Shizuku 走处理器（带 dumpsys 兜底），Dhizuku 走它自己的策略查询。 */
    private suspend fun readSuspended(packages: List<String>): Set<String> {
        val runtime = AndroidCantaHandler(applicationContext)
        return when {
            runtime.isAuthorized -> runtime.suspendedPackages(packages)
            else -> runCatching { DhizukuPrivilege.suspendedAmong(packages) }.getOrDefault(emptySet())
        }
    }
}