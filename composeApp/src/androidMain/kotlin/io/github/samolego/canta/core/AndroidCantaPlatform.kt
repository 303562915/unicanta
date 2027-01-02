package io.github.samolego.canta.core

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.media.MediaDrm
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.util.Size
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.eynnzerr.telemetrycleaner.TelemetryCleanerLauncher
import io.github.samolego.canta.core.root.rootMayBeAvailable
import io.github.samolego.canta.core.shizuku.ShizukuPermission
import io.github.samolego.canta.core.shizuku.ShizukuShell
import io.github.samolego.canta.data.community.ResearchApp
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.packages.hasSystemUpdate
import io.github.samolego.canta.packages.isInstalledForUser
import io.github.samolego.canta.packages.isSystem
import io.github.samolego.canta.ui.permission.canReadInstalledApps
import io.github.samolego.canta.ui.web.InAppBrowserActivity
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.recordPendingUpdateInstall
import io.github.samolego.canta.util.updatePendingUpdateInstallChannel
import io.github.samolego.canta.util.clearPendingUpdateInstall
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import io.github.samolego.canta.core.root.RootShell
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.system.exitProcess

class AndroidCantaPlatform(
    private val context: Context,
) : CantaPlatform {

    companion object {
        private const val TAG = "AndroidCantaPlatform"
        private const val RECENT_CHAT_PHOTO_LIMIT = 24
        private const val CHAT_THUMBNAIL_SIZE = 192

        /**
         * 压缩后长边的上限（像素）。2560 是照着"手机截图别被降采样"定的：1080×2400 的截图
         * 长边 2400，落在 2560 以内，压的时候不会被缩小，只是重编码一次；以前写 2048 会把长边
         * 2400 的截图先砍到 2048，字直接变形。照片这边 4000×3000 按 2 的幂采一次到 2000×1500
         * （长边 2000 < 2560），内存从 48MB 掉到 12MB，后面的质量循环才跑得动。
         */
        private const val COMPRESS_LONG_EDGE = 2560

        /**
         * 尺寸最多退几轮，每轮 ×0.75：2560 → 1920 → 1440 → 1080。配合质量 92/85/78/72 四档，
         * 一次调用最坏 4 轮 × 4 档 = 16 次 JPEG 编码；正常照片第一轮第一档就落地。
         */
        private const val COMPRESS_ROUNDS = 4

        /**
         * 头像最后的分辨率：256×256 够一个 96dp 的圆在 3 倍屏上清晰（288 像素），再大只是体积。
         */
        private const val AVATAR_EDGE = 256

        /**
         * 头像压不下去时退到的下限：128 已经是一个 44dp 小圆的 3 倍屏分辨率，再小就看得出来糊。
         */
        private const val AVATAR_EDGE_FLOOR = 128

        /**
         * 头像解码时的长边上限：一张两千万像素的原图直接解 ARGB_8888 要几十 MB，而这里最后只留一个
         * 256 的方图。1024 留出了裁切和缩放需要的余量，也把内存压到 4MB 以内。
         */
        private const val AVATAR_SOURCE_EDGE = 1024

        /** One channel's error line in the install report: the cause, not the whole `pm` dump. */
        private const val INSTALL_ERROR_CHARS = 160

        /** 「存储到」界面的默认类型：名单是 JSON，但用户常把它改名成 .txt，所以按纯文本给。 */
        private const val SAVE_MIME = "text/plain"

        /**
         * 推荐页安装记录最多留几条。
         *
         * 这是给详情页用的一份纯缓存，一个 GitHub 项目一条，正常用户一辈子碰不到 200 条。
         * 到了上限就按 JSON 对象键顺序丢掉最旧的，防止这个文件无限长（每条也就几十字节，
         * 但没上限的东西迟早会被写坏）。
         */
        private const val REMEMBERED_INSTALL_LIMIT = 200

        /** 推荐页那套记录（读 APK、装没装、上次装的 tag）用的日志 tag，与更新链路分开。 */
        private const val RECOMMEND_TAG = "Recommend"

        /** Suffix of the file that records the SHA-256 of a downloaded APK, next to the APK. */
        private const val HASH_SUFFIX = ".sha256"

        /** One on-disk slot for the self-update APK, regardless of release channel or mirror. */
        private const val UPDATE_APK_FILE = "canta-update.apk"

        /** Sidecar recording which update URL a reused APK was fetched from. */
        private const val UPDATE_URL_SUFFIX = ".url"

        /**
         * How long a root install may take. Generous on purpose: `pm install` of a 30 MB APK on a
         * busy phone can take a while, and cutting it short would kill the shared shell — the next
         * command would then cost another authorization prompt.
         */
        private const val ROOT_INSTALL_TIMEOUT_MILLIS = 120_000L

        /**
         * How long one `pm install` over Shizuku may take. Longer than a bare shell command: the
         * package manager unpacks and verifies a 30 MB APK inside this wait, and cutting it short
         * would report a failure for an install that is in fact completing.
         */
        private const val PM_INSTALL_TIMEOUT_MILLIS = 180_000L

        /** Where root puts the APK before `pm` reads it: `/data/local/tmp` is the place `pm` names. */
        private const val ROOT_TMP_APK = "/data/local/tmp/.canta-update.apk"

        /** Keep Base64 chunks under execve's argument limit; 67,500 bytes encode to 90,000 chars. */
        private const val BASE64_PUSH_CHUNK_BYTES = 67_500

        /** How long a silent socket may stay open before the transfer is called stalled. */
        private const val STALL_TIMEOUT_MILLIS = 45_000L

        /** Reaching GitHub at all: DNS plus TLS plus one round trip, with room for a slow node. */
        private const val CONNECT_TIMEOUT_MILLIS = 20_000L

        /**
         * Ceiling for one resumed segment, not for the whole APK: a transfer that is cut is
         * continued by the next attempt, so slow is fine and never finishing is not.
         */
        private const val DOWNLOAD_TIMEOUT_MILLIS = 10 * 60 * 1000L

        /** Bytes per read, and the unit progress moves in when the server announces no size. */
        private const val DOWNLOAD_CHUNK_BYTES = 64 * 1024

        /**
         * 分段下载的下限：低于这个体积不值当分——一条连接几次往返就下完了，多开段只是多几次
         * 握手。自更新包（约 18 MB）走的就是单流那一条，推荐应用里的大包才进分段。
         */
        private const val SEGMENT_MIN_BYTES = 8L * 1024 * 1024

        /**
         * 分几段。4 段是移动网络上"能跑满又不出事"的折中：再多只是多几条会失败的连接，
         * 而图床（Cloudflare）对同一客户端的并发请求本来就有限速。
         */
        private const val SEGMENT_COUNT = 4

        /** Where a file handed to the share sheet is staged when the Download folder is out of reach. */
        private const val SHARE_DIRECTORY = "share"

        /**
         * How many times one APK is attempted before the page is told it failed. Every attempt
         * after the first resumes from the bytes already on disk, so this is not "download it six
         * times": a flaky proxy node costs a few seconds, not the whole file.
         */
        private const val DOWNLOAD_ATTEMPTS = 6

        /** Back-off between attempts: 1.5 s, 3 s, 6 s, 12 s, 20 s. */
        private const val RETRY_BASE_DELAY_MILLIS = 1_500L
        private const val RETRY_MAX_DELAY_MILLIS = 20_000L

        /**
         * The two answer codes the resume depends on. They are compared as numbers, not through
         * `HttpStatusCode` constants: over HTTP/2 the engine's value carries an empty reason
         * phrase and never equals the constant, so the transfer would quietly start over.
         */
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        /**
         * 能接管 `application/vnd.android.package-archive` 的第三方安装器，按优先级排。
         *
         * `com.rosan.installer.x.revived` 正是推荐榜里那条（wxxsfxyzm/InstallerX-Revived），
         * 原版 InstallerX 是 `com.rosan.installer.x`。两者都注册了 `ACTION_VIEW` + APK 的 mime
         * （`InstallerActivity`，exported），把包交给它，等于用用户自己配好的那一套
         * （Shizuku / root / 自动确认）去装，比我们逐条试 `pm` 通道快，也不会先弹一串「装不上」。
         */
        private val INSTALLER_X_PACKAGES = listOf(
            "com.rosan.installer.x.revived",
            "com.rosan.installer.x",
        )

        /**
         * The installers whose builds cannot be replaced by this repo's APK: F-Droid and the
         * clients that talk to it, all of which re-sign what they install. The plain package name
         * of F-Droid itself is what most devices report; the rest are the clients people actually
         * use to browse the same index.
         */
        private val FDROID_INSTALLERS = setOf(
            "org.fdroid.fdroid",
            "com.looker.droidify",
            "com.machiav3lli.fdroid",
        )
    }

    @Volatile
    private var biometricActivity: FragmentActivity? = null

    /** Runs `pm install` as Shizuku; created on first update, not for every page. */
    private val shell by lazy { ShizukuShell.shared(context) }

    /**
     * One update download at a time. The start-up check and the about page ask for the same APK,
     * and both write the same partial file: without this, two writers would interleave into a
     * file neither of them can finish. The second caller waits and then finds the finished APK.
     */
    private val updateDownload = Mutex()

    /**
     * One install at a time. The start-up path and the about page can both decide to install the
     * same APK (both fetched it, both found it newer), and two `pm install` runs of one package
     * make one of them fail for no reason the reader can act on — the second is serialized here
     * and then finds the package already replaced.
     */
    private val updateInstall = Mutex()

    /** 相册挑选器：在 [attachActivity] 里注册，注册之后才能 launch。 */
    private var imagePicker: ActivityResultLauncher<PickVisualMediaRequest>? = null
    private var pendingImage: CompletableDeferred<Uri?>? = null
    private var multipleImagePicker: ActivityResultLauncher<PickVisualMediaRequest>? = null
    private var pendingImages: CompletableDeferred<List<Uri>?>? = null

    private var chatPhotoPermissionLauncher: ActivityResultLauncher<Array<String>>? = null
    private var pendingChatPhotoPermission: CompletableDeferred<Unit>? = null
    private var requestedChatPhotoPermission = false

    /**
     * 通知栏那一条。第一次真正要弹（或被问"能不能弹"）的时候才建：一个从不看消息的启动不该
     * 顺手去碰系统通知服务。
     */
    private val chatNotifier by lazy { ChatNotifier(context) }

    /** 通知权限的申请器；和相册挑选器一样，只能在 [attachActivity] 里注册。 */
    private var notifyPermissionLauncher: ActivityResultLauncher<String>? = null

    /** 文件挑选器（导入名单用）：同样只能在 [attachActivity] 里注册。 */
    private var textFilePicker: ActivityResultLauncher<Array<String>>? = null

    /** 正在等哪一次挑文件的结果；同一时刻只会有一个。 */
    private var pendingTextFile: CompletableDeferred<String?>? = null

    /** 小米 bugreport 压缩包选择器（电池健康测量用）；同样只能在 [attachActivity] 里注册。 */
    private var bugreportFilePicker: ActivityResultLauncher<Array<String>>? = null

    /** 正在等哪一次 bugreport 选择结果（拿到的是 Uri，随后再流式解压）。 */
    private var pendingBugreportFile: CompletableDeferred<Uri?>? = null

    /** 紫罗兰工具箱：任意文件选择器（分区镜像 / 模块 zip），选中后复制到应用缓存。 */
    private var anyFilePicker: ActivityResultLauncher<Array<String>>? = null
    private var pendingAnyFile: CompletableDeferred<String?>? = null

    /** 「保存到」挑选器（导出到用户选的位置用）：同样只能在 [attachActivity] 里注册。 */
    private var saveFileLauncher: ActivityResultLauncher<String>? = null

    /** 导出 APK 的「保存到」挑选器。 */
    private var apkExportLauncher: ActivityResultLauncher<String>? = null

    /** 正在等哪一次保存的结果；同一时刻只会有一个。 */
    private var pendingSaveFile: CompletableDeferred<String?>? = null

    /** 正在导出的 APK 包名。 */
    private var pendingApkPkg: String? = null

    /** 正在等哪一次权限申请的结果；同一时刻只会有一个。 */
    private var pendingNotifyPermission: CompletableDeferred<Boolean>? = null

    /**
     * 从通知栏点进来的会话号。
     *
     * 用 `SharedFlow` 而不是 `StateFlow`：这是一次性事件，"点了一条通知"发生过一次就该让页面
     * 走一次，状态式的值会让界面每重组一次又把那一页推一遍。
     */
    private val chatIntentFlow = MutableSharedFlow<Long>(extraBufferCapacity = 8)

    /**
     * 还没有订阅者时要补发的那一个会话号。
     *
     * 冷启动的顺序是 `attachActivity` → 交 intent → 才轮到 Compose 开始收集，所以第一条必然是
     * 在没人听的时候到的。`SharedFlow` 在没有订阅者时会把值丢掉（replay 是 0），于是这一格就是
     * 那份"先存着"：第一个收集者上来时先把它交出去，再转去听后面的。
     */
    @Volatile
    private var pendingChatIntent: Long = 0L

    /**
     * 点群邀请链接进来的邀请码。
     *
     * 和会话号那一格同样的理由：冷启动时 intent 比第一个收集者先到，`SharedFlow` 没有 replay
     * 就会把它丢掉，所以没人听的时候先存在这里，第一个收集者上来时补发一次。
     */
    @Volatile
    private var pendingInviteCode: String = ""

    private val inviteCodeFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private val sponsorScreenshotFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    private val sponsorReturnFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    @Volatile
    private var sponsorCodeVisible = false
    @Volatile
    private var sponsorLeftForeground = false
    private var screenshotCallback: Activity.ScreenCaptureCallback? = null

    override val sponsorCodeScreenshots: Flow<Unit> = sponsorScreenshotFlow
    override val sponsorAppReturns: Flow<Unit> = sponsorReturnFlow

    override fun armSponsorReturn() {
        sponsorLeftForeground = false
    }

    override fun reportSponsorActivityPaused() {
        if (sponsorCodeVisible) sponsorLeftForeground = true
    }

    override fun reportSponsorActivityResumed() {
        if (sponsorCodeVisible && sponsorLeftForeground) {
            sponsorLeftForeground = false
            sponsorReturnFlow.tryEmit(Unit)
        }
    }

    override fun reportSponsorCodeScreenshot() {
        if (sponsorCodeVisible) sponsorScreenshotFlow.tryEmit(Unit)
    }

    override fun setSponsorCodeVisible(visible: Boolean) {
        sponsorCodeVisible = visible
        val activity = biometricActivity ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (visible && screenshotCallback == null) {
            val callback = Activity.ScreenCaptureCallback {
                reportSponsorCodeScreenshot()
            }
            runCatching {
                activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
                screenshotCallback = callback
            }.onFailure { LogUtils.w(TAG, "赞助码截图检测未启用：${it.message}") }
        } else if (!visible) {
            screenshotCallback?.let { callback ->
                runCatching { activity.unregisterScreenCaptureCallback(callback) }
                screenshotCallback = null
            }
        }
    }

    /** Attach the activity (from `onCreate`); used for biometric prompts and the photo picker. */
    fun attachActivity(activity: FragmentActivity) {
        biometricActivity = activity
        // 必须在这里注册（Activity 还没进入 STARTED），之后再注册会抛 IllegalStateException。
        imagePicker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            val waiting = pendingImage
            pendingImage = null
            waiting?.complete(uri)
        }
        multipleImagePicker = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
            val waiting = pendingImages
            pendingImages = null
            waiting?.complete(uris)
        }
        chatPhotoPermissionLauncher = activity.registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            val waiting = pendingChatPhotoPermission
            pendingChatPhotoPermission = null
            waiting?.complete(Unit)
        }
        // 通知权限同理：`registerForActivityResult` 必须在 Activity 进入 STARTED 之前登记。
        notifyPermissionLauncher = activity.registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            val waiting = pendingNotifyPermission
            pendingNotifyPermission = null
            waiting?.complete(granted)
        }
        // 导入名单：系统文件选择器挑一个 json/txt，读成字符串交回去。
        textFilePicker = activity.registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            val waiting = pendingTextFile
            pendingTextFile = null
            if (uri == null) {
                waiting?.complete(null)
            } else {
                val text = runCatching {
                    activity.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().decodeToString()
                    }
                }.getOrNull()
                waiting?.complete(text)
            }
        }
        // 电池健康：挑一个小米 bugreport 压缩包，先只把 Uri 交回来，解压在 readBugreportLines 里流式做。
        bugreportFilePicker = activity.registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            val waiting = pendingBugreportFile
            pendingBugreportFile = null
            waiting?.complete(uri)
        }
        // 紫罗兰工具箱：任意文件挑一个，复制到应用缓存交给 root shell（分区写入 / 模块刷入）。
        anyFilePicker = activity.registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            val waiting = pendingAnyFile
            pendingAnyFile = null
            if (uri == null) {
                waiting?.complete(null)
            } else {
                Thread {
                    val target = runCatching {
                        val dir = File(context.cacheDir, "violet_picked").apply { mkdirs() }
                        val raw = displayNameOf(uri).substringAfterLast('/')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .take(80)
                            .ifEmpty { "file" }
                        val out = File(dir, "${System.currentTimeMillis()}_$raw")
                        val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                            out.outputStream().use { output -> input.copyTo(output) }
                            true
                        } ?: false
                        if (copied) out.absolutePath else null
                    }.getOrNull()
                    waiting?.complete(target)
                }.start()
            }
        }
        // 导出名单 / 恢复脚本：系统的「存储到」界面，用户自己决定放哪里（U 盘、网盘挂载、
        // 随便哪个文件夹），而不是只能落在 Download/Canta 里。
        saveFileLauncher = activity.registerForActivityResult(
            ActivityResultContracts.CreateDocument(SAVE_MIME),
        ) { uri ->
            val waiting = pendingSaveFile
            pendingSaveFile = null
            if (uri == null) {
                waiting?.complete(null)
            } else {
                val where = runCatching {
                    activity.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(pendingSaveContent.toByteArray())
                    }
                    displayNameOf(uri)
                }.getOrNull()
                pendingSaveContent = ""
                waiting?.complete(where)
            }
        }
        // 导出 APK：SAF「保存到」，选好位置后把 APK 文件复制过去。
        apkExportLauncher = activity.registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"),
        ) { uri ->
            val pkg = pendingApkPkg ?: return@registerForActivityResult
            pendingApkPkg = null
            if (uri != null) {
                runCatching {
                    val info = context.packageManager.getApplicationInfo(pkg, 0)
                    java.io.File(info.sourceDir).inputStream().use { src ->
                        activity.contentResolver.openOutputStream(uri)?.use { out -> src.copyTo(out) }
                    }
                }.onFailure { LogUtils.e(TAG, "Could not extract $pkg", it) }
            }
        }
    }

    /** 正在写的正文；SAF 的回调不带内容，只能从这一格取。写完就清空。 */
    private var pendingSaveContent: String = ""

    /** 「Download/Canta/canta-deletion-list.json」这种给人看的落点。 */
    private fun displayNameOf(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        } ?: uri.lastPathSegment ?: uri.toString()
    }.getOrDefault(uri.toString())

    /** Detach the activity when it is destroyed. */
    fun detachActivity(activity: FragmentActivity) {
        if (biometricActivity !== activity) return
        screenshotCallback?.let { callback ->
            runCatching { activity.unregisterScreenCaptureCallback(callback) }
        }
        screenshotCallback = null
        sponsorCodeVisible = false
        sponsorLeftForeground = false
        biometricActivity = null
        // 活动没了，挂着的挑选器也就没用了：再点图片会重新进 attachActivity 注册。
        imagePicker = null
        pendingImage?.complete(null)
        pendingImage = null
        multipleImagePicker = null
        pendingImages?.complete(null)
        pendingImages = null
        chatPhotoPermissionLauncher = null
        pendingChatPhotoPermission?.complete(Unit)
        pendingChatPhotoPermission = null
        notifyPermissionLauncher = null
        pendingNotifyPermission = null
        textFilePicker = null
        pendingTextFile = null
        bugreportFilePicker = null
        pendingBugreportFile?.complete(null)
        pendingBugreportFile = null
        anyFilePicker = null
        pendingAnyFile?.complete(null)
        pendingAnyFile = null
        saveFileLauncher = null
        pendingSaveFile = null
        pendingSaveContent = ""
    }

    /**
     * 让用户自己挑保存位置。取消、超时（三分钟）或没有活动可挂界面都回答 null。
     *
     * 拉起的是系统的「存储到」界面（SAF），所以位置由用户定：U 盘、网盘挂载、任意文件夹。
     */
    override suspend fun saveFileAs(
        fileName: String,
        content: String,
        mimeType: String,
    ): String? {
        val launcher = saveFileLauncher ?: return null
        val waiting = CompletableDeferred<String?>()
        pendingSaveFile = waiting
        pendingSaveContent = content
        val launchFailed = withContext(Dispatchers.Main) {
            runCatching { launcher.launch(fileName) }.isFailure
        }
        if (launchFailed) {
            pendingSaveFile = null
            pendingSaveContent = ""
            waiting.complete(null)
        }
        val where = withTimeoutOrNull(180_000L) { waiting.await() }
        if (pendingSaveFile === waiting) {
            pendingSaveFile = null
            pendingSaveContent = ""
        }
        return where
    }

    /**
     * 让用户从文件管理器里挑一个文本文件。
     *
     * 用户取消、超时（三分钟）或者当前没有活动可以挂选择器，都回答 null——调用方把 null 当成
     * "没有选"，不弹错误。编码按 UTF-8 解：导出的 JSON 就是它写的。
     */
    override suspend fun pickTextFile(mimeTypes: List<String>): String? {
        val launcher = textFilePicker ?: return null
        val waiting = CompletableDeferred<String?>()
        pendingTextFile = waiting
        val launchFailed = withContext(Dispatchers.Main) {
            runCatching { launcher.launch(mimeTypes.toTypedArray()) }.isFailure
        }
        if (launchFailed) {
            pendingTextFile = null
            waiting.complete(null)
        }
        val text = withTimeoutOrNull(180_000L) { waiting.await() }
        if (pendingTextFile === waiting) {
            pendingTextFile = null
        }
        return text
    }

    override fun readToolPref(key: String): String? =
        context.getSharedPreferences("unicanta_violet_tools", Context.MODE_PRIVATE)
            .getString(key, null)

    override fun writeToolPref(key: String, value: String?) {
        val editor = context.getSharedPreferences("unicanta_violet_tools", Context.MODE_PRIVATE).edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }

    override suspend fun pickFileToCache(mimeTypes: List<String>): String? {
        val launcher = anyFilePicker ?: return null
        if (pendingAnyFile != null) return null
        val waiting = CompletableDeferred<String?>()
        pendingAnyFile = waiting
        val launchFailed = withContext(Dispatchers.Main) {
            runCatching { launcher.launch(mimeTypes.toTypedArray()) }.isFailure
        }
        if (launchFailed) {
            pendingAnyFile = null
            waiting.complete(null)
        }
        val path = withTimeoutOrNull(180_000L) { waiting.await() }
        if (pendingAnyFile === waiting) {
            pendingAnyFile = null
        }
        return path
    }

    override fun currentUserId(): Int = android.os.Process.myUid() / 100_000

    override fun deleteToolCacheFile(path: String) {
        runCatching {
            val dir = File(context.cacheDir, "violet_picked").canonicalFile
            val file = File(path).canonicalFile
            if (file.parentFile == dir) file.delete()
        }
    }

    /**
     * 电池健康测量：挑一个小米 bugreport 压缩包，流式解开两层 zip（外层 zip → 内层 bugreport-*.zip
     * → bugreport-*.txt），把文本逐行交给 [onLine]。参考项目 Ozx-68102/XiaomiLog2Battery 的
     * `BatteryProcessor` 就是这两层，这里不把整份日志读进内存。
     */
    override suspend fun readBugreportLines(
        mimeTypes: List<String>,
        onLine: (String) -> Unit,
    ): Boolean {
        val launcher = bugreportFilePicker ?: return false
        val waiting = CompletableDeferred<Uri?>()
        pendingBugreportFile = waiting
        val launchFailed = withContext(Dispatchers.Main) {
            runCatching { launcher.launch(mimeTypes.toTypedArray()) }.isFailure
        }
        if (launchFailed) {
            pendingBugreportFile = null
            waiting.complete(null)
        }
        val uri = withTimeoutOrNull(180_000L) { waiting.await() }
        if (pendingBugreportFile === waiting) {
            pendingBugreportFile = null
        }
        if (uri == null) return false
        return withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    openBugreportText(input)?.use { reader ->
                        var lines = 0
                        var reachedEnd = false
                        while (lines < 5_000_000) {
                            val line = reader.readLine()
                            if (line == null) {
                                reachedEnd = true
                                break
                            }
                            onLine(line)
                            lines += 1
                        }
                        reachedEnd
                    }
                } ?: false
            }.getOrDefault(false)
        }
    }

    /** 从外层 bugreport zip 解到内层 zip，再解出 txt；流式读取，只认 `bugreport*` 开头的条目。 */
    private fun openBugreportText(input: InputStream): BufferedReader? {
        val outer = ZipInputStream(BufferedInputStream(input))
        while (true) {
            val entry = outer.nextEntry ?: break
            if (entry.isDirectory) continue
            val name = entry.name.substringAfterLast('/')
            if (!name.startsWith("bugreport") || !name.endsWith(".zip")) continue
            val inner = ZipInputStream(BufferedInputStream(outer))
            while (true) {
                val innerEntry = inner.nextEntry ?: break
                if (innerEntry.isDirectory) continue
                val innerName = innerEntry.name.substringAfterLast('/')
                if (!innerName.startsWith("bugreport") || !innerName.endsWith(".txt")) continue
                return BufferedReader(InputStreamReader(inner, Charsets.UTF_8))
            }
            return null
        }
        return null
    }

    /**
     * 系统栏底色跟着页面背景走，见 [CantaPlatform.followSystemBarColor]。
     *
     * 顺手把窗口自身的底色也换成同一个颜色：`enableEdgeToEdge()` 生效时用不到（内容本来就画到
     * 系统栏底下），但在不让应用铺到系统栏下面的 ROM 上，那两条的缝隙露的就是窗口底色——同色
     * 之后「黑框」不再是一条看得见的边。
     */
    /**
     * 系统强调色：Android 12（API 31）起框架里有 `android.R.color.system_accent1_500`，
     * Monet 取的就是这一格。低版本没有这组资源，`getColor` 会抛 `Resources.NotFoundException`，
     * 这里吞掉返回 0 —— 调用方据此退回 FlClash 的默认蓝。
     *
     * 为什么不用 Material You 的 `DynamicColors`：那是给 Material 自己的 theme 用的，我们整套
     * 色板是自己派的（见 `FlAccent`），只要一个种子色，不需要它重做一遍颜色角色。
     */
    override fun systemAccentArgb(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
        return runCatching {
            context.getColor(android.R.color.system_accent1_500)
        }.getOrDefault(0)
    }

    @Suppress("DEPRECATION")
    override fun followSystemBarColor(backgroundArgb: Long, lightBars: Boolean) {
        // `biometricActivity` 就是 attachActivity 记下的那个 Activity，这里只是借它，不再多一个字段。
        val activity = biometricActivity ?: return
        val color = backgroundArgb.toInt()
        activity.runOnUiThread {
            runCatching {
                val window = activity.window
                window.setBackgroundDrawable(ColorDrawable(color))
                // Android 15 起系统强制 edge-to-edge，这两个 setter 已经是空操作；更早的版本上
                // 它们才是真正决定系统栏颜色的那一个。
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    window.statusBarColor = color
                    window.navigationBarColor = color
                }
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    // 浅色背景要深色图标，深色背景要浅色图标；写反了在纯色条上直接看不见。
                    isAppearanceLightStatusBars = lightBars
                    isAppearanceLightNavigationBars = lightBars
                }
            }.onFailure { LogUtils.w(TAG, "系统栏配色没设上：${it.message}") }
        }
    }

    override suspend fun pickImages(): List<ByteArray> = pickImageUris().mapNotNull { readImageUri(it) }

    override suspend fun pickFeedbackImages(remaining: Int): List<ByteArray> =
        pickImageUris().take(remaining + 1).mapIndexed { index, uri ->
            if (index == remaining) ByteArray(0) else readImageUri(uri) ?: ByteArray(0)
        }

    private suspend fun pickImageUris(): List<Uri> = withContext(Dispatchers.Main.immediate) {
            val launcher = multipleImagePicker ?: return@withContext emptyList()
            if (pendingImages != null || pendingImage != null || pendingChatPhotoPermission != null) return@withContext emptyList()
            val waiting = CompletableDeferred<List<Uri>?>()
            pendingImages = waiting
            try {
                launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } catch (_: ActivityNotFoundException) {
                if (pendingImages === waiting) pendingImages = null
                return@withContext emptyList()
            } catch (_: IllegalStateException) {
                if (pendingImages === waiting) pendingImages = null
                return@withContext emptyList()
            } catch (_: SecurityException) {
                if (pendingImages === waiting) pendingImages = null
                return@withContext emptyList()
            }
            try {
                waiting.await().orEmpty()
            } catch (cancelled: CancellationException) {
                // Keep the launcher slot reserved until its callback arrives, otherwise a late result
                // from this picker could be delivered to a newer request.
                waiting.cancel(cancelled)
                throw cancelled
            }
    }

    override suspend fun pickImage(): ByteArray? {
        val uri = withContext(Dispatchers.Main.immediate) {
            val launcher = imagePicker ?: return@withContext null
            if (pendingImage != null || pendingChatPhotoPermission != null) return@withContext null
            val waiting = CompletableDeferred<Uri?>()
            pendingImage = waiting
            try {
                launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } catch (_: ActivityNotFoundException) {
                pendingImage = null
                return@withContext null
            } catch (_: IllegalStateException) {
                pendingImage = null
                return@withContext null
            } catch (_: SecurityException) {
                pendingImage = null
                return@withContext null
            }
            // Keep the slot reserved until the launcher returns, even if this screen leaves.
            // The callback clears the slot; a late result must never go to a newer chat.
            waiting.await()
        } ?: return null
        return readImageUri(uri)
    }

    @Suppress("DEPRECATION")
    private fun chatPhotoPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasChatPhotoAccess(): Boolean = chatPhotoPermissions().any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    private suspend fun ensureChatPhotoAccess(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (hasChatPhotoAccess()) return@withContext true
        pendingChatPhotoPermission?.let {
            withTimeoutOrNull(180_000L) { it.await() }
            return@withContext hasChatPhotoAccess()
        }
        val launcher = chatPhotoPermissionLauncher ?: return@withContext false
        // Do not reopen the permission dialog on every panel visit after denial.
        if (requestedChatPhotoPermission || pendingImage != null) return@withContext false
        val waiting = CompletableDeferred<Unit>()
        pendingChatPhotoPermission = waiting
        requestedChatPhotoPermission = true
        try {
            launcher.launch(chatPhotoPermissions())
        } catch (_: IllegalStateException) {
            pendingChatPhotoPermission = null
            requestedChatPhotoPermission = false
            return@withContext false
        } catch (_: SecurityException) {
            pendingChatPhotoPermission = null
            return@withContext false
        }
        withTimeoutOrNull(180_000L) { waiting.await() }
        if (pendingChatPhotoPermission === waiting) pendingChatPhotoPermission = null
        hasChatPhotoAccess()
    }

    @Suppress("DEPRECATION")
    override suspend fun recentChatPhotos(): List<RecentChatPhoto> {
        if (!ensureChatPhotoAccess()) return emptyList()
        return withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val idColumn = MediaStore.Images.Media._ID
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC, $idColumn DESC"
            val rows = mediaOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val args = Bundle().apply {
                        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortOrder)
                        putInt(ContentResolver.QUERY_ARG_LIMIT, RECENT_CHAT_PHOTO_LIMIT)
                    }
                    resolver.query(collection, arrayOf(idColumn), args, null)
                } else {
                    resolver.query(collection, arrayOf(idColumn), null, null, sortOrder)
                }
            } ?: return@withContext emptyList()

            val ids = mediaOrNull {
                rows.use { cursor ->
                    buildList<Long> {
                        while (size < RECENT_CHAT_PHOTO_LIMIT && cursor.moveToNext()) add(cursor.getLong(0))
                    }
                }
            } ?: return@withContext emptyList()

            ids.mapNotNull { id ->
                coroutineContext.ensureActive()
                val uri = ContentUris.withAppendedId(collection, id)
                mediaOrNull {
                    val thumbnail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        resolver.loadThumbnail(uri, Size(CHAT_THUMBNAIL_SIZE, CHAT_THUMBNAIL_SIZE), null)
                    } else {
                        MediaStore.Images.Thumbnails.getThumbnail(
                            resolver, id, MediaStore.Images.Thumbnails.MICRO_KIND, null,
                        )
                    } ?: return@mediaOrNull null
                    try {
                        val output = ByteArrayOutputStream()
                        if (thumbnail.compress(Bitmap.CompressFormat.JPEG, 82, output)) {
                            RecentChatPhoto(id.toString(), output.toByteArray())
                        } else {
                            null
                        }
                    } finally {
                        thumbnail.recycle()
                    }
                }
            }
        }
    }

    override suspend fun readChatPhoto(id: String): ByteArray? {
        val mediaId = id.toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (!hasChatPhotoAccess()) return null
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)
        val bytes = readImageUri(uri) ?: return null
        // 线内（≤ ImageBed.MAX_BYTES）且是通用格式（JPEG/PNG/GIF/WebP）就原字节返回，
        // 不重编码：截图一过 JPEG 就糊，而这条路径（最近照片面板）以前是无条件压的，等于
        // 所有截图都逃不过一次降采样。HEIC 必须压一次，否则别人点开是张破图。
        if (bytes.size <= ImageBed.MAX_BYTES && ImageBed.isWebReadable(bytes)) return bytes
        return withContext(Dispatchers.Default) { compressImage(bytes, ImageBed.MAX_BYTES) }
    }

    private suspend fun readImageUri(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        mediaOrNull { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
    }

    /**
     * 把一张聊天图存进相册。
     *
     * Q 起写 `Pictures/UniCanta`，走 MediaStore 的 `RELATIVE_PATH` + `IS_PENDING`，**不需要任何
     * 权限**；P 及更早没有 scoped storage，只能直接写公共 Pictures 目录（需要
     * WRITE_EXTERNAL_STORAGE，见 manifest 里那条 `maxSdkVersion="28"`），没授权就回答 false。
     *
     * 失败一律回答 false、不抛异常：存不下来只该在按钮旁边出一句提示，不该把看图界面打断。
     */
    @Suppress("DEPRECATION") // WRITE_EXTERNAL_STORAGE / getExternalStoragePublicDirectory 只在 P 及更早的分支里用
    override suspend fun saveChatImage(fileName: String, bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val name = fileName.trim().ifBlank { "chat-image.jpg" }
        val mime = ImageBed.contentTypeOf(bytes)
        return withContext(Dispatchers.IO) {
            mediaOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/UniCanta")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver
                        .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@mediaOrNull false
                    val written = context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        true
                    } ?: false
                    if (!written) {
                        // 半截的条目留在相册里是一张打不开的破图，删掉再报失败。
                        runCatching { context.contentResolver.delete(uri, null, null) }
                        return@mediaOrNull false
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                    true
                } else {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        return@mediaOrNull false
                    }
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "UniCanta",
                    )
                    if (!dir.isDirectory && !dir.mkdirs()) return@mediaOrNull false
                    File(dir, name).writeBytes(bytes)
                    true
                }
            } ?: false
        }
    }

    private inline fun <T> mediaOrNull(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Permissions may change during a query, or a photo may be deleted before it is opened.
        null
    }

    /**
     * 把一张图压到 [maxBytes] 以内，返回 JPEG 字节；解不开、压不下去就回答 null。
     *
     * **同步、会占住线程几十到几百毫秒**（一张两千万像素的照片光是解码就要这么久），调用方
     * （`ChatScreen.sendImage`）已经把它挪到 `Dispatchers.Default` 上再调，别在组合或主线程里直接调。
     *
     * 三步，上一步不够就进下一步：
     *  1. 只读尺寸（`inJustDecodeBounds`，不解码像素），按 2 的幂设 `inSampleSize`，让长边落地
     *     不超过 [COMPRESS_LONG_EDGE]（2560）。这一步决定后面会不会 OOM：原图 4000×3000 直接解
     *     ARGB_8888 要 48MB，采样到 4 之后只剩 12MB。
     *  2. 质量从 92 往下试到 72（每档递减），第一档 ≤ [maxBytes] 就返回。多数照片到这儿就完了；
     *     最低档从 60 提到 72，是因为超限之后进来的多是十几兆的超清照片和长截图，质量给太低
     *     文字就全是毛边。
     *  3. 还不够就把尺寸乘 0.75 重来，最多 [COMPRESS_ROUNDS] 轮（2560 → 1920 → 1440 → 1080）。
     *     到最后一轮还超就回答 null——回去让人换一张，比硬塞一张 3MB 的进聊天好。
     *
     * 中间那张缩放过的位图用完就 `recycle()`：一段聊天连着发几张图时，不回收会攒出一堆
     * 十几 MB 的 native 内存。
     */
    override fun compressImage(bytes: ByteArray, maxBytes: Int): ByteArray? {
        if (bytes.isEmpty() || maxBytes <= 0) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // 2 的幂采样：BitmapFactory 只认 2 的幂，其余值会向下取到最近的 2 的幂。
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > COMPRESS_LONG_EDGE) {
            sample *= 2
        }
        var current = runCatching {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull() ?: return null

        try {
            var round = 0
            while (true) {
                for (quality in 92 downTo 72 step 5) {
                    val out = ByteArrayOutputStream()
                    val encoded = runCatching {
                        current.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    }.getOrDefault(false)
                    if (encoded && out.size() <= maxBytes) return out.toByteArray()
                }
                round++
                if (round >= COMPRESS_ROUNDS) return null
                val scaled = runCatching {
                    Bitmap.createScaledBitmap(
                        current,
                        (current.width * 3 / 4).coerceAtLeast(1),
                        (current.height * 3 / 4).coerceAtLeast(1),
                        true,
                    )
                }.getOrNull() ?: return null
                if (scaled !== current) {
                    current.recycle()
                    current = scaled
                }
            }
        } finally {
            if (!current.isRecycled) current.recycle()
        }
    }

    /**
     * 头像：按 [crop] 裁成方块、缩到 [AVATAR_EDGE]，再压到 [maxBytes] 以内（20–200KB 那一档）。
     *
     * 和 [compressImage] 的差别是目的：聊天图要能放大看，所以留长边 2560；头像最后只画一个 96dp 的
     * 圆，体积全给质量更划算。四步，前一步不够就进下一步：
     *
     *  1. 只读尺寸，按 2 的幂采样到长边 ≤ [AVATAR_SOURCE_EDGE]（1024）。这一步决定会不会 OOM。
     *  2. 按 [crop] 的归一化矩形取下那块，取短边裁成正方形；[crop] 为 null 就是整图居中裁方。
     *  3. 缩到 256×256，质量从 92 往下试到 70，第一档 ≤ [maxBytes] 就返回。
     *  4. 都超就把边长缩到 ×0.75（256 → 192 → 128）再来一轮，到 [AVATAR_EDGE_FLOOR] 还超就回答 null，
     *     让调用方说一句"换一张"。
     *
     * 中间产生的位图用完就 `recycle()`：连着换几张头像时不回收会攒出几十 MB 的 native 内存。
     * **同步、会占住线程几十到几百毫秒**，调用方必须挪到 `Dispatchers.Default`。
     */
    override fun compressAvatar(bytes: ByteArray, crop: ImageCrop?, maxBytes: Int): ByteArray? {
        if (bytes.isEmpty() || maxBytes <= 0) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > AVATAR_SOURCE_EDGE) {
            sample *= 2
        }
        var current = runCatching {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull() ?: return null

        try {
            // 归一化矩形 → 采样后位图上的像素；越界的部分夹回图内，块边取两者的短边。
            val left = ((crop?.left ?: 0f).coerceIn(0f, 1f) * current.width).toInt()
                .coerceIn(0, current.width - 1)
            val top = ((crop?.top ?: 0f).coerceIn(0f, 1f) * current.height).toInt()
                .coerceIn(0, current.height - 1)
            val wantedWidth = ((crop?.width ?: 1f).coerceIn(0.01f, 1f) * current.width).toInt().coerceAtLeast(1)
            val wantedHeight = ((crop?.height ?: 1f).coerceIn(0.01f, 1f) * current.height).toInt().coerceAtLeast(1)
            val side = minOf(wantedWidth, wantedHeight, current.width - left, current.height - top)
                .coerceAtLeast(1)
            val squared = runCatching { Bitmap.createBitmap(current, left, top, side, side) }
                .getOrNull() ?: return null
            if (squared !== current) {
                current.recycle()
                current = squared
            }

            var edge = AVATAR_EDGE
            while (true) {
                val scaled = if (current.width == edge && current.height == edge) {
                    current
                } else {
                    runCatching { Bitmap.createScaledBitmap(current, edge, edge, true) }.getOrNull()
                        ?: return null
                }
                try {
                    for (quality in 92 downTo 70 step 2) {
                        val out = ByteArrayOutputStream()
                        val encoded = runCatching {
                            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                        }.getOrDefault(false)
                        if (encoded && out.size() <= maxBytes) return out.toByteArray()
                    }
                } finally {
                    if (scaled !== current && !scaled.isRecycled) scaled.recycle()
                }
                if (edge <= AVATAR_EDGE_FLOOR) return null
                edge = maxOf(edge * 3 / 4, AVATAR_EDGE_FLOOR)
            }
        } finally {
            if (!current.isRecycled) current.recycle()
        }
    }

    // ------------------------------------------------------------------ 通知

    /**
     * 入口（`MainActivity`）把拿到的 intent 交进来，解析出"从哪条通知点进来的"。
     *
     * 不是从通知来的 intent 直接返回：正常点图标启动时 extra 是空的，这里什么也不会发生。
     * 解析完就把 extra 摘掉——同一个 intent 可能被再交一次（配置变化重建 Activity），摘掉之后
     * 第二次不会再导航一遍。
     */
    fun takeChatIntent(intent: Intent?) {
        val conversation = chatNotifier.conversationOf(intent)
        if (conversation <= 0L) return
        intent?.removeExtra(ChatNotifier.EXTRA_CONVERSATION_ID)
        // 没人听的时候先存着（见 [pendingChatIntent]）；有人在听就直接投进去。
        if (chatIntentFlow.subscriptionCount.value == 0) {
            pendingChatIntent = conversation
        } else {
            chatIntentFlow.tryEmit(conversation)
        }
    }

    override val chatIntents: Flow<Long> = flow {
        val waiting = pendingChatIntent
        if (waiting > 0L) {
            pendingChatIntent = 0L
            emit(waiting)
        }
        emitAll(chatIntentFlow)
    }

    /**
     * 入口（`MainActivity`）把拿到的 intent 交进来，解析出「点的是哪一条群邀请链接」。
     *
     * 只认 `unicanta://group/<code>`：scheme 和 host 都对上才取最后一段当邀请码，别的 URL、
     * 普通点图标启动都当没发生。解析完把 data 换成空的，同一个 intent 被再交一次（配置变化
     * 重建 Activity、或者 `singleTop` 复用）不会重复进群。
     */
    fun takeInviteIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val scheme = data.scheme ?: return
        if (!scheme.equals("unicanta", ignoreCase = true)) return
        val host = data.host ?: return
        if (!host.equals("group", ignoreCase = true)) return
        val code = data.lastPathSegment?.trim().orEmpty()
        if (code.isEmpty()) return
        intent.data = Uri.EMPTY
        if (inviteCodeFlow.subscriptionCount.value == 0) {
            pendingInviteCode = code
        } else {
            inviteCodeFlow.tryEmit(code)
        }
    }

    override val groupInviteCodes: Flow<String> = flow {
        val waiting = pendingInviteCode
        if (waiting.isNotEmpty()) {
            pendingInviteCode = ""
            emit(waiting)
        }
        emitAll(inviteCodeFlow)
    }

    override fun canNotify(): Boolean = chatNotifier.canPost()

    /** Android 有「申请通知权限」这一步（13 起是运行时权限），所以页顶那条提示摆得出来。 */
    override val canRequestNotify: Boolean = true

    /**
     * 申请通知权限，回答最后给没给。
     *
     * 没有活动可以挂申请器、或者这台机器根本不需要这一步（Android 13 以下）时，直接回答
     * [canNotify]——调用方拿它当"现在能不能弹"，不当成"用户拒绝了一次"。
     */
    override suspend fun requestNotifyPermission(): Boolean {
        if (canNotify()) return true
        val launcher = notifyPermissionLauncher ?: return false
        val waiting = CompletableDeferred<Boolean>()
        pendingNotifyPermission = waiting
        withContext(Dispatchers.Main) {
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        // 和相册一样的耐心上限：人可能把系统对话框放着不管，界面不能永远挂在那里。
        val granted = withTimeoutOrNull(180_000L) { waiting.await() } ?: false
        if (pendingNotifyPermission === waiting) {
            pendingNotifyPermission = null
        }
        return granted
    }

    override fun notifyChat(conversationId: Long, title: String, body: String, unread: Int) {
        // 权限没给就什么也不弹：这一步不申请，申请是设置页那个开关的事。
        if (!canNotify()) return
        chatNotifier.notify(conversationId, title, body, unread)
    }

    override fun clearChatNotices() = chatNotifier.clearAll()

    override fun startChatNoticeService(owner: String, token: String) {
        ChatNoticeService.start(context, owner, token)
    }

    override fun stopChatNoticeService() {
        ChatNoticeService.stop(context)
    }

    override fun setChatNoticeForeground(visible: Boolean) {
        // 直接写共享属性；伴生对象里再显式写 setAppVisible(Boolean) 会和 Kotlin 属性生成的
        // JVM setter 撞签名（Platform declaration clash）。
        ChatNoticeService.appVisible = visible
    }

    override fun scheduleLearningReminder(enabled: Boolean, time: String) =
        LearningReminder.schedule(context, enabled, time)

    /**
     * 短提示统一走应用内的「美化 toast」（`ThemeToastHost` 那条主题色 snackbar），不再用系统的
     * `android.widget.Toast`：系统那条是灰底白字的"打印"样式，观感跟应用主题脱节，Android 12+
     * 还会被系统按前台通知规则截断。消息经 [messages] 交给 `CantaApp` 里的 `SnackbarHostState`
     * 排队显示，和桌面 / 网页端同一套观感。
     */
    private val snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 64)

    override val messages: Flow<String> = snackbarMessages

    override fun showMessage(message: String) {
        // 一次性事件：没有订阅者（应用还没组合）时进缓冲，缓冲满才丢；有订阅者时立刻上屏。
        // `tryEmit` 不挂起、线程安全，IO 线程也能直接调——旧系统 Toast 还必须在主线程 show。
        snackbarMessages.tryEmit(message)
    }

    override fun supportsVpnDetection(): Boolean = true

    /**
     * 真实连接一次站点，量到响应头的耗时。走系统默认网络（VPN 开着就经 VPN），
     * 所以能用来判断「直连不通」还是「站点本身不通」。
     */
    override suspend fun probeUrl(url: String, timeoutMs: Long): SiteProbeResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        fun elapsedMs(): Long = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        val parsed = runCatching { java.net.URL(url) }.getOrNull()
        if (parsed == null || (parsed.protocol != "http" && parsed.protocol != "https")) {
            return@withContext SiteProbeResult(false, reason = SiteProbeReason.INVALID_URL)
        }
        val connection = runCatching {
            parsed.openConnection() as? java.net.HttpURLConnection
        }.getOrNull() ?: return@withContext SiteProbeResult(false, reason = SiteProbeReason.UNSUPPORTED)
        val timeout = timeoutMs.coerceIn(1_000L, 30_000L).toInt()
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = timeout
            connection.readTimeout = timeout
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) UniCanta Site Probe")
            connection.setRequestProperty("Accept", "*/*")
            val code = connection.responseCode
            val ms = elapsedMs()
            if (code in 200..399) {
                SiteProbeResult(true, ms, code, SiteProbeReason.OK)
            } else {
                SiteProbeResult(false, ms, code, SiteProbeReason.HTTP_ERROR)
            }
        } catch (e: java.net.SocketTimeoutException) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.TIMEOUT)
        } catch (e: java.net.UnknownHostException) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.DNS)
        } catch (e: java.net.ConnectException) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.CONNECT)
        } catch (e: javax.net.ssl.SSLException) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.TLS)
        } catch (e: java.io.IOException) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.NETWORK)
        } catch (e: Exception) {
            SiteProbeResult(false, elapsedMs(), reason = SiteProbeReason.UNKNOWN)
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    /**
     * True while a VPN, or an app told to route through Android's always-on VPN setting, carries the
     * traffic. Clash-style clients (FlClash, Karing on this phone) describe themselves as VPN apps
     * when they take over routing, so this covers the usual proxy setups without knowing about any
     * one of them.
     */
    override fun isVpnActive(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    }.getOrDefault(false)

    override fun isDownloadProxyActive(): Boolean {
        if (isVpnActive()) return true
        return runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val proxy = manager.defaultProxy ?: return@runCatching false
            !proxy.host.isNullOrBlank() && proxy.port > 0 ||
                proxy.pacFileUrl != android.net.Uri.EMPTY
        }.getOrDefault(false)
    }

    /**
     * Opens the proxy client's own screen when one is installed: connecting is a button inside that
     * app, and this is the shortest path to it. Falls back to the system VPN settings, then to the
     * wireless settings, so the button never does nothing.
     */
    override fun openProxySettings(): Boolean {
        val candidates = listOf(
            // Same order as the runtime page: the client this phone is most likely to run first.
            Intent(Intent.ACTION_MAIN).setPackage("com.follow.clash").addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Intent.ACTION_MAIN).setPackage("com.nebula.karing").addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Settings.ACTION_VPN_SETTINGS),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
        )
        for (intent in candidates) {
            val opened = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (opened) return true
        }
        LogUtils.w(TAG, "No VPN settings screen answered")
        return false
    }

    /**
     * 打开系统那块 Wi-Fi / 移动数据面板。
     *
     * API 29 起有专门的面板（`ACTION_INTERNET_CONNECTIVITY`），拉下来就是网络开关，换 Wi-Fi 或
     * 切流量一步到位；旧系统退回无线设置页。与 [openProxySettings] 分开，是因为"连不上"的原因
     * 不一样：代理没开、还是这张网自己不通，解法不是同一个按钮。
     */
    override fun openNetworkSettings(): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
            }
            add(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
        for (intent in candidates) {
            val opened = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (opened) return true
        }
        LogUtils.w(TAG, "No network settings screen answered")
        return false
    }

    /**
     * Asks the package manager who installed this package. `getInstallSourceInfo` needs API 30;
     * below that the deprecated `getInstallerPackageName` answers the same question and is the only
     * thing available, so the warning is suppressed rather than worked around.
     */
    override fun isInstalledFromFdroid(): Boolean = runCatching {
        val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
        installer in FDROID_INSTALLERS
    }.getOrDefault(false)

    override fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // 设备上没有能处理 VIEW 的浏览器（或浏览器被禁用）时 startActivity 会抛
        // ActivityNotFoundException；原来直接冒到主线程就是闪退（crash_reports 里
        // 图片链接与项目主页链接都踩过）。打不开就提示一句，页面本身继续用。
        runCatching { context.startActivity(intent) }.onFailure {
            showMessage("没有可用的应用打开这个链接")
        }
    }

    /** 机场等官网走应用内 WebView：不跳外部浏览器，也不会被系统浏览器/拦截页挡掉。 */
    override fun openInAppBrowser(url: String): Boolean = InAppBrowserActivity.open(context, url)

    /**
     * Opens the manager's own screen. [android.content.pm.PackageManager.getLaunchIntentForPackage]
     * returns null for an installed app that has no launcher entry, which is the whole test here:
     * nothing else about the package has to be known, and a missing app is a plain false.
     */
    override fun openApp(packageName: String): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return@runCatching false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    /** Opens the embedded app directly on the Dhizuku setup guide. */
    override fun openTelemetryDhizukuGuide(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            showMessage("遥测清理需要 Android 10 或更高版本")
            false
        } else {
            TelemetryCleanerLauncher.openDhizukuGuide(context)
            true
        }
    }.onFailure { showMessage("打开 Dhizuku 引导失败：${it.message ?: "未知错误"}") }.getOrDefault(false)

    /** Launches the imported upstream app as a full-screen UniCanta destination. */
    override fun openTelemetryCleaner(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            showMessage("遥测清理需要 Android 10 或更高版本")
            true
        } else {
            TelemetryCleanerLauncher.open(context)
            true
        }
    }.onFailure { showMessage("打开遥测清理失败：${it.message ?: "未知错误"}") }.getOrDefault(false)

    /**
     * Tries the app's own schemes before the web page. `startActivity` is the check: a scheme no
     * installed app claims throws [android.content.ActivityNotFoundException] here, which is the one
     * test that still works on Android 11+, where [Intent.resolveActivity] also needs a
     * `queries` entry in the manifest per scheme.
     */
    override fun openLink(web: String, vararg appSchemes: String): Boolean {
        for (scheme in appSchemes) {
            val intent = Intent(Intent.ACTION_VIEW, scheme.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = try {
                context.startActivity(intent)
                true
            } catch (e: Exception) {
                // No handler (or a security refusal): the next spelling, then the web page.
                LogUtils.w(TAG, "No app for '$scheme': ${e.message}")
                false
            }
            if (opened) return true
        }
        if (web.isNotEmpty()) openUrl(web)
        return false
    }

    override val supportsSecureBiometricAuthentication: Boolean = true

    override fun requireBiometric(title: String, subtitle: String, onSuccess: () -> Unit) {
        val activity = biometricActivity
        if (activity == null) {
            // Fail closed: skipping authentication would bypass the setting.
            LogUtils.e(TAG, "No FragmentActivity attached; cannot authenticate")
            return
        }
        val executor = ContextCompat.getMainExecutor(context)

        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptBuilder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            // API 28/29 reject the BIOMETRIC_STRONG | DEVICE_CREDENTIAL combination.
            promptBuilder.setDeviceCredentialAllowed(true)
        }
        val promptInfo = promptBuilder.build()

        val biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    LogUtils.e(
                        TAG,
                        "Biometric error. Code: $errorCode, message: $errString"
                    )
                }

                override fun onAuthenticationFailed() {
                    LogUtils.w(TAG, "Biometric authentication failed!")
                }
            })

        biometricPrompt.authenticate(promptInfo)
    }

    /**
     * The device's lookup key for the login-free identity: a hash of `ANDROID_ID` and the build
     * fingerprint. `ANDROID_ID` is per app signing key, per user and per device, and it is the only
     * identifier a normal app may read that survives an uninstall — the serial number and the IMEI
     * need `READ_PHONE_STATE` and answer "unknown" for non-privileged apps since Android 10.
     *
     * A factory reset changes it, which is the intended limit: a new phone, or a wiped one, is a
     * new person. The raw values never leave the device; only this hash is ever sent.
     *
     * 读不到 `ANDROID_ID` 时不能只拿型号算（同型号机器型号字段完全相同，会让整批机器共用一个
     * 身份），也不能干脆不给键（那台机器卸载重装就丢了原来的号）。这时改用 [deviceAnchor]：
     * 一份本机私有、能活过卸载的随机值。
     */
    private val DEVICE_ANCHOR_FILE = "canta-device-id"
    /** MediaStore adds `.txt` to this `text/plain` item; querying without it inserted one per launch. */
    private val DEVICE_KEY_FILE = "canta-device-key.txt"
    /** 恢复码在公共目录里的文件名（明文副本，见 [recoveryCode]）。 */
    private val RECOVERY_CODE_FILE = "canta-recovery.txt"
    /** 更新通道在公共目录里的文件名（见 [savedUpdateChannel] / [saveUpdateChannel]）。 */
    private val UPDATE_CHANNEL_FILE = "canta-update-channel.txt"

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            kotlin.concurrent.thread(name = "CantaDownloadCleanup") {
                runCatching { deleteOldDownloads() }
                    .onFailure { LogUtils.w(TAG, "Download cleanup: ${it.javaClass.simpleName}") }
            }
        }
    }

    /** The primary Downloads volume is absent on some ROMs; treat it as an unavailable store. */
    private fun externalDownloadsCollection(): Uri? = runCatching {
        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }.getOrNull()

    /** Keep the newest valid copy of each Canta-generated file family and permanently delete the rest. */
    private fun deleteOldDownloads() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        data class Row(
            val id: Long,
            val family: String,
            val size: Long,
            val modified: Long,
            val name: String,
            val path: String?,
        )

        val resolver = context.contentResolver
        val collection = externalDownloadsCollection() ?: return
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
        val trashedFilter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            " AND ${MediaStore.MediaColumns.IS_TRASHED}=0"
        } else {
            ""
        }
        val filter = "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) IN (LOWER(?),LOWER(?)) " +
            "AND (${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? OR " +
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} IS NULL) " +
            "AND ${MediaStore.MediaColumns.IS_PENDING}=0$trashedFilter"
        val args = arrayOf(folder, folder.trimEnd('/'), context.packageName)
        val rows = mutableListOf<Row>()
        resolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.DATA,
            ),
            filter,
            args,
            "date_modified DESC, _id DESC",
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val family = downloadFamily(name) ?: continue
                val size = cursor.getLong(2)
                if (size in 1L..1048576L) {
                    rows += Row(
                        cursor.getLong(0),
                        family,
                        size,
                        cursor.getLong(3),
                        name,
                        cursor.getString(4),
                    )
                }
            }
        }

        val keepers = mutableMapOf<String, Row>()
        for (row in rows.sortedWith(compareByDescending<Row> { it.modified }.thenByDescending { it.id })) {
            val uri = ContentUris.withAppendedId(collection, row.id)
            if (!isValidDownloadSnapshot(uri, row.family)) continue
            if (keepers.putIfAbsent(row.family, row) == null) continue
            deleteDownloadRow(uri, row.path, row.name)
        }
        for (row in keepers.values) {
            val target = canonicalDownloadName(row.family) ?: continue
            if (row.name == target) continue
            renameDownloadRow(
                ContentUris.withAppendedId(collection, row.id),
                row.path,
                row.name,
                target,
            )
        }
        deleteTrashedDownloadRows(collection, folder)
        deleteTrashedDownloadFiles()
        cleanupDownloadFolderWithShizuku()
    }

    private fun canonicalDownloadName(family: String): String? = when (family) {
        "device-key" -> DEVICE_KEY_FILE
        "recovery" -> RECOVERY_CODE_FILE
        "channel" -> UPDATE_CHANNEL_FILE
        "operations" -> "canta-operations.csv"
        "restore-all" -> "canta-restore-all.bat"
        "restore" -> "canta-restore.bat"
        else -> null
    }

    private fun renameDownloadRow(uri: Uri, path: String?, currentName: String, targetName: String): Boolean {
        val renamed = runCatching {
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, targetName) },
                null,
                null,
            ) > 0
        }.getOrDefault(false)
        if (renamed) return true
        val file = path?.let(::File) ?: File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Canta/$currentName",
        )
        return runCatching { file.renameTo(File(file.parentFile, targetName)) }.getOrDefault(false)
    }

    private fun deleteDownloadRow(uri: Uri, path: String?, name: String) {
        val deleted = runCatching { context.contentResolver.delete(uri, null, null) > 0 }
            .getOrDefault(false)
        if (deleted) return
        val file = path?.let(::File) ?: File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Canta/$name",
        )
        runCatching { if (file.exists()) file.delete() }
            .onFailure { LogUtils.w(TAG, "Download delete skipped: ${it.javaClass.simpleName}") }
    }

    /** Previous builds only moved these copies to the recycle bin; remove that backlog too. */
    private fun deleteTrashedDownloadRows(collection: Uri, folder: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val selection = "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) IN (LOWER(?),LOWER(?)) " +
            "AND (${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? OR " +
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} IS NULL)"
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(folder, folder.trimEnd('/'), context.packageName),
            )
        }
        context.contentResolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
            ),
            queryArgs,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val original = trashedOriginalName(name) ?: continue
                if (downloadFamily(original) == null) continue
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                deleteDownloadRow(uri, cursor.getString(2), name)
            }
        }
    }

    private fun deleteTrashedDownloadFiles() {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Canta",
        )
        runCatching {
            directory.listFiles()?.forEach { file ->
                val original = trashedOriginalName(file.name) ?: return@forEach
                if (downloadFamily(original) != null) runCatching { file.delete() }
            }
        }
    }

    /** Scoped storage hides ownerless legacy files from the app; Shizuku can clean and normalize them. */
    private fun cleanupDownloadFolderWithShizuku() {
        if (!ShizukuPermission.isRuntimeRunning() || !ShizukuPermission.isCantaAuthorized()) return
        val script = """
            cd /storage/emulated/0/Download/Canta || exit 0
            for pattern in 'canta-device-key*.txt' 'canta-recovery*.txt' 'canta-update-channel*.txt' 'canta-operations*.csv' 'canta-restore-all.bat*' 'canta-restore.bat*'; do
              keep=${'$'}(ls -t ${'$'}pattern 2>/dev/null | head -n 1)
              [ -n "${'$'}keep" ] || continue
              case "${'$'}pattern" in
                canta-device-key*) target='canta-device-key.txt' ;;
                canta-recovery*) target='canta-recovery.txt' ;;
                canta-update-channel*) target='canta-update-channel.txt' ;;
                canta-operations*) target='canta-operations.csv' ;;
                canta-restore-all*) target='canta-restore-all.bat' ;;
                canta-restore.bat*) target='canta-restore.bat' ;;
              esac
              for f in ${'$'}pattern; do
                [ -f "${'$'}f" ] || continue
                [ "${'$'}f" = "${'$'}keep" ] && continue
                rm -f "${'$'}f"
              done
              [ "${'$'}keep" = "${'$'}target" ] || mv -f "${'$'}keep" "${'$'}target"
            done
            rm -f .trashed-*-canta-device-key* .trashed-*-canta-recovery* .trashed-*-canta-update-channel* .trashed-*-canta-operations* .trashed-*-canta-restore*.bat*
        """.trimIndent()
        val result = runCatching {
            kotlinx.coroutines.runBlocking {
                ShizukuShell.shared(context).run(script, timeoutMs = 10_000L)
            }
        }.getOrNull()
        if (result != null && !result.ok) {
            LogUtils.w(TAG, "Privileged download cleanup: ${result.output.take(120)}")
        }
    }

    private fun trashedOriginalName(name: String): String? =
        Regex("""^\.trashed-\d+-(canta-.+)$""").find(name)?.groupValues?.getOrNull(1)

    private fun downloadFamily(name: String): String? {
        val batNumber = name.matches(Regex("""canta-restore(?:-all)?\.bat \([0-9]+\)"""))
        return when {
            isDuplicateDownloadName(name, DEVICE_KEY_FILE) -> "device-key"
            isDuplicateDownloadName(name, RECOVERY_CODE_FILE) -> "recovery"
            isDuplicateDownloadName(name, UPDATE_CHANNEL_FILE) -> "channel"
            isDuplicateDownloadName(name, "canta-operations.csv") -> "operations"
            name == "canta-restore-all.bat" || (batNumber && name.startsWith("canta-restore-all.bat")) -> "restore-all"
            name == "canta-restore.bat" || (batNumber && name.startsWith("canta-restore.bat")) -> "restore"
            else -> null
        }
    }

    private fun isValidDownloadSnapshot(uri: Uri, family: String): Boolean {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.trimStart('\uFEFF') ?: return false
        return when (family) {
            "device-key" -> text.trim().let { value ->
                value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
            }
            "recovery" -> text.trim().isNotEmpty()
            "channel" -> text.trim() == "dev" || text.trim() == "stable"
            "operations" -> text.startsWith("time,action,result,package")
            "restore", "restore-all" -> text.startsWith("@echo off")
            else -> false
        }
    }
    private val DEVICE_ANCHOR_LENGTH = 32

    @Synchronized
    override fun deviceKey(): String = cachedDeviceKey ?: computeDeviceKey().also {
        if (it.isNotBlank()) cachedDeviceKey = it
    }

    /** 算一次就够：这台机器的键在一次进程里不会变，而 [deviceAnchor] 要碰存储。 */
    private var cachedDeviceKey: String? = null

    /**
     * 只有 `ANDROID_ID` 读得到、而且是个**能区分机器**的值时，设备键才算稳定。
     *
     * 空串、全零、全 F、以及 `9774d56d682e549c`（早期 Android 2.2 的著名 bug 值）都属于「读到了
     * 但没用」：同型号的机器会算出同一个设备键，于是共用同一个身份。这种机器设备键改用
     * [deviceAnchor]（每机一份随机值），并且界面要劝人设密码——见 `ProfileScreen` 那条提示。
     *
     * 这里直接读一次，不走 [cachedDeviceKey]：那个缓存可能早就填好了（例如界面先调过
     * [deviceKey]），再靠它反推会把「读不到」错报成「稳定」。
     */
    override fun deviceKeyIsStable(): Boolean = isAndroidIdUsable(androidIdOrEmpty()) ||
        mediaDrmDeviceId() != null

    /**
     * 这个 `ANDROID_ID` 能不能拿来区分机器。
     *
     * 判定只看"明显没信息量"的形状：空、全同一个字符（全零、全 F）、或者那个历史 bug 值。
     * 不做更聪明的判断（比如"看起来太短"），因为正常的 ANDROID_ID 是 16 位十六进制，
     * 长度已经包含在上面几条里了；多判一条就多一次误伤正常机器的机会。
     */
    private fun isAndroidIdUsable(value: String): Boolean {
        val id = value.trim()
        if (id.length < 8) return false
        val lower = id.lowercase()
        if (lower.all { it == '0' } || lower.all { it == 'f' }) return false
        if (lower == "9774d56d682e549c") return false
        return id.all { it.isLetterOrDigit() }
    }

    /** 给「身份密码」弹窗看的那一眼原值；读不到就是空串（弹窗自己会说「取不到」）。 */
    override fun androidId(): String = androidIdOrEmpty()

    private fun androidIdOrEmpty(): String = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull().orEmpty()

    private fun computeDeviceKey(): String {
        // 清数据会删掉应用私有设置，但 Download/Canta 里这份只含查找键（不是登录 token）
        // 的文件会留下。系统升级会改变 Build.FINGERPRINT，若每次重新计算就会得到新 key；
        // 先复用已经绑定的 key，避免更新系统/清数据后被服务端当成新账号。
        try {
            storedDeviceKey()?.let { return it }
        } catch (e: Exception) {
            // MediaStore may throw at query time while external_primary is still mounting.
            // This is not a missing key: don't generate or persist a replacement on this launch.
            LogUtils.w(TAG, "Device key lookup unavailable: ${e.javaClass.simpleName}")
            return ""
        }
        val androidId = androidIdOrEmpty()
        // 兼容 4.3.0 之前 ANDROID_ID 读不到时写下的公共锚点：如果它还在，必须优先继续用
        // 原来的 key。否则系统后来又能读到 ANDROID_ID 时，清数据/重装会把同一台手机拆成新号。
        val legacyAnchor = deviceAnchor(createIfMissing = false)
        val raw = if (legacyAnchor != null) {
            listOf("anchor", legacyAnchor, Build.FINGERPRINT, context.packageName)
        } else if (isAndroidIdUsable(androidId)) {
            // 读得到、而且能区分机器：**老算法一个字都不改**，线上已经绑好的 device_key 全部继续有效。
            listOf(androidId, Build.FINGERPRINT, Build.MANUFACTURER, Build.MODEL, context.packageName)
        } else {
            // 读不到、或者是全零/全 F 这种「读到了但没信息量」的值：型号字段在同型号机器上全都一样，
            // 拿它们算哈希会让整批同型号机共用一个身份（详见 [deviceAnchor]）。改用本机独有的随机
            // 锚点：既不和别人撞，也活得过卸载。
            val anchor = deviceAnchor()
            if (anchor != null) {
                listOf("anchor", anchor, Build.FINGERPRINT, context.packageName)
            } else {
                // 公共下载目录里的锚点被清掉（用户点了“清除所有数据”/删了 Canta 目录）时，
                // 再用 Widevine 的 deviceUniqueId 兜底：它是设备级稳定值，不随清数据、卸载重装变化。
                // 不把设备锚点丢成空串去建新号——那正是本次重装丢掉 1 万多号的原因。
                val mediaId = mediaDrmDeviceId() ?: return ""
                listOf("mediadrm", mediaId, context.packageName)
            }
        }
        return saveStoredDeviceKey(sha256Hex(raw.joinToString("|")))
    }

    /** 设备键只是查找键，token 仍是登录秘密；存到公共目录只为跨清数据/系统升级保持同一身份。 */
    private fun storedDeviceKey(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val collection = externalDownloadsCollection() ?: return null
        val candidates = namedDownloadUris(resolver, collection, DEVICE_KEY_FILE)
        if (candidates.isEmpty()) return null
        for (uri in candidates) {
            val key = runCatching {
                resolver.openInputStream(uri)?.use { it.readBytes().decodeToString().trim() }
            }.getOrNull() ?: continue
            if (key.length == 64 && key.all { it in '0'..'9' || it in 'a'..'f' }) return key
        }
        // A row exists, but none of the copies is readable as a valid key.
        return ""
    }

    private fun saveStoredDeviceKey(key: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return key
        // Prefer a key that appeared since the first read. Never truncate an existing row.
        val existing = try {
            storedDeviceKey()
        } catch (e: Exception) {
            LogUtils.w(TAG, "Device key lookup unavailable: ${e.javaClass.simpleName}")
            return ""
        }
        if (existing != null) return existing
        val resolver = context.contentResolver
        val collection = externalDownloadsCollection() ?: return key
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
        val uri = try {
            resolver.insert(collection, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, DEVICE_KEY_FILE)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            })
        } catch (e: Exception) {
            LogUtils.w(TAG, "Device key storage unavailable: ${e.javaClass.simpleName}")
            return key
        } ?: return key
        try {
            resolver.openOutputStream(uri, "wt")?.use { it.write(key.toByteArray()) } ?: run {
                resolver.delete(uri, null, null)
            }
        } catch (e: Exception) {
            LogUtils.w(TAG, "Device key write unavailable: ${e.javaClass.simpleName}")
            runCatching { resolver.delete(uri, null, null) }
        }
        return key
    }

    /** Include legacy ownerless rows and MediaStore's numbered filename variants. */
    private fun namedDownloadUris(resolver: ContentResolver, collection: Uri, fileName: String): List<Uri> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
        val dot = fileName.lastIndexOf('.')
        val base = if (dot >= 0) fileName.substring(0, dot) else fileName
        val extension = if (dot >= 0) fileName.substring(dot) else ""
        val trashedFilter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            " AND ${MediaStore.MediaColumns.IS_TRASHED}=0"
        } else {
            ""
        }
        // Android 10-14 keep RELATIVE_PATH spelling differences across vendors.
        val selection = "(LOWER(${MediaStore.MediaColumns.RELATIVE_PATH})=LOWER(?) OR " +
            "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH})=LOWER(?)) AND " +
            "(${MediaStore.MediaColumns.DISPLAY_NAME}=? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?) AND " +
            "(${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? OR ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} IS NULL) " +
            "AND ${MediaStore.MediaColumns.IS_PENDING}=0$trashedFilter"
        return buildList {
            val rows = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                selection,
                arrayOf(folder, folder.trimEnd('/'), fileName, "$base (%)$extension", context.packageName),
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC",
            ) ?: error("Downloads provider unavailable")
            rows.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    if (isDuplicateDownloadName(name, fileName)) {
                        add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
                    }
                }
            }
        }
    }

    /**
     * 设备级稳定标识：Widevine 的 deviceUniqueId。
     *
     * 只在 ANDROID_ID 不可用、公共目录锚点又被清掉时使用；不落盘、不上传明文，
     * 只参与 SHA-256 设备键计算。拿不到（无 DRM、模拟器、厂商裁剪）返回 null。
     */
    private fun mediaDrmDeviceId(): String? = runCatching {
        val drm = MediaDrm(UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"))
        try {
            val bytes = drm.getPropertyByteArray("deviceUniqueId")
            if (bytes == null || bytes.isEmpty()) return null
            bytes.joinToString("") { "%02x".format(it) }
        } finally {
            runCatching { drm.close() }
        }
    }.getOrNull()

    /**
     * 这台机器自己的随机锚点，卸载重装之后还在。
     *
     * 为什么需要它：`ANDROID_ID` 读不到时（贴牌机、克隆固件、部分刷机包），App 能读到的
     * 每台机器都不同的值一个都没有了，而型号字段在同型号机器上是完全相同的字符串。于是
     * [computeDeviceKey] 只剩两条路：用型号算 → 同型号机共用一个身份（一台顶掉另一台）；
     * 或者不给设备键 → 卸载重装就变成新人（原用户丢掉自己的号）。两条都伤到人。
     *
     * 所以这里补第三条：一份随机值，写在公共目录 `Download/Canta/canta-device-id`，走
     * MediaStore 且行归本包所有（`OWNER_PACKAGE_NAME`）。卸载只清应用私有数据，MediaStore
     * 的行和文件都还在，重装后本包照样读得回自己的那一行——同一台手机认回同一个身份，别的
     * 手机读不到、也不会算出同一个键。
     *
     * 拿不到时（Q 之前没有 `MediaStore.Downloads`、存储不可写、用户删了这个文件）返回 null，
     * 调用方退回「只按本地随机 token」，也就是这台机器重装算新人：宁可丢一次身份，也不让
     * 两台手机共用一个号。
     */
    private fun deviceAnchor(createIfMissing: Boolean = true): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val resolver = context.contentResolver
            val collection = externalDownloadsCollection() ?: return null
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"

            // 只认本包自己的那一行：公共下载目录里别人的同名文件既选不中，系统也不许我们读写。
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?" +
                    " AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
                arrayOf(DEVICE_ANCHOR_FILE, folder, context.packageName),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

            if (existing != null) {
                val uri = ContentUris.withAppendedId(collection, existing)
                val stored = resolver.openInputStream(uri)?.use { it.readBytes().decodeToString().trim() }
                if (stored != null && stored.length == DEVICE_ANCHOR_LENGTH && stored.all { it.isLetterOrDigit() }) {
                    return stored
                }
            }
            if (!createIfMissing) return null

            val fresh = buildString(DEVICE_ANCHOR_LENGTH) {
                while (length < DEVICE_ANCHOR_LENGTH) {
                    append(secureRandom.nextInt().toUInt().toString(16).padStart(8, '0'))
                }
            }
            val uri = if (existing != null) {
                ContentUris.withAppendedId(collection, existing)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, DEVICE_ANCHOR_FILE)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                }
                resolver.insert(collection, values) ?: return null
            }
            resolver.openOutputStream(uri, "wt")?.use { it.write(fresh.toByteArray()) } ?: return null
            fresh
        }.getOrNull()
    }

    private val secureRandom: java.security.SecureRandom by lazy { java.security.SecureRandom() }

    /**
     * 恢复码在公共目录里的那份副本（`Download/Canta/canta-recovery.txt`）。
     *
     * 为什么要有这份「明文的」副本：恢复码是唯一一条不靠本机文件也能找回身份的路，而这条路的
     * 前提是**用户记得住它**。写在公共目录里，用户换机、清数据、手滑删掉锚点之后，翻一下
     * `Download/Canta/` 就能把口令抄回来；后端只存哈希，没有任何地方能把它显示给用户。
     *
     * 它不是身份凭据本身（凭据是 token），单独泄露这份文件也只等于泄露一个口令；口令本身
     * 在后端有 IP 限速和 8 位下限。真正该保密的是 token，那份从来没有出过应用私有数据。
     */
    override fun recoveryCode(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
        val resolver = context.contentResolver
        val candidates = try {
            val collection = externalDownloadsCollection() ?: return ""
            namedDownloadUris(resolver, collection, RECOVERY_CODE_FILE)
        } catch (e: Exception) {
            LogUtils.w(TAG, "Recovery lookup unavailable: ${e.javaClass.simpleName}")
            return ""
        }
        return candidates.asSequence()
            .mapNotNull { uri ->
                runCatching { resolver.openInputStream(uri)?.use { it.readBytes().decodeToString().trim() } }
                    .getOrNull()
            }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
    }

    override fun saveRecoveryCode(code: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val resolver = context.contentResolver
            val collection = externalDownloadsCollection() ?: return
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
            val uri = namedDownloadUris(resolver, collection, RECOVERY_CODE_FILE).firstOrNull() ?:
                resolver.insert(collection, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, RECOVERY_CODE_FILE)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                }) ?: return
            resolver.openOutputStream(uri, "wt")?.use { it.write(code.toByteArray()) }
        }
    }

    /**
     * 更新通道在公共目录里的那份副本（`Download/Canta/canta-update-channel.txt`）。
     *
     * 清应用数据只清私有存储，这条记录和文件都在，所以用户之前选的是开发版还是稳定版，
     * 清数据重开之后还是那一条。只接受 `"dev"` / `"stable"`，别的值当没存过。
     */
    override fun savedUpdateChannel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
        return runCatching {
            val resolver = context.contentResolver
            val collection = externalDownloadsCollection() ?: return@runCatching ""
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
            updateChannelUris(resolver, collection, folder)
                .asSequence()
                .mapNotNull { uri ->
                    runCatching {
                        resolver.openInputStream(uri)?.use { it.readBytes().decodeToString().trim() }
                    }.getOrNull()
                }
                .firstOrNull { it == "dev" || it == "stable" }
                .orEmpty()
        }.getOrDefault("")
    }

    override fun saveUpdateChannel(channel: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val value = if (channel == "dev") "dev" else "stable"
        runCatching {
            val resolver = context.contentResolver
            val collection = externalDownloadsCollection() ?: return
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
            val existing = updateChannelUris(resolver, collection, folder).firstOrNull()
            val wroteExisting = existing != null && runCatching {
                resolver.openOutputStream(existing, "wt")?.use { output ->
                    output.write(value.toByteArray())
                    true
                } ?: false
            }.getOrDefault(false)
            if (wroteExisting) return
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, UPDATE_CHANNEL_FILE)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            }
            val uri = resolver.insert(collection, values) ?: return
            resolver.openOutputStream(uri, "wt")?.use { it.write(value.toByteArray()) }
        }
    }

    /**
     * 公共下载目录里所有同名通道副本，新的在前。
     *
     * 不强制按 OWNER_PACKAGE_NAME 过滤：部分 ROM 对旧版本创建、升级或清除数据后的行不回填
     * owner，严格按 owner 查会一个字都读不到；读文件时再逐个尝试，别的应用的文件自然打不开。
     */
    private fun updateChannelUris(
        resolver: ContentResolver,
        collection: Uri,
        folder: String,
    ): List<Uri> = namedDownloadUris(resolver, collection, UPDATE_CHANNEL_FILE)

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { byte -> ((byte.toInt() and 0xFF) or 0x100).toString(16).substring(1) }

    override fun copyToClipboard(text: String) {
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText("Canta", text))
        }.onFailure { LogUtils.w(TAG, "Clipboard write failed: ${it.message}") }
    }

    override fun readClipboard(): String? = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        clip.getItemAt(0).text?.toString()
    }.onFailure { LogUtils.w(TAG, "Clipboard read failed: ${it.message}") }.getOrNull()

    /** 把应用图标钉到桌面（系统「添加到主屏幕」）。 */
    override fun addPinShortcut(packageName: String, label: String) {
        try {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
            val shortcut = ShortcutInfoCompat.Builder(context, packageName)
                .setShortLabel(label)
                .setIntent(launch)
                .build()
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        } catch (e: Exception) {
            LogUtils.e(TAG, "Could not pin $packageName", e)
        }
    }

    /** 把应用的 APK 导出到用户选的位置。 */
    override fun extractApk(packageName: String) {
        val launcher = apkExportLauncher ?: return
        pendingApkPkg = packageName
        MainScope().launch {
            launcher.launch("$packageName.apk")
        }
    }

    override val supportsRootSystemize: Boolean get() = true

    override fun isSystemizedByCanta(packageName: String): Boolean =
        context.getSharedPreferences("canta_systemized_apps", Context.MODE_PRIVATE)
            .getStringSet("packages", emptySet())
            ?.contains(packageName) == true

    override suspend fun systemizeApp(packageName: String): SystemizeOutcome =
        AndroidSystemizer.prepare(packageName).also { result ->
            if (result.success) updateSystemizedPackage(packageName, true)
        }

    override suspend fun revertSystemize(packageName: String): SystemizeOutcome =
        AndroidSystemizer.revert(packageName).also { result ->
            if (result.success) updateSystemizedPackage(packageName, false)
        }

    private fun updateSystemizedPackage(packageName: String, systemized: Boolean) {
        val preferences = context.getSharedPreferences("canta_systemized_apps", Context.MODE_PRIVATE)
        val packages = preferences.getStringSet("packages", emptySet()).orEmpty().toMutableSet()
        if (systemized) packages.add(packageName) else packages.remove(packageName)
        preferences.edit().putStringSet("packages", packages).apply()
    }

    override suspend fun rebootForSystemize(): SystemizeOutcome = AndroidSystemizer.reboot()

    /** 起停锁屏自动冻结 Google 服务的前台服务；设置页那个开关调它。 */
    override fun setGoogleAutoFreeze(enabled: Boolean) {
        val intent = Intent(context, GoogleAutoFreezeService::class.java)
        if (!enabled) {
            context.stopService(intent)
            return
        }
        try {
            // Both callers are visible UI. Promote immediately in Service.onCreate, without
            // leaving a pending foreground-start deadline if the switch is turned off first.
            context.startService(intent)
        } catch (error: RuntimeException) {
            LogUtils.w(TAG, "自动冻结服务切换失败：${error.javaClass.simpleName}")
            showMessage("自动冻结服务切换失败，请回到前台后重试")
        }
    }

    /** 延迟冻结：交给 AlarmManager 发一条广播，见 `DeferredFreezeScheduler`。 */
    override fun scheduleDeferredFreeze(packageName: String, minutes: Int): Boolean =
        DeferredFreezeScheduler.schedule(context, packageName, minutes)

    /** 撤销还没触发的延迟冻结。 */
    override fun cancelDeferredFreeze(packageName: String) {
        DeferredFreezeScheduler.cancel(context, packageName)
    }

    /**
     * 剪贴板内容的时间戳：每次 `setPrimaryClip` 都会变，分享码识别用它区分「同一段文字又被复制了
     * 一次」（该再打开）与「同一份内容被重复读到」（什么都不做）。
     *
     * Android 12L（API 32）起有公开的 `ClipDescription.getTimestamp()`；更早的版本读同名的隐藏
     * 字段（`mTimestamp`，反射）。两条路都拿不到就回答 0，调用方退回逐字比较。
     */
    override fun clipboardStamp(): Long = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return 0L
        val description = clipboard.primaryClipDescription ?: return 0L
        if (Build.VERSION.SDK_INT >= 32) return description.timestamp
        val field = ClipDescription::class.java.getDeclaredField("mTimestamp")
        field.isAccessible = true
        (field.get(description) as? Long) ?: 0L
    }.getOrDefault(0L)

    /**
     * Writes to the shared Download folder through MediaStore, which needs no permission for
     * the app's own files and shows up in every file manager. Android 9 has no MediaStore
     * collection for Downloads, so it falls back to the app's own external folder there —
     * still readable through a file manager, no storage permission asked for.
     */
    override fun exportLog(fileName: String, content: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (writeDownload(fileName, content, "text/csv") != null) {
                "Download/Canta/$fileName"
            } else {
                writeExternalFile(fileName, content)
            }
        } else {
            writeExternalFile(fileName, content)
        }
    } catch (e: Exception) {
        LogUtils.e(TAG, "Could not write '$fileName' to the Download folder", e)
        null
    }

    /**
     * Hands [content] to the share sheet as [fileName], so it can be sent to a computer instead of
     * being looked for in a folder. Download first (the file manager sees it too), and when the
     * system has no Downloads collection the copy in the app's own folder is served through the
     * FileProvider instead.
     */
    override fun shareFile(fileName: String, content: String, mimeType: String): Boolean = try {
        val downloaded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeDownload(fileName, content, mimeType)
        } else {
            null
        }
        val uri = downloaded ?: externalFileUri(fileName, content)

        if (uri == null) {
            false
        } else {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "发送到电脑")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }
    } catch (e: Exception) {
        LogUtils.e(TAG, "Could not share '$fileName'", e)
        false
    }

    /** A shareable URI for a copy under the app's external share folder, or null when unwritable. */
    private fun externalFileUri(fileName: String, content: String): Uri? {
        val directory = context.getExternalFilesDir(SHARE_DIRECTORY)
            ?: File(context.cacheDir, SHARE_DIRECTORY)
        if (!directory.exists() && !directory.mkdirs()) return null
        val file = File(directory, fileName)
        file.writeText(content)
        return runCatching {
            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        }.getOrNull()
    }

    private fun writeDownload(fileName: String, content: String, mimeType: String): Uri? {
        val resolver = context.contentResolver
        val collection = externalDownloadsCollection() ?: return null
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"
        val canonicalFolder = folder.trimEnd('/')

        // Some ROMs store RELATIVE_PATH without the trailing slash, and older exports may have
        // left several rows with the same display name (or the system-renamed "(1)" variants).
        // Match both folder spellings, prefer this app's exact row, and remove the app's
        // duplicate rows after the write succeeds.
        val rows = mutableListOf<Triple<Long, String?, String?>>()
        val trashedFilter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            " AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
        } else {
            ""
        }
        resolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            ),
            "(LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) = LOWER(?) OR " +
                "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) = LOWER(?)) AND " +
                "(${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? OR " +
                "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} IS NULL) AND " +
                "${MediaStore.MediaColumns.IS_PENDING} = 0$trashedFilter",
            arrayOf(folder, canonicalFolder, context.packageName),
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val ownerColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameColumn) ?: continue
                if (isDuplicateDownloadName(name, fileName)) {
                    rows += Triple(cursor.getLong(idColumn), name, cursor.getString(ownerColumn))
                }
            }
        }

        val exactRows = rows.filter { it.second == fileName }
        val chosen = exactRows.firstOrNull { it.third == context.packageName }
            ?: exactRows.firstOrNull { it.third.isNullOrBlank() }
            ?: rows.firstOrNull { it.third == context.packageName }
            ?: rows.firstOrNull { it.third.isNullOrBlank() }
        val uri = if (chosen != null) {
            ContentUris.withAppendedId(collection, chosen.first)
        } else {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            }
            resolver.insert(collection, values) ?: return null
        }

        // "wt" truncates: the file always holds the whole log, never the tail of an older one.
        resolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray()) } ?: return null

        // Clean up this package's rows and legacy rows whose owner was never backfilled.
        // A row without an owner is only removed when its first line matches this export,
        // so an unrelated file placed in the same folder is left alone.
        val currentFirstLine = content.lineSequence().firstOrNull().orEmpty().take(256)
        rows.forEach { (id, _, owner) ->
            if (id != chosen?.first) {
                val duplicateUri = ContentUris.withAppendedId(collection, id)
                val removable = owner == context.packageName ||
                    (owner.isNullOrBlank() && sameFirstLine(resolver, duplicateUri, currentFirstLine))
                if (removable) {
                    runCatching { resolver.delete(duplicateUri, null, null) }
                }
            }
        }
        return uri
    }

    private fun sameFirstLine(resolver: ContentResolver, uri: Uri, expected: String): Boolean {
        if (expected.isEmpty()) return false
        return runCatching {
            resolver.openInputStream(uri)?.bufferedReader()?.use { it.readLine() }?.take(256) == expected
        }.getOrDefault(false)
    }

    /** Matches the requested download name and MediaStore's "name (1).ext" duplicates. */
    private fun isDuplicateDownloadName(name: String, fileName: String): Boolean {
        if (name == fileName) return true
        val dot = fileName.lastIndexOf('.')
        val base = if (dot >= 0) fileName.substring(0, dot) else fileName
        val extension = if (dot >= 0) fileName.substring(dot) else ""
        val prefix = "$base ("
        if (!name.startsWith(prefix) || !name.endsWith(")$extension")) return false
        val end = name.length - extension.length - 1
        if (end <= prefix.length) return false
        val number = name.substring(prefix.length, end)
        return number.isNotEmpty() && number.all { it.isDigit() }
    }

    /**
     * Downloads the APK into the app's external files directory, resuming wherever the last try
     * stopped and retrying by itself until the file is whole.
     *
     * Three things this deliberately does not do. It does not buffer the whole APK in a
     * `ByteArray` (30 MB of heap for a file that belongs on disk). It does not rely on the progress
     * callback of the engine: a download whose length the server never announces, or a plugin that
     * is not installed, leaves that callback silent — which reads as "0%" forever even though
     * bytes are arriving; counting what is written cannot lie. And it no longer throws the bytes it
     * already has away when a transfer dies: the partial file is named after the APK itself, the
     * next attempt asks for `Range: bytes=<have>-`, and a dropped proxy node costs the seconds it
     * takes to reconnect instead of the whole file.
     *
     * A transfer that stops moving fails instead of hanging: the socket timeout below is what turns
     * a stalled node into an answer, and the answer is one more attempt rather than a dead end the
     * reader has to clear by hand.
     */
    override fun setUpdateDownloadActive(active: Boolean) {
        UpdateDownloadService.setActive(context, active)
    }

    override fun setApkDownloadActive(taskId: String, active: Boolean) {
        UpdateDownloadService.setActive(context, active, owner = "recommend:$taskId")
    }

    override suspend fun downloadUpdate(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        partSuffix: String,
        cacheKey: String,
    ): UpdateDownload = updateDownload.withLock {
        downloadUpdateLocked(url, fileName, onProgress, partSuffix, cacheKey)
    }

    override val supportsApkDownload: Boolean get() = true

    /**
     * 推荐应用的安装包：先试分段并发（见 [downloadSegmented]），这条路不通就安静地退回单流。
     *
     * 为什么要分开：推荐榜里有一批几十上百兆的包（Bitwarden 98 MB、CyIME 83 MB、syncthing
     * 51 MB），单连接在移动网络上跑不满带宽；而自更新包只有十几兆，多连接带来的收益抵不过
     * 多一条会失败的路径。所以分段只挂在这条路上，[downloadUpdate] 的行为一个字没动。
     *
     * 分段那一步失败**不重试**：单流那条路本来就有断点续传加 6 次重试，两边都重试会把一次
     * 下载放大成二十几次请求。
     */
    override suspend fun downloadApk(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        partSuffix: String,
    ): UpdateDownload {
        val segmented = downloadSegmented(url, fileName, onProgress, partSuffix)
        val result = if (segmented != null) {
            LogUtils.i(LogUtils.UPDATE_TAG, "分段下载完成：$fileName")
            segmented
        } else updateDownload.withLock {
            LogUtils.i(LogUtils.UPDATE_TAG, "分段下载不可用，退回单流：$fileName")
            downloadUpdateLocked(
                url,
                fileName,
                onProgress,
                partSuffix,
                heartbeat = true,
                directory = recommendedApkDirectory(fileName),
            )
        }
        // 只在完整落盘后才清理其它源留下的临时文件。
        if (result is UpdateDownload.Done) withContext(Dispatchers.IO) { discardApkPartial(fileName) }
        return result
    }

    private fun recommendedApkDirectory(fileName: String): File {
        val updatesDirectory = context.getExternalFilesDir("updates") ?: context.filesDir
        return File(File(updatesDirectory, "recommended"), fileName)
    }

    /**
     * 手动取消下载：清掉 [fileName] 这一份包的 `.part` / `.seg*` 临时文件（含 `s$index` 源后缀）。
     * 同时清理推荐缓存目录与旧更新根目录中同名包的临时文件。
     * 正式落地的 APK 与校验文件不动。
     */
    override fun discardApkPartial(fileName: String) {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\')) return
        val directories = listOf(
            recommendedApkDirectory(fileName),
            context.getExternalFilesDir("updates") ?: context.filesDir,
        )
        val directPart = "$fileName.part"
        val directSegPrefix = "$fileName.seg"
        val sourcePrefix = "$fileName.s"
        for (directory in directories) {
            directory.listFiles { file ->
                if (!file.isFile) return@listFiles false
                val name = file.name
                if (name == directPart) return@listFiles true
                if (name.startsWith(directSegPrefix)) {
                    val tail = name.removePrefix(directSegPrefix)
                    return@listFiles tail.isNotEmpty() && tail.all { it.isDigit() }
                }
                if (name.startsWith(sourcePrefix)) {
                    val rest = name.removePrefix(sourcePrefix)
                    val dot = rest.indexOf('.')
                    if (dot <= 0) return@listFiles false
                    val source = rest.substring(0, dot)
                    if (source.isEmpty() || !source.all { it.isDigit() }) return@listFiles false
                    val tail = rest.substring(dot + 1)
                    return@listFiles tail == "part" ||
                        (tail.startsWith("seg") && tail.length > 3 && tail.drop(3).all { it.isDigit() })
                }
                false
            }?.forEach { it.delete() }
        }
    }

    /**
     * 4 段并发把 [url] 拉进更新目录，成功回答 [UpdateDownload.Done]，任何一步不对就回答
     * null（调用方退回单流）。**不抛异常、不重试**——这条路是加速器，不是唯一路径。
     *
     * 前置条件只有两条：服务端认 `Range`（探测请求要回 206 并给出总长），以及文件不小于
     * [SEGMENT_MIN_BYTES]。剩下的按顺序做：每段写自己的 `.seg<i>`，全部到齐后按序拼成
     * `.part`，验一眼是完整 APK 再落到正式文件名——绝不把半个包交给 `pm install`。
     *
     * 断点续传：段文件按 [partSuffix] 区分下载源，失败或被杀进程后留在盘上；下一次同一个源
     * 再进来，每个段从自己已经有的字节（`Range: bytes=<start+have>-`）接着要。
     */
    private suspend fun downloadSegmented(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        partSuffix: String = "",
    ): UpdateDownload? = withContext(Dispatchers.IO) {
        val directory = recommendedApkDirectory(fileName)
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) return@withContext null
        val target = File(directory, fileName)
        // 与单流那条路一致：磁盘上已经有一份完整的同名包，就不重下。
        if (target.isFile) {
            if (isCompleteApk(target) && verifyOrRecordHash(target)) {
                val length = target.length()
                onProgress(length, length)
                return@withContext UpdateDownload.Done(target.absolutePath, length)
            }
            target.delete()
            sidecarOf(target).delete()
        }
        val stem = if (partSuffix.isEmpty()) fileName else "$fileName.$partSuffix"
        val partial = File(directory, "$stem.part")
        val client = newDownloadClient()
        val parts = (0 until SEGMENT_COUNT).map { File(directory, "$stem.seg$it") }
        try {
            // 探测：一条 1 字节的 Range 请求既问总长，也问"你认不认 Range"。
            val total = client.prepareGet(url) {
                header(HttpHeaders.UserAgent, "Canta-Android")
                header(HttpHeaders.AcceptEncoding, "identity")
                header(HttpHeaders.Range, "bytes=0-0")
            }.execute { response ->
                if (response.status.value != HTTP_PARTIAL_CONTENT) return@execute null
                val lengthHeader = response.headers[HttpHeaders.ContentLength]
                val contentLength = lengthHeader?.trim()?.takeIf { value ->
                    value.isNotEmpty() && value.all { it in '0'..'9' }
                }?.toLongOrNull()
                val range = HttpContentRange.parse(response.headers[HttpHeaders.ContentRange])
                if (range == null || (lengthHeader != null && contentLength == null) ||
                    !range.matchesRequest(
                        requestedStart = 0L,
                        contentLength = contentLength,
                        expectedEndInclusive = 0L,
                    )
                ) {
                    partial.delete()
                    parts.forEach { it.delete() }
                    throw DownloadFailure(UpdateDownloadFailure.NETWORK, "分段探测返回了无效的 Content-Range")
                }
                range.total
            } ?: return@withContext null
            if (total < SEGMENT_MIN_BYTES) return@withContext null

            val chunk = (total - 1L) / SEGMENT_COUNT + 1L
            // 断点续传：每个段文件已经有多少字节，就从该段偏移的下一字节继续要；
            // 超过本段长度的旧内容（文件变了）作废重下。
            val offsets = LongArray(SEGMENT_COUNT) { index ->
                val start = index.toLong() * chunk
                val expected = minOf(chunk, total - start)
                val have = parts[index].takeIf { it.isFile }?.length() ?: 0L
                if (have > expected) {
                    parts[index].delete()
                    0L
                } else {
                    have.coerceAtMost(expected)
                }
            }
            val received = AtomicLong(offsets.sum())
            var reported = -1L
            var lastReportAt = 0L
            // 四个协程会同时回调；大 APK 不到下一个百分点也要定期报告字节数，避免误判停滞。
            val reporter = Any()
            fun report() = synchronized(reporter) {
                val have = minOf(received.get(), total - 1L)
                val step = (have * 100) / total
                val now = android.os.SystemClock.elapsedRealtime()
                if (step != reported || now - lastReportAt >= 250L) {
                    reported = step
                    lastReportAt = now
                    onProgress(have, total)
                }
            }
            onProgress(minOf(received.get(), total - 1L), total)
            coroutineScope {
                (0 until SEGMENT_COUNT).map { index ->
                    async(Dispatchers.IO) {
                        val start = index.toLong() * chunk
                        val expected = minOf(chunk, total - start)
                        val end = start + expected - 1L
                        val have = offsets[index]
                        if (have >= expected) return@async
                        val from = start + have
                        var discardPart = false
                        try {
                            client.prepareGet(url) {
                                header(HttpHeaders.UserAgent, "Canta-Android")
                                header(HttpHeaders.AcceptEncoding, "identity")
                                header(HttpHeaders.Range, "bytes=$from-$end")
                            }.execute { response ->
                                val lengthHeader = response.headers[HttpHeaders.ContentLength]
                                val contentLength = lengthHeader?.trim()?.takeIf { value ->
                                    value.isNotEmpty() && value.all { it in '0'..'9' }
                                }?.toLongOrNull()
                                val range = HttpContentRange.parse(response.headers[HttpHeaders.ContentRange])
                                if (response.status.value != HTTP_PARTIAL_CONTENT ||
                                    range == null ||
                                    (lengthHeader != null && contentLength == null) ||
                                    !range.matchesRequest(
                                        requestedStart = from,
                                        contentLength = contentLength,
                                        expectedEndInclusive = end,
                                        expectedTotal = total,
                                    )
                                ) {
                                    discardPart = true
                                    throw DownloadFailure(
                                        UpdateDownloadFailure.NETWORK,
                                        "第 $index 段没有得到 $from-$end/$total 的有效 206（${response.status.value}）",
                                    )
                                }
                                val body = response.bodyAsChannel()
                                val buffer = ByteArray(DOWNLOAD_CHUNK_BYTES)
                                var responseBytes = 0L
                                FileOutputStream(parts[index], true).use { out ->
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val read = body.readAvailable(buffer, 0, buffer.size)
                                        if (read == -1) break
                                        if (read == 0) continue
                                        if (read.toLong() > range.length - responseBytes) {
                                            discardPart = true
                                            throw DownloadFailure(
                                                UpdateDownloadFailure.NETWORK,
                                                "第 $index 段响应体超出了 Content-Range",
                                            )
                                        }
                                        out.write(buffer, 0, read)
                                        responseBytes += read
                                        received.addAndGet(read.toLong())
                                        report()
                                    }
                                    out.flush()
                                }
                                if (responseBytes != range.length) {
                                    throw DownloadFailure(
                                        UpdateDownloadFailure.NETWORK,
                                        "第 $index 段提前结束（$responseBytes/${range.length} 字节）",
                                    )
                                }
                            }
                        } finally {
                            if (discardPart) parts[index].delete()
                        }
                    }
                }.awaitAll()
            }
            // 每段都要正好到齐才拼：少了的段留在盘上，下一次进来继续续传。
            val allSegmentsComplete = parts.indices.all { index ->
                val start = index.toLong() * chunk
                parts[index].isFile && parts[index].length() == minOf(chunk, total - start)
            }
            if (!allSegmentsComplete) return@withContext null
            // 段齐了：按序拼成一个 .part，交给下面那套"验完整 → 改名 → 记 hash"。
            partial.delete()
            FileOutputStream(partial).use { out ->
                for (part in parts) {
                    part.inputStream().use { input -> input.copyTo(out, DOWNLOAD_CHUNK_BYTES) }
                }
            }
            parts.forEach { it.delete() }
            if (partial.length() != total || !isCompleteApk(partial)) {
                partial.delete()
                return@withContext null
            }
            val landed = settle(partial, uniqueUpdateFile(directory, fileName))
            deleteStaleUpdateApks(directory, landed)
            deleteSegmentFiles(directory, fileName)
            recordHash(landed)
            val length = landed.length()
            onProgress(length, length)
            UpdateDownload.Done(landed.absolutePath, length)
        } catch (e: CancellationException) {
            // 已经下好的段留在盘上，下一次进来接着续（与单流 .part 同一条约定）。
            throw e
        } catch (e: Exception) {
            LogUtils.w(LogUtils.UPDATE_TAG, "分段下载中途失败，保留已下好的段、退回单流：$url → $e")
            null
        } finally {
            client.close()
        }
    }

    /** The body of [downloadUpdate]; only ever runs while [updateDownload] is held. */
    private suspend fun downloadUpdateLocked(
        url: String,
        fileName: String,
        onProgress: (received: Long, total: Long) -> Unit,
        partSuffix: String = "",
        cacheKey: String = "",
        heartbeat: Boolean = false,
        directory: File = context.getExternalFilesDir("updates") ?: context.filesDir,
    ): UpdateDownload = withContext(Dispatchers.IO) {
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            LogUtils.e(LogUtils.UPDATE_TAG, "建不了更新目录 ${directory.absolutePath}")
            return@withContext UpdateDownload.Failed(UpdateDownloadFailure.STORAGE)
        }
        // The first caller may already have fetched this release while the second one waited for
        // the lock: the bytes are on disk, so there is nothing to download. A stable and a
        // development build share one file name, so the cache key must match as well.
        val cacheIdentity = if (fileName == UPDATE_APK_FILE) cacheKey.ifBlank { url } else null
        val existing = File(directory, fileName)
        if (existing.isFile) {
            if (isCompleteApk(existing) && verifyOrRecordHash(existing) &&
                (cacheIdentity == null || updateIdentityMatches(existing, cacheIdentity))) {
                deleteStaleUpdateApks(directory, existing)
                val length = existing.length()
                onProgress(length, length)
                return@withContext UpdateDownload.Done(existing.absolutePath, length)
            }
            // A half-written, corrupted or swapped leftover would win the name in `uniqueUpdateFile`
            // and be installed by mistake; the partial below is the one that gets resumed.
            existing.delete()
            sidecarOf(existing).delete()
            updateUrlMarker(existing).delete()
        }
        // One release, one partial file: a download that gave up is picked up by the next attempt —
        // in this process or after a restart — instead of starting the APK over from byte zero.
        // 同一份文件不同下载源用不同的临时名：换源时不接着上一个源留下的半截续传。
        val stem = if (partSuffix.isEmpty()) fileName else "$fileName.$partSuffix"
        val partial = File(directory, "$stem.part")
        LogUtils.i(LogUtils.UPDATE_TAG, "开始下载 $url → $fileName（已有 ${partial.length()} 字节）")
        val client = newDownloadClient()
        var failure = UpdateDownloadFailure.UNKNOWN
        // What the partial held before the last attempt: a file that ends without being an APK is
        // kept as long as it is still growing (the next range request adds to it), and dropped once
        // an attempt adds nothing, because resuming a file that never grows is a loop.
        var previousLength = partial.length()
        try {
            for (attempt in 1..DOWNLOAD_ATTEMPTS) {
                coroutineContext.ensureActive()
                try {
                    val written = transferOnce(client, url, partial, onProgress, heartbeat)
                    coroutineContext.ensureActive()
                    if (!isCompleteApk(partial)) {
                        // A resumed file can be a good prefix with a bad tail: a proxy that
                        // appended its own error page, a range answered from another revision.
                        // Nothing that is not an APK may reach `pm install`.
                        val length = partial.length()
                        LogUtils.w(LogUtils.UPDATE_TAG, "第 $attempt 次下载拿到的不是 APK（${length} 字节）：$url")
                        if (length <= previousLength) partial.delete()
                        previousLength = length
                        failure = UpdateDownloadFailure.NETWORK
                    } else if (written > 0L) {
                        val target = File(directory, fileName)
                        target.delete()
                        sidecarOf(target).delete()
                        updateUrlMarker(target).delete()
                        val landed = settle(partial, target)
                        // Partials of older releases are not this download's leftovers to keep: a
                        // failed 4.1 download is dead weight once 4.2 is on disk. Only touch
                        // partials belonging to this file name, never another active download.
                        val partPrefix = "$fileName."
                        directory.listFiles { file ->
                            file.isFile && file.name != landed.name &&
                                (file.name == "$fileName.part" ||
                                    (file.name.startsWith(partPrefix) && file.name.endsWith(".part")))
                        }?.forEach { it.delete() }
                        deleteSegmentFiles(directory, fileName)
                        // So are the whole APKs of releases that were downloaded but never
                        // installed: without this, every release the reader skipped leaves a
                        // ~30 MB corpse behind and the folder grows one file per version.
                        deleteStaleUpdateApks(directory, landed)
                        recordHash(landed)
                        cacheIdentity?.let { markUpdateIdentity(landed, it) }
                        onProgress(written, written)
                        LogUtils.i(LogUtils.UPDATE_TAG, "下载完成：$written 字节 → ${landed.absolutePath}")
                        return@withContext UpdateDownload.Done(landed.absolutePath, written)
                    } else {
                        LogUtils.e(LogUtils.UPDATE_TAG, "下到空文件：$url")
                        partial.delete()
                        failure = UpdateDownloadFailure.NETWORK
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = classifyDownloadFailure(e)
                    LogUtils.w(LogUtils.UPDATE_TAG, "下载第 $attempt/${DOWNLOAD_ATTEMPTS} 次失败（$failure）：$url → $e")
                    // A full disk or a build without a downloader will not get better by waiting,
                    // and neither will a release GitHub says does not exist.
                    val permanent = failure == UpdateDownloadFailure.STORAGE ||
                        failure == UpdateDownloadFailure.UNSUPPORTED ||
                        (e as? DownloadFailure)?.retryable == false
                    if (permanent) {
                        // A full disk is the one permanent failure whose bytes are worth keeping:
                        // free some space and the next attempt continues where this one stopped.
                        if (failure != UpdateDownloadFailure.STORAGE) partial.delete()
                        return@withContext UpdateDownload.Failed(failure)
                    }
                    if (attempt < DOWNLOAD_ATTEMPTS) delay(retryDelayMillis(attempt))
                }
            }
            UpdateDownload.Failed(failure)
        } finally {
            client.close()
        }
    }

    /** One HTTP client per download: the timeouts below belong to the transfer, not to the check. */
    private fun newDownloadClient(): HttpClient = HttpClient(OkHttp) {
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
            socketTimeoutMillis = STALL_TIMEOUT_MILLIS
            // A ceiling for one segment, so a node that keeps the socket alive but never finishes
            // cannot hold the update screen open indefinitely.
            requestTimeoutMillis = DOWNLOAD_TIMEOUT_MILLIS
        }
    }

    /**
     * One transfer of [url] into [partial], continuing from whatever the file already holds.
     *
     * A server that answers 206 gets its bytes appended. A server that ignores the range (200) is
     * honoured by truncating and starting over — gluing a second copy onto the first would produce
     * a file twice as long that installs nowhere. 416 means the partial is already at or past the
     * announced length, so it is dropped and the next attempt starts clean.
     */
    private suspend fun transferOnce(
        client: HttpClient,
        url: String,
        partial: File,
        onProgress: (received: Long, total: Long) -> Unit,
        heartbeat: Boolean,
    ): Long {
        val have = if (partial.isFile) partial.length() else 0L
        return client.prepareGet(url) {
            header(HttpHeaders.UserAgent, "Canta-Android")
            header(HttpHeaders.AcceptEncoding, "identity")
            if (have > 0) header(HttpHeaders.Range, "bytes=$have-")
        }.execute { response ->
            val status = response.status
            // Compared by number, never by `HttpStatusCode` equality: over HTTP/2 the status line
            // carries no reason phrase, so the constant and the engine's value differ (the second
            // is `HttpStatusCode(206, "")`) and an equality test would never match — the resume
            // would silently be a full download again, and 416 would fall through as permanent.
            if (status.value == HTTP_RANGE_NOT_SATISFIABLE) {
                partial.delete()
                throw DownloadFailure(UpdateDownloadFailure.NETWORK, "GitHub answered 416 for bytes=$have-")
            }
            if (status.value !in 200..299) {
                throw DownloadFailure(
                    failure = UpdateDownloadFailure.NETWORK,
                    message = "GitHub answered ${status.value}",
                    // 408 and 429 are the two 4xx answers that mean "come back later"; 403 and 404
                    // will answer the same forever.
                    retryable = status.value !in 400..499 ||
                        status.value == 408 || status.value == 429,
                )
            }
            var discardPartial = false
            try {
                val lengthHeader = response.headers[HttpHeaders.ContentLength]
                val announced = lengthHeader?.trim()?.takeIf { value ->
                    value.isNotEmpty() && value.all { it in '0'..'9' }
                }?.toLongOrNull()
                if (lengthHeader != null && announced == null) {
                    discardPartial = true
                    throw DownloadFailure(UpdateDownloadFailure.NETWORK, "下载响应的 Content-Length 无效")
                }
                val range = if (status.value == HTTP_PARTIAL_CONTENT) {
                    HttpContentRange.parse(response.headers[HttpHeaders.ContentRange])
                } else {
                    null
                }
                if (status.value == HTTP_PARTIAL_CONTENT &&
                    range?.matchesRequest(requestedStart = have, contentLength = announced) != true
                ) {
                    discardPartial = true
                    throw DownloadFailure(UpdateDownloadFailure.NETWORK, "下载响应的 Content-Range 与请求不匹配")
                }
                val resumed = have > 0L && range != null
                val expectedBodyBytes = range?.length ?: announced
                val total = range?.total ?: announced ?: -1L
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(DOWNLOAD_CHUNK_BYTES)
                var received = if (resumed) have else 0L
                var responseBytes = 0L
                var reported = -1L
                var lastReportAt = 0L
                FileOutputStream(partial, resumed).use { out ->
                    // Keep completion for the caller after EOF, exact lengths and APK validation.
                    onProgress(if (total > 0L) minOf(received, total - 1L) else received, total)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read == -1) break
                        if (read == 0) continue
                        if (expectedBodyBytes != null && read.toLong() > expectedBodyBytes - responseBytes) {
                            discardPartial = true
                            throw DownloadFailure(UpdateDownloadFailure.NETWORK, "下载响应体超出了声明长度")
                        }
                        out.write(buffer, 0, read)
                        responseBytes += read
                        received += read
                        val progress = if (total > 0L) minOf(received, total - 1L) else received
                        // Report once per percent, with periodic byte updates for the download UI.
                        val step = if (total > 0L) (progress * 100L) / total else progress / DOWNLOAD_CHUNK_BYTES
                        val now = if (heartbeat) android.os.SystemClock.elapsedRealtime() else 0L
                        if (step != reported || (heartbeat && now - lastReportAt >= 250L)) {
                            reported = step
                            lastReportAt = now
                            onProgress(progress, total)
                        }
                    }
                    out.flush()
                }
                if (expectedBodyBytes != null && responseBytes != expectedBodyBytes) {
                    throw DownloadFailure(
                        UpdateDownloadFailure.NETWORK,
                        "下载响应提前结束（$responseBytes/$expectedBodyBytes 字节）",
                    )
                }
                if (total >= 0L && received != total) {
                    throw DownloadFailure(
                        UpdateDownloadFailure.NETWORK,
                        "下载尚未到达文件末尾（$received/$total 字节）",
                    )
                }
                received
            } finally {
                if (discardPartial) partial.delete()
            }
        }
    }

    /**
     * Whether [file] is a whole APK: a zip that still carries the manifest `pm install` reads.
     *
     * Only completeness is decided here. Whether the APK belongs to this app is checked once, at
     * install time — doing it here as well would turn a foreign build (a debug install fetching
     * the release APK) into six download retries instead of one sentence that says why.
     */
    private fun isCompleteApk(file: File): Boolean = runCatching {
        ZipFile(file).use { it.getEntry("AndroidManifest.xml") != null }
    }.getOrDefault(false)

    /** [name] inside [directory], suffixed when an older download of the same release is there. */
    private fun uniqueUpdateFile(directory: File, name: String): File {
        val direct = File(directory, name)
        if (!direct.exists()) return direct
        val extension = name.substringAfterLast('.', "")
        val base = if (extension.isEmpty()) name else name.removeSuffix(".$extension")
        val suffix = if (extension.isEmpty()) "" else ".$extension"
        for (index in 1..20) {
            val candidate = File(directory, "$base-$index$suffix")
            if (!candidate.exists()) return candidate
        }
        return File(directory, "$base-${System.currentTimeMillis()}$suffix")
    }

    /** Exponential back-off with a ceiling: waiting longer than that stops looking like a retry. */
    private fun retryDelayMillis(attempt: Int): Long =
        (RETRY_BASE_DELAY_MILLIS * (1L shl (attempt - 1))).coerceAtMost(RETRY_MAX_DELAY_MILLIS)

    /**
     * Moves the finished partial onto [target] and answers the file the installer should read.
     *
     * A rename can fail while the source is still held open, so the bytes are copied instead. What
     * is never handed over is the partial's own name: MediaStore shows it, and the installer's
     * fallbacks read it, and neither should ever see `…apk.part`.
     */
    private fun settle(partial: File, target: File): File =
        if (partial.renameTo(target)) {
            target
        } else {
            partial.copyTo(target, overwrite = true)
            partial.delete()
            target
        }

    /**
     * Deletes every whole APK in [directory] other than [keep], so the folder holds the one
     * release being installed now and nothing else: an APK the reader never installed (an
     * install that was refused, a release the poll superseded) would otherwise sit there
     * forever, one file per version.
     */
    private fun deleteStaleUpdateApks(directory: File, keep: File) {
        val keepHash = sidecarOf(keep).name
        val keepUrl = updateUrlMarker(keep).name
        directory.listFiles { file ->
            file.isFile && file != keep && file.name != keepHash && file.name != keepUrl &&
                (file.name.endsWith(".apk") ||
                    file.name.endsWith(HASH_SUFFIX) ||
                    file.name.endsWith(UPDATE_URL_SUFFIX))
        }?.forEach { file ->
            if (file.delete()) {
                LogUtils.i(LogUtils.UPDATE_TAG, "清掉旧的更新包 ${file.name}")
            }
        }
    }

    /** Sidecar recording which release an update APK belongs to. */
    private fun updateUrlMarker(file: File): File = File(file.parentFile, file.name + UPDATE_URL_SUFFIX)

    private fun markUpdateIdentity(file: File, identity: String) {
        runCatching { updateUrlMarker(file).writeText(identity) }
    }

    private fun updateIdentityMatches(file: File, identity: String): Boolean =
        runCatching { updateUrlMarker(file).readText().trim() == identity }.getOrDefault(false)

    /** 删掉 [fileName] 分段下载留下的 `.seg*` 临时文件（下载完成或收尾时调用）。 */
    private fun deleteSegmentFiles(directory: File, fileName: String) {
        directory.listFiles { file ->
            file.isFile && file.name.startsWith("$fileName.") &&
                file.name.substringAfterLast('.', "").let { tail ->
                    tail.length > 3 && tail.startsWith("seg") && tail.drop(3).all { it.isDigit() }
                }
        }?.forEach { it.delete() }
    }

    /** Where the SHA-256 of [file] is recorded next to it. */
    private fun sidecarOf(file: File): File = File(file.parentFile, file.name + HASH_SUFFIX)

    /** SHA-256 of [file], hex, or null when it cannot be read. */
    private fun hashOf(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }.getOrNull()

    /** Records [file]'s hash, so the next reuse can prove the bytes are the ones that arrived. */
    private fun recordHash(file: File) {
        val hash = hashOf(file) ?: return
        runCatching { sidecarOf(file).writeText(hash) }
            .onFailure { LogUtils.w(LogUtils.UPDATE_TAG, "记不下 ${file.name} 的校验值：$it") }
    }

    /**
     * Whether [file] still has the bytes that were recorded for it; a file without a record is
     * accepted and gets one, which is how downloads from before this check keep working.
     */
    private fun verifyOrRecordHash(file: File): Boolean {
        val record = sidecarOf(file)
        val actual = hashOf(file) ?: return false
        val recorded = runCatching { record.readText().trim() }.getOrNull()
        if (recorded.isNullOrBlank()) {
            runCatching { record.writeText(actual) }
            return true
        }
        if (recorded == actual) return true
        LogUtils.w(LogUtils.UPDATE_TAG, "校验值对不上，丢掉重下：${file.name}（记录 $recorded，实际 $actual）")
        runCatching { record.delete() }
        return false
    }

    /** A download that ended for a reason already known, carrying it out unchanged. */
    private class DownloadFailure(
        val failure: UpdateDownloadFailure,
        message: String,
        val retryable: Boolean = true,
    ) : Exception(message)

    /**
     * Sorts a thrown error into the reasons the page names. The same rule as the check: the
     * rendered exception is what means the same thing on every engine, so its text is matched
     * rather than its type.
     */
    private fun classifyDownloadFailure(e: Throwable): UpdateDownloadFailure {
        if (e is DownloadFailure) return e.failure
        val text = e.toString().lowercase()
        return when {
            "enospc" in text || "no space" in text || "space left" in text -> UpdateDownloadFailure.STORAGE
            "timeout" in text || "timed out" in text -> UpdateDownloadFailure.TIMEOUT
            "unresolvedaddress" in text || "unknownhost" in text || "connect" in text ||
                "ioexception" in text || "socket" in text || "ssl" in text ||
                "handshake" in text || "refused" in text || "offline" in text ||
                "network" in text || "http" in text -> UpdateDownloadFailure.NETWORK
            else -> UpdateDownloadFailure.UNKNOWN
        }
    }

    /**
     * Installs [path] over this app with `pm install -r -d` as Shizuku's identity: `-r` replaces
     * the installed copy and keeps its data, `-d` allows the older version code that a debug build
     * carries. Answers [InstallAttempt.Success], or why it did not work plus whether that reason is
     * about the runtime (`retryable`) rather than about this APK.
     *
     * Where the shell may read the file from is decided by scoped storage, not by us: on Q+ the
     * FUSE view hides another app's `Android/data` from the shell identity, and `pm install`
     * answers "Consider using a file under /data/local/tmp/" because it cannot open the APK. So
     * the same file is offered to `pm` through three homes, cheapest first — the first one that
     * installs wins, and every staging copy is cleaned up afterwards:
     *
     *  1. the downloaded file itself: works before Q, and on ROMs that never closed the hole;
     *  2. a copy in the public `Download/Canta/` folder through MediaStore, which the shell reads
     *     like any other shared-storage file;
     *  3. the bytes pushed into `/data/local/tmp/` in base64 chunks — the one place `pm` itself
     *     recommends, readable wherever Shizuku can run.
     */
    override suspend fun installUpdate(
        path: String,
        onStage: (InstallStage, Int) -> Unit,
    ): InstallAttempt =
        updateInstall.withLock {
            // The bound is this attempt, not this process: `now - elapsedRealtime` names the boot,
            // and any update since the phone started would be read as "this one landed".
            val startedAt = System.currentTimeMillis()
            recordPendingUpdateInstall("Shizuku·临时目录", startedAt)
            LogUtils.i(LogUtils.UPDATE_TAG, "开始自动安装：$path")
            onStage(InstallStage.PREPARING, INSTALL_PROGRESS_UNKNOWN)
            val attempt = installUpdateLocked(path, onStage)
            // `pm install` replaces the package under this very process, and Android kills the
            // app as part of doing so: the shell call can come back with an error even though the
            // APK did land. Asking the package manager whether this app was updated after
            // [startedAt] tells "it really failed" from "it succeeded and the shell was cut
            // short" — without it the system installer is opened over an update that is already
            // in place, which is read as "又弹安装，还没装上".
            val result = if (!attempt.succeeded && wasReplacedSince(startedAt)) {
                LogUtils.i(LogUtils.UPDATE_TAG, "pm 说失败，但包已经被替换了（说明装上了）：${attempt.failure}")
                // 这种情况屏幕上一定有"××装不上"的 toast（可能三四条），但包其实已经换掉了。
                // 不补这一句，用户会以为安装失败了：必须明说"已经装上了"。
                withContext(Dispatchers.Main) { showMessage("其实已经装上了（pm 被切断，包已替换）") }
                InstallAttempt.Success
            } else {
                attempt
            }
            // 进程仍存活，结果由 UpdateCenter 正常写入；只有系统在覆盖安装时杀掉进程，
            // 才留下 pending 文件交给下次启动核对。
            clearPendingUpdateInstall()
            result
        }

    /**
     * 装一个第三方的 APK（社区推荐页直装开源应用），走与 [installUpdate] 完全相同的四条通道。
     *
     * 与自更新只有两处不同，都在这里说清：
     *
     *  1. `allowForeign = true`：不校验包名 —— 第三方应用的包名当然不是本应用，那段校验本来防的
     *     是"debug 版把自己装成第二个应用"，对别人的包没有意义；
     *  2. 不做 [wasReplacedSince] 那段补充判断：它查的是**本应用**的 `lastUpdateTime`，第三方装
     *     上与否跟这个值毫无关系，套上去会把"没装上"报成"装上了"。
     *
     * 成功之后本地这份包就没用了：删掉 [path] 与下载器留下的 `path.part`；失败保留，用户点重试
     * 不必重新下载。删除失败只记日志，不改变返回值。
     */
    override suspend fun installApk(
        path: String,
        onStage: (InstallStage, Int) -> Unit,
    ): InstallAttempt =
        // 与自更新同一把锁：`pm install` 一次只能有一个，两条路同时跑会抢同一个 /data/local/tmp 暂存名。
        updateInstall.withLock {
            LogUtils.i(LogUtils.UPDATE_TAG, "开始安装第三方 APK：$path")
            onStage(InstallStage.PREPARING, INSTALL_PROGRESS_UNKNOWN)
            val attempt = installUpdateLocked(path, onStage, allowForeign = true)
            if (attempt.succeeded) {
                removeInstalledApk(path)
            } else if (attempt.handedOff) {
                // 交给本机安装器了：包不能删，那边要读它；也不写"没装上"，因为还不知道结果。
                LogUtils.i(LogUtils.UPDATE_TAG, "已交给本机安装器，包留在更新目录：$path")
            } else {
                LogUtils.w(LogUtils.UPDATE_TAG, "第三方 APK 没装上，包留着可重试：${attempt.failure}")
            }
            attempt
        }

    /**
     * 装好之后删掉本地那份包和它的 `.part` 残留。
     *
     * [installUpdateLocked] 在每条成功通道上已经删过包本身一次，所以这里通常只剩 `.part`（下载
     * 中断留下的那份）。先 `exists()` 再删，是为了不把"本来就没了"记成删除失败；真删不掉只写一句
     * 日志 —— 装上了就是装上了，不该因为留了一个几十 MB 的死包把结果改报成失败。
     */
    private fun removeInstalledApk(path: String) {
        for (leftover in listOf(File(path), File("$path.part"))) {
            if (!leftover.exists()) continue
            if (!leftover.delete()) {
                LogUtils.w(LogUtils.UPDATE_TAG, "装上了但删不掉安装包：${leftover.absolutePath}")
            }
        }
    }

    // ---- 社区推荐详情页：按本机 ABI 选包、看本机装没装、记住上次装的是哪个 tag ----

    /**
     * 这台手机支持的 ABI，最优先的在前。
     *
     * `Build.SUPPORTED_ABIS` 自己的顺序就是"该先挑哪个"的顺序（64 位在前），所以直接透传、
     * 不排序也不去重：调用方拿它去资产名里找 `arm64-v8a` / `armeabi-v7a` 这些字样。
     */
    override fun supportedAbis(): List<String> =
        runCatching { Build.SUPPORTED_ABIS.toList() }.getOrDefault(emptyList())

    /**
     * 读磁盘上这个 APK 自己写的包名与版本。
     *
     * **只在装之前有用**：[installApk] 装成功之后会把本地那份包删掉，装完再读只会得到 null。
     * 不是 APK、文件不在、ROM 的包解析器闹脾气，一律回答 null —— 这是一个"用来决定显示什么"的
     * 探测，不值得让详情页崩掉。
     */
    override fun apkFileInfo(path: String): ApkFileInfo? = runCatching {
        context.packageManager.getPackageArchiveInfo(path, 0)?.let { archive ->
            ApkFileInfo(
                packageName = archive.packageName,
                versionName = archive.versionName.orEmpty(),
                versionCode = versionCodeOf(archive),
            )
        }
    }.getOrNull()

    /**
     * 推荐缓存目录里已经下完、还留着的 [fileName]；没有就回答 null。
     *
     * 每份推荐包使用 `updates/recommended/<fileName>/<fileName>`，与 [downloadApk] 落盘目录一致。
     * 兼容旧更新根目录中调用方明确指定的同名完整包，迁入推荐目录后再返回，防止自更新清理
     * 安装中的推荐缓存。迁移失败时交由下载器重新取得安装包。
     *
     * 判据是 [isCompleteApk] 而不是 `exists()`：下载器失败时会留着半截包，`pm install` 读不了它，
     * 界面却会照着 `exists()` 画出一个骗人的「安装（已下载）」。
     *
     * 完整性由 [isCompleteApk] 判断，旧缓存旁的校验文件随包一起迁移。
     *
     * [fileName] 为空或带路径分隔符时直接回答 null：拼出目录外的路径没有意义。
     */
    override fun cachedApkPath(fileName: String): String? = runCatching {
        if (fileName.isBlank()) return@runCatching null
        if (fileName.contains('/') || fileName.contains('\\')) return@runCatching null
        val directory = recommendedApkDirectory(fileName)
        val candidate = File(directory, fileName)
        if (candidate.isFile && isCompleteApk(candidate)) return@runCatching candidate.absolutePath
        val legacyDirectory = context.getExternalFilesDir("updates") ?: context.filesDir
        val legacy = File(legacyDirectory, fileName)
        if (!legacy.isFile || !isCompleteApk(legacy)) return@runCatching null
        if (!directory.isDirectory && !directory.mkdirs()) return@runCatching null
        if (!legacy.renameTo(candidate)) return@runCatching null
        sidecarOf(candidate).delete()
        sidecarOf(legacy).renameTo(sidecarOf(candidate))
        updateUrlMarker(candidate).delete()
        updateUrlMarker(legacy).renameTo(updateUrlMarker(candidate))
        candidate.absolutePath
    }.getOrNull()

    /**
     * 这台手机上装着的这个包；没装回答 null（`NameNotFoundException` 就在 runCatching 里）。
     *
     * 用来显示"装没装、装的哪个版本、要不要更新"：推荐详情页拿它的版本号与 release 里的比。
     */
    override fun installedApp(packageName: String): InstalledApp? = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)?.let { info ->
            InstalledApp(
                packageName = info.packageName,
                versionName = info.versionName.orEmpty(),
                versionCode = versionCodeOf(info),
            )
        }
    }.getOrNull()

    override suspend fun loadResearchApps(): List<ResearchApp>? = withContext(Dispatchers.IO) {
        // Always use the calling Android profile, even when the package manager UI targets another user.
        val pm = context.packageManager
        try {
            if (!context.canReadInstalledApps()) return@withContext null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                context.checkSelfPermission(Manifest.permission.QUERY_ALL_PACKAGES) != PackageManager.PERMISSION_GRANTED
            ) return@withContext null

            val installed = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
            if (installed.size < MIN_PLAUSIBLE_PACKAGES) return@withContext null
            installed.asSequence()
                .filter { it.isInstalledForUser && !it.isSystem && !it.hasSystemUpdate }
                .distinctBy { it.packageName }
                .map { app ->
                    this@withContext.ensureActive()
                    val label = try {
                        app.loadLabel(pm).toString().replace('\u0000', ' ').trim()
                    } catch (_: RuntimeException) {
                        app.packageName
                    }
                    val name = label.take(512).dropLastWhile { it.isHighSurrogate() }.ifBlank { app.packageName }
                    ResearchApp(app.packageName, name)
                }
                .sortedWith(compareBy(ResearchApp::name, ResearchApp::packageName))
                .toList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * 打开刚刚从推荐详情页装好的那个第三方应用的主界面。
     *
     * 与 [openApp] 同一套判断（都是 `getLaunchIntentForPackage` 是否回答 null），但用途不同：
     * [openApp] 是"去特权管理器里授权"，这是详情页装完之后的「打开」按钮，所以要多记一句日志——
     * 装上了却打不开时（ROM 把这个包禁用、入口只留给别的应用），日志里得说得清是哪种。
     *
     * 用 `getLaunchIntentForPackage` 而不是自己拼 `MAIN` + `LAUNCHER` 的隐式 intent：后者在没有
     * 唯一入口时会弹选择器（用户看到的是一排图标），而这里要的是一个确定的"打开 / 打不开"。
     * `FLAG_ACTIVITY_NEW_TASK` 必须有：调用点可能不在 Activity 上。
     *
     * 抛出来的一切（`ActivityNotFoundException`、包被禁用、权限拒绝）都收成 false，不往上抛：
     * 这是按钮的可用性判断，不该让详情页崩掉。
     */
    override fun launchApp(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent == null) {
                // 没装、纯后台服务、或者入口只以 Activity 别名的形式给别人用，都是这一支。
                LogUtils.w(RECOMMEND_TAG, "打不开 $packageName：没有可启动的入口")
                return@runCatching false
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.onFailure { LogUtils.w(RECOMMEND_TAG, "打不开 $packageName：${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 取 `versionCode`，顺带处理 `longVersionCode` 的 API 差异。
     *
     * `PackageInfo.longVersionCode` 是 API 28（Android 9，`Build.VERSION_CODES.P`）才有的：
     * 无脑调它在 8.1 及以下会 `NoSuchMethodError`，所以按 SDK_INT 分支；老系统上那个被弃用的
     * `versionCode` 是 int，窄但真实（老 APK 的版本号本来就装不进 int 之外），用 `toLong()` 抬上来。
     * 分支写在方法里而不是内联，是因为 `@Suppress("DEPRECATION")` 只能罩住一个声明。
     */
    private fun versionCodeOf(info: PackageInfo): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return info.longVersionCode
        @Suppress("DEPRECATION")
        val legacy = info.versionCode
        return legacy.toLong()
    }

    /**
     * 推荐页安装记录落在 app 私有目录里的一个 JSON 文件，**不进 CantaSettings**。
     *
     * 理由是成本：`CantaSettings` 那套是 Proto DataStore，加字段要动 schema 与迁移，为一个"上次
     * 装的是哪个 tag"的缓存不值当；这个文件删了也只是让详情页少一句提示，不影响任何功能。
     */
    private val recommendInstallsFile: File by lazy { File(context.filesDir, "recommend-installs.json") }

    /**
     * 进程内的那份记录，[rememberedApkInstall] 与 [rememberApkInstall] 都读它。
     *
     * `LinkedHashMap` 保插入顺序，第 200 条之后丢最旧的靠的就是它。第一次用到才读磁盘，
     * 写完立刻同步这份内存副本 —— 详情页每次组合都读一遍磁盘是没必要的开销。
     */
    private val recommendInstalls = LinkedHashMap<String, RememberedApk>()

    /** [recommendInstalls] 是否已经从磁盘读过一次。 */
    private var recommendInstallsLoaded = false

    /**
     * 读写 [recommendInstalls] 的锁。
     *
     * 组合线程会读、安装完的回调会写，两边都可能不在主线程上，直接动同一个 LinkedHashMap
     * 会撞出 `ConcurrentModificationException`。
     */
    private val recommendInstallsLock = Any()

    /** 这个项目上次从推荐页装的那一份；没记录（或记录读不出来）回答 null。 */
    override fun rememberedApkInstall(projectUrl: String): RememberedApk? =
        synchronized(recommendInstallsLock) {
            loadRecommendInstallsLocked()[recommendInstallKey(projectUrl)]
        }

    /** 记下这次推荐页安装；写失败只记日志，不把详情页拖崩。 */
    override fun rememberApkInstall(projectUrl: String, info: RememberedApk) {
        synchronized(recommendInstallsLock) {
            val entries = loadRecommendInstallsLocked()
            val key = recommendInstallKey(projectUrl)
            // 先删再放：同一个项目又装了一次时，这一条要挪到"最新"，否则它可能因为位置最旧
            // 在下一次裁剪里被自己刚写的值删掉。
            entries.remove(key)
            entries[key] = info
            trimRecommendInstallsLocked(entries)
            writeRecommendInstallsLocked(entries)
        }
    }

    /**
     * 记录用的键：小写 + 去掉尾部斜杠。
     *
     * 同一个仓库会被写成 `https://github.com/a/b` 和 `https://github.com/a/b/` 两种，GitHub 的
     * 仓库名大小写也不敏感，所以这里先归一化，免得同一次安装记成两条。
     */
    private fun recommendInstallKey(projectUrl: String): String =
        projectUrl.trim().trimEnd('/').lowercase()

    /** 读一次磁盘，之后直接回答内存里那份；文件不在、坏掉、读不动都当成"没有记录"。 */
    private fun loadRecommendInstallsLocked(): LinkedHashMap<String, RememberedApk> {
        if (recommendInstallsLoaded) return recommendInstalls
        recommendInstallsLoaded = true

        val file = recommendInstallsFile
        if (!file.isFile) return recommendInstalls

        val parsed = runCatching { readRecommendInstallsFromDisk(file) }
            .onFailure { LogUtils.w(RECOMMEND_TAG, "读不了推荐页安装记录：$it") }
            .getOrDefault(emptyMap())
        recommendInstalls.putAll(parsed)

        trimRecommendInstallsLocked(recommendInstalls)
        return recommendInstalls
    }

    /**
     * 把文件里的 JSON 解析成一个按文件顺序排列的记录表。
     *
     * 单独一个函数（而不是内联在 `runCatching {}` 里）是为了能用普通的 `continue` 跳过坏条目：
     * 内联 lambda 里的 `continue` 只在很新的 Kotlin 上才允许，没必要为这点小事踩版本差异。
     */
    private fun readRecommendInstallsFromDisk(file: File): Map<String, RememberedApk> {
        val parsed = LinkedHashMap<String, RememberedApk>()
        val root = JSONObject(file.readText())
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = root.optJSONObject(key) ?: continue
            // 没有 `p` 的条目等于没写包名，留着也没法判断"装没装"，直接跳过。
            val packageName = item.optString("p")
            if (packageName.isEmpty()) continue
            parsed[key] = RememberedApk(
                packageName = packageName,
                versionName = item.optString("v"),
                tag = item.optString("t"),
            )
        }
        return parsed
    }

    /** 超过 [REMEMBERED_INSTALL_LIMIT] 条就丢最旧的（`LinkedHashMap` 的迭代顺序 = 插入顺序）。 */
    private fun trimRecommendInstallsLocked(entries: LinkedHashMap<String, RememberedApk>) {
        while (entries.size > REMEMBERED_INSTALL_LIMIT) {
            val oldest = entries.keys.firstOrNull() ?: return
            entries.remove(oldest)
        }
    }

    /**
     * 把整份记录写回磁盘：先写 `.tmp` 再改名，写到一半被杀掉也不会留下一个半截的 JSON。
     *
     * 写失败只 `LogUtils.w` 一行：这一次"没记住"最多让详情页少一句提示，绝不能因此让安装流程崩掉。
     */
    private fun writeRecommendInstallsLocked(entries: Map<String, RememberedApk>) {
        runCatching {
            val root = JSONObject()
            for ((key, value) in entries) {
                root.put(
                    key,
                    JSONObject()
                        .put("p", value.packageName)
                        .put("v", value.versionName)
                        .put("t", value.tag),
                )
            }
            val text = root.toString()
            val temp = File(recommendInstallsFile.absolutePath + ".tmp")
            temp.writeText(text)
            if (!temp.renameTo(recommendInstallsFile)) {
                // 有些文件系统不让 rename 覆盖已存在的文件；退一步直接写目标文件。
                recommendInstallsFile.writeText(text)
                temp.delete()
            }
        }.onFailure { LogUtils.w(RECOMMEND_TAG, "记不住这次推荐页安装：$it") }
    }

    /**
     * Whether this package was updated at or after [since], epoch milliseconds.
     *
     * A two-second margin: `lastUpdateTime` comes from the package manager's own clock and can be
     * truncated to the second, and a success read as a failure would reopen the system installer
     * over an update that is already in place.
     */
    private fun wasReplacedSince(since: Long): Boolean = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime >= since - 2_000L
    }.getOrDefault(false)

    /**
     * The body of [installUpdate] and [installApk]; only ever runs while [updateInstall] is held.
     *
     * [allowForeign] = true 意思是「这个包是别人的应用」：跳过「包名必须是本应用」那一段，并且不给
     * `pm install` 传 `-d`（理由见 [pmInstallArgs]）。其余每一步 —— 四条通道、逐通道报告、判断
     * "运行时没就绪"还是"这个包装不上"、装上后删本地那份包 —— 两种安装完全一样，所以自更新那条路
     * 的行为一个字都不变。
     */
    private suspend fun installUpdateLocked(
        path: String,
        onStage: (InstallStage, Int) -> Unit,
        allowForeign: Boolean = false,
    ): InstallAttempt = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) {
            return@withContext InstallAttempt(failure = "安装包不见了", apkMissing = true)
        }

        // A debug install downloads the same release APK, and `pm install` would happily put that
        // second copy next to this one under its own package name — a second Canta, not an update.
        // Refused with a sentence that says exactly that.
        //
        // 第三方安装跳过这一段：社区推荐页装的本来就是别人的应用，包名必然不等于本应用，照自更新的
        // 规则判断只会得到一句「它不会覆盖安装」。连读到包名那一步也一起跳过，省一次解包。
        if (!allowForeign) {
            val archiveName = runCatching {
                context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
            }.getOrNull()
            if (archiveName != null && archiveName != context.packageName) {
                return@withContext InstallAttempt.refused(
                    "这个安装包的包名是 $archiveName，当前应用是 ${context.packageName}，它不会覆盖安装",
                )
            }
        }

        // 装第三方（推荐页）的通道顺序：root → Shizuku 各通道 → 本机安装器（InstallerX）→ 系统安装器。
        // 自更新的顺序不变：Shizuku 各通道 → root → 系统安装器。每条失败各自留一行，"装不上" 不可
        // 操作，"Shizuku 读不到这个目录 / root 没授权" 可操作 —— 调用方把它们全部打出来。
        val attempts = linkedMapOf<String, String>()
        var userCancellation: InstallAttempt? = null

        /** 从 IO 线程弹一句 toast：`showMessage` 经 `tryEmit` 进 snackbar 队列，线程安全，直接调即可。 */
        fun toast(message: String) {
            showMessage(message)
        }

        /**
         * 「走哪条通道装上的」。
         *
         * 之前只有失败才弹 toast，成功那条一声不响：用户在屏幕上看到的是一串 "××装不上"，
         * 然后对话框突然没了 —— 读起来像"报了一堆错但不知道到底装没装"。第一条通道就成了不说话，
         * 反而是"下载目录被 avc denied 挡掉、最后走临时目录装上"这种情形最容易引起误会。
         * 只有前面的通道失败过才补这一句（一次就成的普通情况不用重复说"装好了"）。
         */
        suspend fun announceSuccess(channel: String) {
            if (attempts.isEmpty()) return
            LogUtils.i(LogUtils.UPDATE_TAG, "走 $channel 装上了（前面失败过：${attempts.keys.joinToString()}）")
            toast("$channel 装上了（前面 ${attempts.size} 条通道没成）")
        }

        /**
         * 试一条通道；[quiet] 的通道失败时只写日志、不弹 toast。
         *
         * 为什么要 quiet：Android 10 起 `pm install` 由 system_server 执行，SELinux 不允许它读
         * FUSE，`/storage/emulated/…` 上的通道**注定**被拒（`avc: denied … fuse`）。这种"预期内
         * 的拒绝"以前每条都弹一句红字，用户看到的是"又报错了"，其实安装下一步就成了。报告里
         * 留着原文，屏幕上不再喊。
         */
        suspend fun tryChannel(
            channel: String,
            quiet: Boolean = false,
            install: suspend () -> String?,
        ): Boolean {
            if (userCancellation != null) return false
            // A channel that throws is a channel that failed: an out-of-memory base64 push or a
            // runtime that dies mid-call must become one report line, not an aborted batch.
            updatePendingUpdateInstallChannel(channel)
            LogUtils.i(LogUtils.UPDATE_TAG, "开始尝试安装通道：$channel")
            val failure = try {
                install()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // `Throwable`, not `Exception`: the base64 push allocates the whole APK, and an
                // OutOfMemoryError from it has to become a line in the report, not the end of the
                // install path.
                "通道异常：${summarized(e.toString())}"
            } ?: run {
                LogUtils.i(LogUtils.UPDATE_TAG, "$channel 安装成功")
                return true
            }
            attempts[channel] = summarized(failure)
            if (allowForeign && InstallAttempt.refused(failure).cancelledByUser) {
                // Keep the explicit decision even if it followed a long installer warning.
                attempts[channel] = "Install canceled by user"
                userCancellation = InstallAttempt.refused(
                    attempts.entries.joinToString("\n") { (name, error) -> "$name：$error" },
                )
                LogUtils.i(LogUtils.UPDATE_TAG, "$channel：用户取消了安装")
                return false
            }
            // 这一条通道没成，用户要看得见：以前只写 LogUtils（"print"），屏幕上什么也没有，
            // 于是整个安装过程像卡住。一句话说完一条通道，下一条通道接着试。
            LogUtils.w(LogUtils.UPDATE_TAG, "$channel 装不上：$failure")
            if (!quiet) toast("$channel 装不上：${summarized(failure).take(60)}")
            return false
        }

        // root 最优先（只在推荐页装第三方时）：root 是这台手机上最强、也最稳的特权，能直接读
        // FUSE 上的包，省掉 stageInDownloads 与 base64 推送。原来 root 排在 shell 通道之后、只在
        // 前面的失败像权限 / 路径问题时才试；现在按用户要求提到最前，root 能用就先走 root。
        // 自更新（allowForeign=false）不走这里，root 仍排在 Shizuku 之后。
        if (allowForeign && rootMayBeAvailable(context.packageManager)) {
            if (tryChannel("root") {
                    onStage(InstallStage.ROOT, INSTALL_PROGRESS_UNKNOWN)
                    installAsRoot(file.absolutePath, allowForeign)
                }) {
                announceSuccess("root")
                file.delete()
                return@withContext InstallAttempt.Success
            }
        }

        userCancellation?.let { return@withContext it }
        // Shizuku 没在运行（被关掉 / 没启动）：那三条通道**一条都不用试**。
        //
        // 以前是硬试三条，每条都抛 `requires permission`（服务端任何拒绝都是这个文案），于是：
        //   ① 每条都弹一次「装不上」toast —— 用户看到三条红字，其实只是 Shizuku 没开；
        //   ② 每条的失败都会触发一次授权申请 ——「明明关了 Shizuku，它还一直要授权」；
        //   ③ 白等三次超时，安装明显变慢。
        // 运行时不在了就是不在，直接把包交给系统安装器，那才是这台手机上唯一能成的路。
        if (!ShizukuPermission.isRuntimeRunning()) {
            LogUtils.w(LogUtils.UPDATE_TAG, "Shizuku 没在运行：三条 Shizuku 通道都不试，交给系统安装器")
            attempts["Shizuku"] = "没在运行：已改用系统安装器"
        } else {
            // Android 10（Q）起 `pm install` 的执行者是 **system_server**，SELinux 明确不许可它
            // 读 FUSE：
            //   avc: denied { read } for scontext=u:r:system_server:s0 tcontext=u:object_r:fuse:s0
            // 于是 `/storage/emulated/…` 上的两条通道在 Q+ 上**注定**失败（直接装、下载目录都一样），
            // 它们只会在日志里堆一段 avc，用户屏幕上看到两行红字，最后靠临时目录装上。
            // 所以现在按"能不能成"排序：Q+ 先走 `pm` 读得到的地方，FUSE 那两条只在最后静默试一次，
            // 照顾放开 fuse 的定制 ROM。
            val pmCannotReadFuse = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            if (pmCannotReadFuse) {
                onStage(InstallStage.STAGING, INSTALL_PROGRESS_UNKNOWN)
                val staged = stageInDownloads(file)
                val stagedPath = staged?.first
                try {
                    // 1) 公共下载目录 ──一次 `cp`──> /data/local/tmp ──pm install──> 成功。
                    //    shell 读得到公共目录（FUSE 对 shell 开放），system_server 读得到 tmp，
                    //    30 MB 的包几秒搬完，比下面的 base64 分块推送快一个数量级。
                    val copied = stagedPath != null && tryChannel("Shizuku·临时目录") {
                        installViaTmpCopy(
                            source = stagedPath,
                            stagedUri = staged?.second,
                            expectedBytes = file.length(),
                            onStage = onStage,
                            allowForeign = allowForeign,
                        )
                    }
                    if (copied) {
                        announceSuccess("Shizuku·临时目录")
                        file.delete()
                        return@withContext InstallAttempt.Success
                    }

                    // 2) MediaStore 写不进去（没有 Download 权限 / 存储不可写）、或 shell 读不到
                    //    公共目录时退回 base64 分块推送：慢，但只要有 Shizuku 就能成。
                    if (tryChannel("Shizuku·临时目录（推送）") { installViaTmp(file, onStage, allowForeign) }) {
                        announceSuccess("Shizuku·临时目录（推送）")
                        file.delete()
                        return@withContext InstallAttempt.Success
                    }

                    // 3) 只有放开 fuse 权限的 ROM 才会成的两条：照试，但**不弹 toast**（`quiet`）——
                    //    这一轮的失败都在那个 `avc: denied` 上，用户既改不了也不关心，日志与上报里
                    //    留原文即可。
                    if (tryChannel("Shizuku·应用目录", quiet = true) {
                            onStage(InstallStage.INSTALLING, INSTALL_PROGRESS_UNKNOWN)
                            runInstall(file.absolutePath, allowForeign)
                        }) {
                        announceSuccess("Shizuku·应用目录")
                        file.delete()
                        return@withContext InstallAttempt.Success
                    }
                    if (stagedPath != null && tryChannel("Shizuku·下载目录", quiet = true) {
                            onStage(InstallStage.INSTALLING, INSTALL_PROGRESS_UNKNOWN)
                            runInstall(stagedPath, allowForeign)
                        }) {
                        announceSuccess("Shizuku·下载目录")
                        file.delete()
                        return@withContext InstallAttempt.Success
                    }
                } finally {
                    // 那一行 MediaStore 记录（以及它指向的文件）只在本次安装里有用：成功、失败都清掉，
                    // 免得 `Download/Canta/` 一天攒一个 30 MB 的死包。
                    runCatching { staged?.second?.let { context.contentResolver.delete(it, null, null) } }
                }
            } else {
                // Q 之前没有 scoped storage，`pm` 直接读得到应用目录：那条最快的路先走。
                if (tryChannel("Shizuku·应用目录") {
                        onStage(InstallStage.INSTALLING, INSTALL_PROGRESS_UNKNOWN)
                        runInstall(file.absolutePath, allowForeign)
                    }) {
                    announceSuccess("Shizuku·应用目录")
                    file.delete()
                    return@withContext InstallAttempt.Success
                }

                // The public Downloads folder is one MediaStore write away and readable by the shell.
                // (Before Q `stageInDownloads` answers null, so this channel only exists on Q+, where
                // it is handled above; keeping the call makes the pre-Q path read the same.)
                onStage(InstallStage.STAGING, INSTALL_PROGRESS_UNKNOWN)
                val staged = stageInDownloads(file)
                if (staged != null) {
                    val (stagedPath, stagedUri) = staged
                    val installed = tryChannel("Shizuku·下载目录") {
                        onStage(InstallStage.INSTALLING, INSTALL_PROGRESS_UNKNOWN)
                        runInstall(stagedPath, allowForeign)
                    }
                    runCatching { stagedUri?.let { context.contentResolver.delete(it, null, null) } }
                    if (installed) {
                        announceSuccess("Shizuku·下载目录")
                        file.delete()
                        return@withContext InstallAttempt.Success
                    }
                }

                // The chunked push to /data/local/tmp is the path that works wherever Shizuku does.
                if (tryChannel("Shizuku·临时目录") { installViaTmp(file, onStage, allowForeign) }) {
                    announceSuccess("Shizuku·临时目录")
                    file.delete()
                    return@withContext InstallAttempt.Success
                }
            }
        }

        userCancellation?.let { return@withContext it }
        // 交给本机的「安装器」App（InstallerX / InstallerX-Revived）：只在推荐页装**第三方**时走。
        // 它本来就是为接管 APK 而生的，用户已经把 Shizuku / root 配给它，一次 startActivity 就能
        // 装完。排在 root / Shizuku 之后：先试最强的特权，都不成才交给它。自更新不交给它——
        // AboutScreen 那边等不到结果，会把「已经交出去了」显示成「装不上」。
        if (allowForeign) {
            val installer = installerPackage()
            if (installer != null && handOffToInstaller(file, installer)) {
                LogUtils.i(LogUtils.UPDATE_TAG, "已把包交给本机安装器 $installer：$path")
                // 界面上写的是应用名（「InstallerX」），不是包名：一句话要让人认得出是哪个 App。
                return@withContext InstallAttempt.handedTo(appLabelOf(installer))
            }
            if (installer != null) {
                LogUtils.w(LogUtils.UPDATE_TAG, "本机有 $installer，但它没接住这个包，继续交给系统安装器")
            }
        }

        // A rooted phone can install what the shell cannot read, but not a build the package
        // manager itself refuses (a foreign signature, a downgrade): that refusal is the same
        // whoever asks, and a root prompt for it is a prompt for nothing.
        //
        // The gate is the same one the rest of the app uses: a `su` file *or* a root manager app.
        // Magisk, KernelSU and APatch mount `su` where a plain file check cannot see it, and the
        // stricter check here is why a phone that uninstalls system apps through root still got
        // "这台手机没有 su" from its own updater.
        // 「这台手机没有 su」不算一条**失败尝试**，只算"这条路没得走"。以前它被塞进 attempts，
        // 结果两个副作用：① 它参与下面 `all { looksLikeRuntimeNotReady }` 的投票，把"pm 真的拒绝
        // 了这个包"的批次误判成"运行时没就绪"，于是无限重试；② 报告里多一条与本次失败无关的行。
        // 现在只写在最后那份报告里，不参与判定。
        val rootSkipped: String
        if (allowForeign) {
            // 推荐页装第三方：root 已在本函数最前面试过（root 优先）。能走到这里说明它没装上；
            // 没走最前面那一步，就是这台手机根本没有 root。
            rootSkipped = if (rootMayBeAvailable(context.packageManager)) "" else "root：这台手机没有 su"
        } else if (!rootMayBeAvailable(context.packageManager)) {
            rootSkipped = "root：这台手机没有 su"
        } else if (attempts.values.any { looksLikeAccessProblem(it) }) {
            if (tryChannel("root") {
                    onStage(InstallStage.ROOT, INSTALL_PROGRESS_UNKNOWN)
                    installAsRoot(file.absolutePath, allowForeign)
                }) {
                announceSuccess("root")
                file.delete()
                return@withContext InstallAttempt.Success
            }
            rootSkipped = ""
        } else {
            rootSkipped = "root：没试：上面的失败不是权限或路径问题"
        }

        // root 渠道也单独一条日志：和 Shizuku 各通道（tryChannel 里那几条 `$channel 装不上`）对齐，
        // 日志页面「更新」筛选下每个渠道各自一条，不用去一大段 report 里翻 root 那一行。
        if (rootSkipped.isNotBlank()) {
            LogUtils.w(LogUtils.UPDATE_TAG, rootSkipped)
        }

        // The APK stays on disk on purpose: the caller's last move is the system installer, which
        // reads this file. The report is one line per route, in the order they were tried.
        val report = (attempts.entries.map { (channel, error) -> "$channel：$error" } +
            listOfNotNull(rootSkipped.ifBlank { null })).joinToString("\n")
        // "这一次运行时根本没就绪" 与 "这个包 pm 不接受" 是两件事：前者重试可能就好，后者重试只会
        // 得到同一句话。每一条通道的失败都只是"运行时不在"，才算前者。
        //
        // **但 Shizuku 压根没在运行时不算前者**：那不是"绑一下就好"，是用户把它关了。
        // 以前这里归成 notReady，于是等 20/30/60/120 秒重试四轮、每轮都失败，用户看到的是
        // 「一直要授权、一直装不上」。现在这种直接算 refused，交给系统安装器 —— 一次就到位。
        val runtimeAbsentOnly = attempts.keys.all { it == "Shizuku" } &&
            attempts["Shizuku"].orEmpty().startsWith("没在运行")
        if (!runtimeAbsentOnly && attempts.isNotEmpty() && attempts.values.all { looksLikeRuntimeNotReady(it) }) {
            LogUtils.w(LogUtils.UPDATE_TAG, "判定：运行时没就绪（会自己再试）\n$report")
            InstallAttempt.notReady(report)
        } else {
            LogUtils.w(LogUtils.UPDATE_TAG, "判定：这个包装不上（交给系统安装器）\n$report")
            InstallAttempt.refused(report)
        }
    }

    /** One line that names the cause without filling the dialog: the whole text stays in the log. */
    private fun summarized(failure: String): String {
        val text = failure.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        return if (text.length <= INSTALL_ERROR_CHARS) text else text.take(INSTALL_ERROR_CHARS) + "…"
    }

    /**
     * Whether a channel failed for a reason root could actually change: the shell could not read
     * the APK, or was not there at all. A `INSTALL_FAILED_*` answer is about the package, not about
     * who asked, so it is not worth a root prompt.
     */
    private fun looksLikeAccessProblem(error: String): Boolean {
        val text = error.lowercase()
        if ("install_failed" in text) return false
        return listOf(
            "shizuku", "permission", "denied", "eacces", "consider using a file",
            "unable to open", "failed to open", "no such file", "not found",
            "没有输出", "没运行", "没授权", "没有响应", "服务异常", "通道异常",
            // 这几句是 Shizuku 侧的「没就绪 / 没授权」原话（见 ShizukuPermission.refusalText
            // 与 ShizukuShell）。少了它们，"Shizuku 没在运行" 会被判成「不是权限问题」，
            // 于是台账里那句 `root：没试：上面的失败不是权限或路径问题` 直接跳过 root ——
            // 一台明明能用 root 的手机，只能眼看着装不上。
            "这台手机没装 shizuku", "没找到 shizuku", "这台手机没有 su",
            "没被 shizuku 授权", "shizuku 没在运行", "没答上来", "没有可用的 shizuku",
            "binder haven't been received", "adduserservice", "requires permission",
        ).any { it in text }
    }

    /**
     * Whether a channel's answer is about the runtime not being there, rather than about the APK.
     *
     * This is the difference between "再等等，Shizuku 起来之后自己就装上了" and "这个包 pm 不接受，
     * 交给系统安装器吧". Every string here is one this file produces when no `pm install` ever ran.
     */
    private fun looksLikeRuntimeNotReady(error: String): Boolean {
        val text = error.lowercase()
        if ("install_failed" in text) return false
        return listOf(
            "没在运行", "没被 shizuku 授权", "没有响应", "没答上来", "服务异常", "通道异常",
            "没有可用的 shizuku", "没装 shizuku", "这台手机没有 su", "root 没有授予", "root 会话",
            // Shizuku 服务端那句 `Permission Denial: addUserService … requires permission`
            // 描述的是「授权状态没同步」，不是「这个包 pm 不接受」：重试一轮（ShizukuShell 会顺手
            // 重新申请一次授权）有意义，不该直接甩给系统安装器。
            "requires permission", "adduserservice", "binder haven't been received",
            "canta 还没被 shizuku 授权",
        ).any { it in text }
    }

    /**
     * `pm install` through the shared root shell.
     *
     * Two places are offered, because a rooted phone is still subject to where the *package manager*
     * may read from: the download sits on FUSE (`Android/data/…`), and `pm` runs inside the system
     * server, which is denied there on current ROMs — the answer is that `avc: denied { read } for
     * … fuse` line. So the APK is first tried as it is, and otherwise copied through the app's own
     * cache into `/data/local/tmp`, which is where `pm` itself points people at.
     *
     * The wait is bounded by [ROOT_INSTALL_TIMEOUT_MILLIS]: a prompt nobody answers would
     * otherwise hold the install open forever, and "安装中" that never ends is exactly the report
     * this whole path exists to stop.
     */
    private suspend fun installAsRoot(
        path: String,
        allowForeign: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        val direct = runRootInstall(path, allowForeign)
        if (direct == null) return@withContext null
        if (allowForeign && InstallAttempt.refused(direct).cancelledByUser) return@withContext direct
        val staged = copyIntoCache(File(path)) ?: return@withContext direct
        try {
            val copied = RootShell.session.run(
                "cp ${shellQuote(staged.absolutePath)} '$ROOT_TMP_APK'",
                timeoutMs = ROOT_INSTALL_TIMEOUT_MILLIS,
            )
            if (copied.exitCode != 0) {
                val why = (copied.stdout + copied.stderr).trim().take(200)
                return@withContext "$direct\nroot 也读不到这个包：${why.ifBlank { "cp 退出码 ${copied.exitCode}" }}"
            }
            runRootInstall(ROOT_TMP_APK, allowForeign)
        } finally {
            staged.delete()
            runCatching { RootShell.session.run("rm -f '$ROOT_TMP_APK'") }
        }
    }

    /** One root `pm install` of [where]; null on success, otherwise what root printed. */
    private suspend fun runRootInstall(where: String, allowForeign: Boolean): String? {
        val result = RootShell.session.run(
            pmInstallArgs(where, allowForeign),
            timeoutMs = ROOT_INSTALL_TIMEOUT_MILLIS,
        )
        if (result.exitCode == 0 && !result.stdout.contains("Failure", ignoreCase = true)) return null
        return (result.stdout + result.stderr).trim().ifBlank { "pm install 退出码 ${result.exitCode}" }
    }

    /**
     * A copy of [file] inside the app's own cache, which root can read and FUSE cannot hide.
     *
     * Root reads `/data/data/<pkg>/cache` directly; nothing is asked of the shell here, so a
     * refusal later is about `pm`, not about where the bytes are.
     */
    private fun copyIntoCache(file: File): File? = runCatching {
        val copy = File(context.cacheDir, "update-root.apk")
        file.inputStream().use { input -> copy.outputStream().use { output -> input.copyTo(output) } }
        copy
    }.getOrNull()

    /**
     * The `pm install` command line for [where].
     *
     * `-r` 换掉已装的同包名版本并保留数据，两种安装都要。`-d` 允许 versionCode 降级，**只有自更新
     * 需要它**（debug 版的 versionCode 比发布版低，不给 `-d` 就装不上）；第三方安装带上它，等于允许把
     * 用户手机上**更新的**那份（商店或 F-Droid 装的）换成社区里这份旧的 —— 那是对别人的应用动手，
     * 所以只传 `-r`：真要降级时 `pm` 会回一句 `INSTALL_FAILED_VERSION_DOWNGRADE`，用户看得懂。
     */
    private fun pmInstallArgs(where: String, allowForeign: Boolean): String =
        if (allowForeign) {
            "pm install -r ${shellQuote(where)}"
        } else {
            "pm install -r -d ${shellQuote(where)}"
        }

    /** One `pm install` of [where]; null on success, otherwise the output that explains it. */
    private suspend fun runInstall(where: String, allowForeign: Boolean): String? {
        val result = shell.run(pmInstallArgs(where, allowForeign), timeoutMs = PM_INSTALL_TIMEOUT_MILLIS)
        if (result.ok && !result.output.contains("Failure", ignoreCase = true)) return null
        return refusalText(result, "pm install 没有输出")
    }

    /**
     * Why a shell call did not do its job, in a sentence.
     *
     * A shell that never ran prints nothing: naming the runtime's own state is what makes the
     * per-channel report actionable instead of three identical empty lines (which is what the
     * report used to say when Shizuku was not up: "推送到 /data/local/tmp 失败（偏移 0）：").
     */
    private fun refusalText(result: TweakRun, emptyOutput: String): String = when (result.failure) {
        // 「没在运行，或没授权」合成一句的话，用户照着做也没法确定该开服务还是该点授权；
        // 后面的括号是 ShizukuShell 带回来的原话（版本 / uid / 绑定失败的那句），
        // 它就写在 update_reports.detail 里，下一次不用再靠人描述屏幕。
        TweakFailure.NoPrivilege -> withDetail(ShizukuPermission.refusalText(context.packageManager), result.output)
        TweakFailure.Timeout -> withDetail("Shizuku 没有响应", result.output)
        TweakFailure.Broken -> "Shizuku 服务异常：${summarized(result.output)}"
        TweakFailure.Unsupported -> "这台设备没有可用的 Shizuku 通道"
        null -> result.output.trim().ifBlank { emptyOutput }
    }

    /** 「一句结论（原因）」，原因空就不加括号。 */
    private fun withDetail(headline: String, detail: String): String {
        val reason = summarized(detail)
        return if (reason.isBlank()) headline else "$headline（$reason）"
    }

    /**
     * Copies [file] into the public `Download/Canta/` folder and answers the filesystem path the
     * shell can read plus the MediaStore row to clean up afterwards; null when any step failed.
     */
    private fun stageInDownloads(file: File): Pair<String, Uri>? = if (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    ) {
        null // Before Q there is no scoped storage: the direct path already worked.
    } else {
        runCatching {
            val resolver = context.contentResolver
            val collection = externalDownloadsCollection() ?: return@runCatching null
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Canta/"

            // 先把以前留下的旧包清掉：更新装上之后本进程会被系统杀掉，`finally` 里那条删除
            // 经常来不及跑，公共目录于是攒下一堆历史安装包（用户手机上「更新到最新版了，
            // Download/Canta 里还是一片安装包」）。这里只清本应用拥有的 .apk 行，不动用户
            // 自己放进去的文件（那些 owner 不是本包，系统也不许我们删）。
            sweepStagedApks(resolver, collection, folder, keep = file.name)

            // Reuse this app's own row when it is already there, so a retry replaces the file.
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(file.name, folder),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

            val uri = if (existing != null) {
                ContentUris.withAppendedId(collection, existing)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                }
                resolver.insert(collection, values) ?: return null
            }
            resolver.openOutputStream(uri, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: return null
            // `pm install` wants a filesystem path, not a content:// URI: the DATA column is the
            // real one ("/storage/emulated/0/Download/Canta/<name>").
            val where = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                ?: return null
            where to uri
        }.getOrNull()
    }

    /**
     * 清掉 `Download/Canta/` 里本应用留下的旧安装包（[keep] 那一个除外）。
     *
     * 这些文件是 [stageInDownloads] 为 `pm install` 临时拷过去的，正常情况下装完就删。
     * 但安装成功时 system_server 替换的是**正在运行的**这个包，进程随即被系统杀掉 ——
     * `finally` 里那条 MediaStore 删除能不能跑完全看运气，用户看到的是一片越攒越多的 APK。
     * 所以每次 staging 前先扫一遍：只删 `RELATIVE_PATH` 是 `Download/Canta/`、名字是 `.apk`、
     * 且 `OWNER_PACKAGE_NAME` 是本包的行（文件跟着行一起走）。用户自己放进来的 APK
     * owner 不是本包，既不会被选中，系统也不许我们删。
     */
    private fun sweepStagedApks(
        resolver: ContentResolver,
        collection: Uri,
        folder: String,
        keep: String,
    ) {
        // 只有 Q+ 才有 MediaStore.Downloads / OWNER_PACKAGE_NAME（调用方也只在那条分支进来）。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?" +
                    " AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?" +
                    " AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
                arrayOf(folder, "%.apk", context.packageName),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) == keep) continue
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
    }

    /**
     * 把 [source] 用**一次 `cp`** 搬到 `/data/local/tmp` 再 `pm install`。
     *
     * 存在的理由只有一个：`pm install` 由 system_server 执行，Q+ 上 SELinux 不许它读 FUSE，
     * 所以字节必须先落在它读得到的地方。而 `/data/local/tmp` 是 shell 自己的家：一份 30 MB 的包
     * 一次 cp 几秒搬完，比 [installViaTmp] 的 base64 分块推送（几百次 binder 往返）快一个数量级，
     * 也不占内存。
     *
     * [source] 必须是 **shell 读得到**的路径（公共下载目录那一份），`Android/data` 下的私有目录
     * 对 shell 是隐藏的。复制后按 [expectedBytes] 校验大小：截断的 APK 装上去比复制失败更糟。
     *
     * null 表示 `pm install` 接了这个包；否则是一句说明。
     */
    private suspend fun installViaTmpCopy(
        source: String,
        stagedUri: Uri?,
        expectedBytes: Long,
        onStage: (InstallStage, Int) -> Unit,
        allowForeign: Boolean,
    ): String? {
        val target = "/data/local/tmp/.canta-update.apk"
        val prepared = shell.run("rm -f '$target'")
        if (!prepared.ok) return refusalText(prepared, "Shizuku 没有响应")
        onStage(InstallStage.STAGING, INSTALL_PROGRESS_UNKNOWN)
        val copy = shell.run(
            "cp ${shellQuote(source)} '$target' && " +
                "test \"\$(stat -c %s '$target')\" -eq $expectedBytes && echo ok",
            timeoutMs = PM_INSTALL_TIMEOUT_MILLIS,
        )
        if (!copy.ok || !copy.output.contains("ok")) {
            shell.run("rm -f '$target'")
            return "复制到 /data/local/tmp 失败：${refusalText(copy, "没有输出").take(200)}"
        }
        // 公共目录那一份从这一刻起没用了：字节已经在 /data/local/tmp 里。
        //
        // 必须**在 `pm install` 之前**删：装上之后 system_server 会替换本包并杀掉本进程，
        // 下面 `runInstall` 返回之后还能不能执行到 `finally` 里的那条 MediaStore 删除，
        // 没有任何保证。删晚了就是 `Download/Canta/` 每次更新攒一个 30 MB 的死包
        // （用户手机上「更新到最新版了还一堆安装包」就是这么来的）。
        runCatching { stagedUri?.let { context.contentResolver.delete(it, null, null) } }
        val failure = runInstall(target, allowForeign)
        shell.run("rm -f '$target'")
        return failure
    }

    /**
     * Pushes [file] to `/data/local/tmp/.canta-update.apk` in base64 chunks and installs it there.
     * Chunks stay far under the 128 KB per-argument limit of `execve`, so every `printf` is one
     * legal `sh -c` script; the pushed byte count is verified before `pm install` runs, and both
     * temporaries are removed afterwards whatever the outcome.
     */
    private suspend fun installViaTmp(
        file: File,
        onStage: (InstallStage, Int) -> Unit,
        allowForeign: Boolean,
    ): String? {
        val base = "/data/local/tmp/.canta-update"
        val prepared = shell.run("rm -f '$base.b64' '$base.apk'")
        // Nothing to push into if the shell is not there: say that, instead of allocating a
        // base64 copy of the whole APK and reporting "偏移 0：" with an empty reason.
        if (!prepared.ok) return refusalText(prepared, "Shizuku 没有响应")
        val totalBytes = file.length()
        if (totalBytes <= 0L) {
            shell.run("rm -f '$base.b64' '$base.apk'")
            return "暂存的 APK 为空"
        }
        var offset = 0L
        // Encode bounded chunks instead of readBytes() + one full APK-sized Base64 string. On a
        // low-memory phone those two copies can exceed the process heap and crash the whole app.
        // Chunk size is divisible by three, so each non-final encoded segment can be appended as-is.
        val buffer = ByteArray(BASE64_PUSH_CHUNK_BYTES)
        file.inputStream().buffered().use { input ->
            onStage(InstallStage.PUSHING, 0)
            while (offset < totalBytes) {
                var count = 0
                val wanted = minOf(buffer.size.toLong(), totalBytes - offset).toInt()
                while (count < wanted) {
                    val read = input.read(buffer, count, wanted - count)
                    if (read < 0) break
                    count += read
                }
                if (count == 0) break
                val chunk = Base64.encodeToString(buffer, 0, count, Base64.NO_WRAP)
                val run = shell.run("printf %s '${chunk.replace("'", "'\\''")}' >> '$base.b64'")
                if (!run.ok) {
                    shell.run("rm -f '$base.b64'")
                    return "推送到 /data/local/tmp 失败（偏移 $offset）：${refusalText(run, "没有输出").take(200)}"
                }
                offset += count
                onStage(InstallStage.PUSHING, ((offset * 100) / totalBytes).toInt().coerceIn(0, 100))
            }
        }
        if (offset != totalBytes) {
            shell.run("rm -f '$base.b64' '$base.apk'")
            return "暂存的 APK 读取不完整（$offset/$totalBytes 字节）"
        }
        val verify = shell.run(
            "base64 -d '$base.b64' > '$base.apk' && rm -f '$base.b64' && " +
                "test \"\$(wc -c < '$base.apk')\" -eq ${file.length()} && echo ok"
        )
        if (!verify.ok || !verify.output.contains("ok")) {
            shell.run("rm -f '$base.b64' '$base.apk'")
            return "暂存的 APK 校验失败：${refusalText(verify, "没有输出").take(200)}"
        }
        val failure = runInstall("$base.apk", allowForeign)
        shell.run("rm -f '$base.apk'")
        return failure
    }

    /** Closes the process: the installer already replaced the APK, so the next launch is the new build. */
    override fun exitApp() {
        exitProcess(0)
    }

    /** Single-quotes [value] for `sh -c`, the quoting `pm install` needs for a path with spaces. */
    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /**
     * 本机装着的那个「安装器」的包名；没有回答 null。
     *
     * 只查 [INSTALLER_X_PACKAGES] 这几条：`getPackageInfo` 在包不存在时抛
     * `NameNotFoundException`，`runCatching` 把它收成 false，所以这里不会因为有第二个用户的
     * 包、或查询被 ROM 限制而炸掉。
     */
    private fun installerPackage(): String? {
        val pm = context.packageManager
        return INSTALLER_X_PACKAGES.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    /** 一个包的应用名（`InstallerX`）；读不出来退回包名本身。 */
    private fun appLabelOf(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg

    /**
     * 把 [file] 交给 [installer] 装：一条它读得到的 `content://` URI + APK 的 mime，
     * 再加 `FLAG_GRANT_READ_URI_PERMISSION`。
     *
     * 不读结果——那边是另一个进程，装没装成只有它知道。成功只表示"这条 intent 有人接住了"；
     * 接不住（被冻结、被禁用、没有这个 Activity）就回答 false，调用方继续走自己的 shell 通道，
     * 不弹红字：这只是"优先"那一步，用户没要求看见它失败。
     */
    private fun handOffToInstaller(file: File, installer: String): Boolean {
        val uri = shareableUri(file) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(installer)
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            LogUtils.w(LogUtils.UPDATE_TAG, "交给 $installer 失败：$e")
            false
        }
    }

    /**
     * Hands the APK to the system installer: a content:// URI the installer is granted read
     * access to, so the system reads the file through the provider and no path permission on this
     * phone matters. The reader confirms the install in the system dialog, which also survives the
     * case where every privileged location was refused.
     */
    override fun requestInstall(path: String): Boolean {
        val file = File(path)
        if (!file.exists()) return false
        val uri = shareableUri(file) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            LogUtils.w(LogUtils.UPDATE_TAG, "没有安装器接这个更新包：$e")
            false
        }
    }

    /** FileProvider only serves configured roots; stage an outside APK under cache/share first. */
    private fun shareableUri(file: File): Uri? {
        val authority = context.packageName + ".fileprovider"
        runCatching { FileProvider.getUriForFile(context, authority, file) }
            .getOrNull()
            ?.let { return it }
        return runCatching {
            val directory = File(context.cacheDir, SHARE_DIRECTORY).apply { mkdirs() }
            val copy = File(directory, file.name)
            if (file.canonicalPath != copy.canonicalPath) {
                file.inputStream().use { input ->
                    copy.outputStream().use { output -> input.copyTo(output) }
                }
            }
            FileProvider.getUriForFile(context, authority, copy)
        }.getOrNull()
    }

    private fun writeExternalFile(fileName: String, content: String): String? {
        val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val file = File(directory, fileName)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file.absolutePath
    }

    // 工具页「调试开关」：Android 直接读写 Global 设置 + 按应用前台监听服务。
    override val supportsDebugSwitch: Boolean get() = true

    override fun appPackageName(): String = context.packageName

    override fun debugSwitchState(): DebugSwitchState = DebugSwitchManager.state(context)

    override fun setDebugSwitch(usb: Boolean?, wireless: Boolean?): String? =
        DebugSwitchManager.setSwitch(context, usb, wireless)

    override fun setDebugWatch(rules: List<String>, enabled: Boolean): String? =
        DebugSwitchManager.setWatch(context, rules, enabled)

    override fun openUsageAccessSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    override fun launchAppWithDebugOff(packageName: String): String? =
        DebugSwitchManager.launchWithDebugOff(context, packageName)

    override fun setDebugWatchOptions(
        restoreDelayMs: Long?,
        keepOff: Boolean?,
    ): String? = DebugSwitchManager.setOptions(context, restoreDelayMs, keepOff)

    override fun restoreDebugNow() {
        DebugSwitchManager.restoreNow(context)
    }

    override fun setUsbInstall(on: Boolean): String? = DebugSwitchManager.setUsbInstall(context, on)

    override fun systemProperty(name: String): String = DebugSwitchManager.systemProperty(name)
}
