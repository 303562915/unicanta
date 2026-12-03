package io.github.samolego.canta.data.app

import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.google_service_backup
import io.github.samolego.canta.generated.resources.google_service_calendar
import io.github.samolego.canta.generated.resources.google_service_config
import io.github.samolego.canta.generated.resources.google_service_contacts
import io.github.samolego.canta.generated.resources.google_service_gms
import io.github.samolego.canta.generated.resources.google_service_gsf
import io.github.samolego.canta.generated.resources.google_service_login
import io.github.samolego.canta.generated.resources.google_service_maps
import io.github.samolego.canta.generated.resources.google_service_partner
import io.github.samolego.canta.generated.resources.google_service_play
import org.jetbrains.compose.resources.StringResource

/** 一个 Google 服务包：包名 + 资源里的名字（名字走 strings，别的语言跟着翻译走）。 */
data class GoogleServiceApp(val packageName: String, val label: StringResource)

/**
 * 预设里列的那些 Google 服务包。
 *
 * 只当清单用：对话框拿它把包名换成好读的名字，真正的「这台机器上有没有」还是看设备报上来的
 * 包列表（见 `GoogleServicesDialog` 的 `apps` 参数）。
 */
val googleServiceApps: List<GoogleServiceApp> = listOf(
    GoogleServiceApp("com.google.android.gms", Res.string.google_service_gms),
    GoogleServiceApp("com.google.android.gsf", Res.string.google_service_gsf),
    GoogleServiceApp("com.android.vending", Res.string.google_service_play),
    GoogleServiceApp("com.google.android.gsf.login", Res.string.google_service_login),
    GoogleServiceApp("com.google.android.syncadapters.contacts", Res.string.google_service_contacts),
    GoogleServiceApp("com.google.android.syncadapters.calendar", Res.string.google_service_calendar),
    GoogleServiceApp("com.google.android.backuptransport", Res.string.google_service_backup),
    GoogleServiceApp("com.google.android.partnersetup", Res.string.google_service_partner),
    GoogleServiceApp("com.google.android.configupdater", Res.string.google_service_config),
    GoogleServiceApp("com.google.android.apps.maps", Res.string.google_service_maps),
)
