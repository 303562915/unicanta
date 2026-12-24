package io.github.a303562915.unicanta

import android.app.Application
import com.eynnzerr.telemetrycleaner.initializeTelemetryCleaner
import io.github.samolego.canta.core.AndroidCantaPlatform
import android.os.Build
import io.github.samolego.canta.BuildInfo
import io.github.samolego.canta.core.CantaAppDependencies
import io.github.samolego.canta.data.community.BrowserVaultCloud
import io.github.samolego.canta.data.community.CommunityRpc
import io.github.samolego.canta.provideAndroidDependencies
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.FileCrashReportStore
import java.io.File

class CantaApplication : Application() {

    val platform: AndroidCantaPlatform by lazy { AndroidCantaPlatform(this) }

    val dependencies: CantaAppDependencies by lazy { provideAndroidDependencies(this, platform) }

    /** Crash report of the previous run, kept in private storage; never leaves the device by itself. */
    val crashReports: FileCrashReportStore by lazy { FileCrashReportStore(File(filesDir, "crash_report.txt")) }

    override fun onCreate() {
        super.onCreate()
        initializeTelemetryCleaner(this)
        crashReports.installHandler(
            appVersion = BuildInfo.VERSION_NAME,
            platform = "android",
            osVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
        )
        // Force-initialize dependencies (settings/presets load) eagerly.
        dependencies.handler
        // 应用内浏览器账号密码的云备份通道：进程一起来就装好，浏览器 Activity 直接可用。
        BrowserVaultCloud.install(
            CommunityRpc(
                dependencies.httpClient,
                identityToken = { DeviceIdentity.ensure(dependencies.settings) },
            ),
        )
    }
}
