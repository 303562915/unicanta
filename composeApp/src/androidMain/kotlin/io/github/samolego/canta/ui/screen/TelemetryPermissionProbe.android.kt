package io.github.samolego.canta.ui.screen

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.samolego.canta.data.app.AppInfo

/** Reads declared and granted permissions using Android PackageManager. */
@Composable
internal actual fun rememberTelemetryPermissionProbe(userId: Int?): (AppInfo) -> List<String> {
    val context = LocalContext.current
    val userContext = runCatching {
        val userHandleClass = Class.forName("android.os.UserHandle")
        val userHandle = userHandleClass.getMethod("of", Int::class.javaPrimitiveType)
            .invoke(null, userId ?: (Process.myUid() / 100_000))
        Context::class.java.getMethod("createContextAsUser", userHandleClass, Int::class.javaPrimitiveType)
            .invoke(context, userHandle, 0) as Context
    }.getOrNull() ?: context
    val packageManager = userContext.packageManager
    return { app ->
        runCatching {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.MATCH_UNINSTALLED_PACKAGES)
            val flags = info.requestedPermissionsFlags.orEmpty()
            info.requestedPermissions.orEmpty().mapIndexedNotNull { index, permission ->
                permission?.takeIf {
                    (flags.getOrNull(index) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
                }
            }
        }.getOrDefault(emptyList())
    }
}
