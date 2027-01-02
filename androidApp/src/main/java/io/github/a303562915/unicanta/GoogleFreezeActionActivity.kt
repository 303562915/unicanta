package io.github.a303562915.unicanta

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.widget.Toast
import io.github.samolego.canta.core.AndroidCantaHandler
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.DhizukuCantaHandler
import io.github.samolego.canta.core.dhizuku.DhizukuPrivilege
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicLong

/**
 * 下拉磁贴点下去之后真正干活的地方。
 *
 * 为什么不是 `TileService.onClick` 里直接做：磁贴服务是系统短暂绑定出来的一个壳，面板一收就
 * 可能被销毁，协程跟着被取消——用户看到的就是"点了没反应"。这里借 Hail `ApiActivity` 的同一
 * 个做法：磁贴只负责起一个透明 Activity，动作在一个正常的 Activity 生命周期里跑完，成没成
 * 都用 toast 说出来，然后自己 finish。
 *
 * 方向（冻结还是解冻）由磁贴按下时刻的状态决定、经 [EXTRA_SUSPEND] 传进来；没有这个 extra
 * （比如以后别的地方直接启动这个 Activity）才自己读一次状态反推。
 */
class GoogleFreezeActionActivity : Activity() {

    companion object {
        private const val TAG = "GoogleFreezeAction"

        /** 目标动作：`true` 冻结、`false` 解冻。见 `GoogleFreezeTileService.onClick`。 */
        const val EXTRA_SUSPEND = "io.github.a303562915.unicanta.extra.SUSPEND"

        /** 同一瞬间被拉起两次时只让一次真的执行；差值在这个窗口内视为重复。 */
        private const val DEDUPE_MS = 1500L

        /**
         * 上一次开始执行的时刻（`elapsedRealtime`，`0` = 这一次开机还没执行过任何动作）。
         *
         * 磁贴面板收起的过程中被再点一下、或者系统把一次点击派发成两次，都会开出第二个 Activity；
         * 两个实例各读一次状态再取反的结果可能相反——先解冻、再被第二个实例冻回去，就是用户说的
         * "解冻了又自动冻结上"。
         */
        private val lastActionAt = AtomicLong(0L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // getAndSet 是原子的：两个并发实例拿到的是不同的"上一次"，第二个算出差值≈0 就自己退出。
        val now = SystemClock.elapsedRealtime()
        val previous = lastActionAt.getAndSet(now)
        if (previous != 0L && now - previous < DEDUPE_MS) {
            LogUtils.i(TAG, "skip: another tile action started ${now - previous} ms ago")
            finish()
            return
        }
        Thread { runAction() }.start()
    }

    private fun runAction() {
        runBlocking {
            val packages = googleServiceApps.map { it.packageName }
            try {
                val handler = suspendHandler()
                if (handler == null) {
                    finishWith("这个快捷需要 Shizuku 或 Dhizuku 通道")
                    return@runBlocking
                }
                val requested = requestedAction()
                // 磁贴没带方向（旧版磁贴，或别的地方直接启动这个页面）才读一次状态反推。
                val freeze = if (requested != null) {
                    requested
                } else {
                    val suspended = when (handler) {
                        is AndroidCantaHandler -> handler.suspendedPackages(packages)
                        else -> runCatching { DhizukuPrivilege.suspendedAmong(packages) }
                            .getOrDefault(emptySet())
                    }
                    suspended.isEmpty()
                }
                val installed = packages.filter { pkg ->
                    runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
                }
                if (installed.isEmpty()) {
                    finishWith("这台设备上没有找到 Google 服务")
                    return@runBlocking
                }
                LogUtils.i(TAG, "tile: ${if (freeze) "freeze" else "thaw"} ${installed.size} package(s)")
                handler.setSuspendedApps(installed, freeze).collect { /* 只看最终状态 */ }
                finishWith(
                    if (freeze) {
                        "已冻结 ${installed.size} 个 Google 服务"
                    } else {
                        val suffix = if (autoFreezeOnLockScreen()) "（锁屏自动冻结开着，锁屏后还会冻上）" else ""
                        "已解冻 ${installed.size} 个$suffix"
                    }
                )
            } catch (error: Exception) {
                LogUtils.e(TAG, "tile action failed", error)
                finishWith("操作失败：${error.message.orEmpty()}")
            }
        }
    }

    /** 磁贴带过来的方向；没带返回 `null`，由调用方读状态反推。 */
    private fun requestedAction(): Boolean? {
        val intent = getIntent() ?: return null
        return if (intent.hasExtra(EXTRA_SUSPEND)) intent.getBooleanExtra(EXTRA_SUSPEND, true) else null
    }

    /**
     * 设置里「锁屏后自动冻结 Google 服务」开着没有。开着时解冻只是暂时的：`GoogleAutoFreezeService`
     * 收到 `ACTION_SCREEN_OFF` 就整组再冻回来——那正是"解冻完又自己冻上"的另一半来源，所以在
     * toast 里直接说清楚，别让用户以为解冻没生效。
     */
    private suspend fun autoFreezeOnLockScreen(): Boolean {
        val app = application as? CantaApplication ?: return false
        val settings = app.dependencies.settings
        // `runCatching` 的 lambda 不是 suspend 的，`first()` 得直接包在 try 里。
        return try {
            settings.autoFreezeGoogleFlow.first()
        } catch (error: Exception) {
            LogUtils.w(TAG, "could not read autoFreezeGoogle: ${error.message.orEmpty()}")
            false
        }
    }

    /** 有 Shizuku 用 Shizuku，否则 Dhizuku；都没有返回 null。 */
    private fun suspendHandler(): CantaHandler? {
        val runtime = AndroidCantaHandler(applicationContext)
        return when {
            runtime.isAuthorized -> runtime
            else -> DhizukuCantaHandler(applicationContext, runtime).takeIf { it.isAuthorized }
        }
    }

    private fun finishWith(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            // 动作结束，把磁贴那一格重新读一次状态：否则面板收着的时候它还是旧的灰。
            runCatching {
                TileService.requestListeningState(
                    applicationContext,
                    ComponentName(applicationContext, GoogleFreezeTileService::class.java),
                )
            }
            finish()
        }
    }
}
