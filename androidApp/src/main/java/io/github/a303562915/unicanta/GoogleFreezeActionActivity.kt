package io.github.a303562915.unicanta

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import io.github.samolego.canta.core.AndroidCantaHandler
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.DhizukuCantaHandler
import io.github.samolego.canta.core.dhizuku.DhizukuPrivilege
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.runBlocking

/**
 * 下拉磁贴点下去之后真正干活的地方。
 *
 * 为什么不是 `TileService.onClick` 里直接做：磁贴服务是系统短暂绑定出来的一个壳，面板一收就
 * 可能被销毁，协程跟着被取消——用户看到的就是"点了没反应"。这里借 Hail `ApiActivity` 的同一
 * 个做法：磁贴只负责起一个透明 Activity，动作在一个正常的 Activity 生命周期里跑完，成没成
 * 都用 toast 说出来，然后自己 finish。
 */
class GoogleFreezeActionActivity : Activity() {

    private companion object {
        const val TAG = "GoogleFreezeAction"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                val suspended = when (handler) {
                    is AndroidCantaHandler -> handler.suspendedPackages(packages)
                    else -> runCatching { DhizukuPrivilege.suspendedAmong(packages) }
                        .getOrDefault(emptySet())
                }
                val freeze = suspended.isEmpty()
                val installed = packages.filter { pkg ->
                    runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
                }
                if (installed.isEmpty()) {
                    finishWith("这台设备上没有找到 Google 服务")
                    return@runBlocking
                }
                LogUtils.i(TAG, "tile: ${if (freeze) "freeze" else "thaw"} ${installed.size} package(s)")
                handler.setSuspendedApps(installed, freeze).collect { /* 只看最终状态 */ }
                finishWith(if (freeze) "已冻结 ${installed.size} 个 Google 服务" else "已解冻 ${installed.size} 个")
            } catch (error: Exception) {
                LogUtils.e(TAG, "tile action failed", error)
                finishWith("操作失败：${error.message.orEmpty()}")
            }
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
