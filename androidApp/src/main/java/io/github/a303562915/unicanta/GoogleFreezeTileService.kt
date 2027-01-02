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

    /**
     * 上一次刷新读到的组状态；`null` = 还没读到过。点击时按它决定方向，而不是让 Activity
     * 自己去反推——见 [onClick] 的注释。
     */
    @Volatile
    private var lastKnownFrozen: Boolean? = null

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        // 目标方向在**按下的这一刻**定死，随 Intent 一起带过去。以前是 Activity 自己读一次状态再
        // 取反，于是面板收起期间又被点一下（或系统把 onClick 派发两次）就有两个 Activity 并行：
        // 第一个解冻完，第二个读到"已经解冻"→ 反过来把整组再次冻上，用户看到的就是"解冻了又
        // 自动冻回去"。方向传给 Activity 之后重复触发是幂等的，不会翻转。
        collapseTo(GoogleFreezeActionActivity::class.java, targetSuspend = lastKnownFrozen?.not())
    }

    // 长按**没有**回调：`android.service.quicksettings.TileService` 没有 onLongClick（写过一版，
    // 编译报 "overrides nothing"）。系统对磁贴的长按只会打开这一格的设置页，应用收不到事件；
    // 想「点一下就进 App」只能把 onClick 本身改成打开 Activity（现在是冻结/解冻，保持原样）。
    /**
     * 把面板收起并启动 [activity]；Android 14 起要求走 PendingIntent。
     *
     * @param targetSuspend 目标动作：`true` 冻结、`false` 解冻、`null` 让 Activity 自己按当前状态判断。
     */
    private fun collapseTo(activity: Class<*>, targetSuspend: Boolean? = null) {
        val intent = Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (targetSuspend != null) intent.putExtra(GoogleFreezeActionActivity.EXTRA_SUSPEND, targetSuspend)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // requestCode 按方向分开、并且 FLAG_UPDATE_CURRENT：extras 不参与 PendingIntent 的
            // 匹配，同一个 requestCode 会原样复用上一次那个 intent（里头的方向还是上一次的），
            // 于是"这次点了冻结、跑出来的却是解冻"。
            val requestCode = when (targetSuspend) {
                true -> 1
                false -> 2
                null -> 0
            }
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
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
            val frozen = suspended.isNotEmpty()
            lastKnownFrozen = frozen
            withContext(Dispatchers.Main) {
                qsTile?.apply {
                    state = if (frozen) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    label = getString(R.string.tile_google_freeze)
                    // 以前这里用 `R.mipmap.ic_launcher`：那是应用的自适应图标，面板里被画成一块
                    // 方形色块，看不出"冻/解冻"。改成同一套线条的雪花：线稿 = 还没冻，实心 = 已冻。
                    icon = Icon.createWithResource(
                        this@GoogleFreezeTileService,
                        if (frozen) R.drawable.ic_qs_frozen else R.drawable.ic_qs_freeze,
                    )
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
