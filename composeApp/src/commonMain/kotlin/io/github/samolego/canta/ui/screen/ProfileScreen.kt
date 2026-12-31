package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.samolego.canta.core.ImageCrop
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.UserEmailActionResult
import io.github.samolego.canta.data.community.UserEmailLoginResult
import io.github.samolego.canta.data.community.UserEmailStore
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.generated.resources.profile_default_name
import io.github.samolego.canta.generated.resources.profile_name_hint
import io.github.samolego.canta.generated.resources.profile_name_title
import io.github.samolego.canta.ui.component.AvatarCropDialog
import io.github.samolego.canta.ui.component.AvatarCropSource
import io.github.samolego.canta.ui.component.AvatarViewerDialog
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PasswordDialog
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsChevron
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.SettingsItem
import io.github.samolego.canta.ui.component.UserAvatar
import io.github.samolego.canta.ui.component.cacheAvatarBytes
import io.github.samolego.canta.ui.component.personAvatarUrl
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.pf_avatar_failed
import io.github.samolego.canta.generated.resources.pf_change_avatar
import io.github.samolego.canta.generated.resources.pf_comments
import io.github.samolego.canta.generated.resources.pf_comments_desc
import io.github.samolego.canta.generated.resources.pf_device_desc
import io.github.samolego.canta.generated.resources.pf_device_label
import io.github.samolego.canta.generated.resources.pf_device_none
import io.github.samolego.canta.generated.resources.pf_email_desc
import io.github.samolego.canta.generated.resources.pf_email_hint
import io.github.samolego.canta.generated.resources.pf_email_invalid
import io.github.samolego.canta.generated.resources.pf_email_label
import io.github.samolego.canta.generated.resources.pf_email_load_failed
import io.github.samolego.canta.generated.resources.pf_email_loading
import io.github.samolego.canta.generated.resources.pf_email_title
import io.github.samolego.canta.generated.resources.pf_email_unbound
import io.github.samolego.canta.generated.resources.pf_email_bind
import io.github.samolego.canta.generated.resources.pf_email_login
import io.github.samolego.canta.generated.resources.pf_email_recover
import io.github.samolego.canta.generated.resources.pf_email_intro
import io.github.samolego.canta.generated.resources.pf_email_code_label
import io.github.samolego.canta.generated.resources.pf_email_send_code
import io.github.samolego.canta.generated.resources.pf_email_code_sent_to
import io.github.samolego.canta.generated.resources.pf_email_resend_wait
import io.github.samolego.canta.generated.resources.pf_email_show_password
import io.github.samolego.canta.generated.resources.pf_email_hide_password
import io.github.samolego.canta.generated.resources.pf_email_bind_hint
import io.github.samolego.canta.generated.resources.pf_email_login_hint
import io.github.samolego.canta.generated.resources.pf_email_recover_hint
import io.github.samolego.canta.generated.resources.pf_email_password_label
import io.github.samolego.canta.generated.resources.pf_email_password_again
import io.github.samolego.canta.generated.resources.pf_email_password_hint
import io.github.samolego.canta.generated.resources.pf_email_password_mismatch
import io.github.samolego.canta.generated.resources.pf_email_recovery_done
import io.github.samolego.canta.generated.resources.pf_email_submit_bind
import io.github.samolego.canta.generated.resources.pf_email_submit_login
import io.github.samolego.canta.generated.resources.pf_email_submit_recover
import io.github.samolego.canta.generated.resources.pf_email_bound_notice
import io.github.samolego.canta.generated.resources.pf_email_login_notice
import io.github.samolego.canta.generated.resources.pf_email_error_code
import io.github.samolego.canta.generated.resources.pf_email_error_expired
import io.github.samolego.canta.generated.resources.pf_email_error_taken
import io.github.samolego.canta.generated.resources.pf_email_error_unauthorized
import io.github.samolego.canta.generated.resources.pf_email_error_network
import io.github.samolego.canta.generated.resources.pf_email_error_request
import io.github.samolego.canta.generated.resources.pf_email_error_mail
import io.github.samolego.canta.generated.resources.pf_email_error_credentials
import io.github.samolego.canta.generated.resources.pf_email_error_rate
import io.github.samolego.canta.generated.resources.pf_email_error_password
import io.github.samolego.canta.generated.resources.pf_email_error_save
import io.github.samolego.canta.generated.resources.pf_email_error_password_hash
import io.github.samolego.canta.generated.resources.pf_email_error_unavailable
import io.github.samolego.canta.generated.resources.pf_group_left
import io.github.samolego.canta.generated.resources.pf_id_desc
import io.github.samolego.canta.generated.resources.pf_id_label
import io.github.samolego.canta.generated.resources.pf_identity_pending
import io.github.samolego.canta.generated.resources.pf_image_bad
import io.github.samolego.canta.generated.resources.pf_image_compress
import io.github.samolego.canta.generated.resources.pf_name_hint
import io.github.samolego.canta.generated.resources.pf_name_hint_new
import io.github.samolego.canta.generated.resources.pf_name_label
import io.github.samolego.canta.generated.resources.pf_plans
import io.github.samolego.canta.generated.resources.pf_plans_desc
import io.github.samolego.canta.generated.resources.pf_recovery_desc
import io.github.samolego.canta.generated.resources.pf_recovery_device_id
import io.github.samolego.canta.generated.resources.pf_recovery_device_id_none
import io.github.samolego.canta.generated.resources.pf_recovery_failed
import io.github.samolego.canta.generated.resources.pf_recovery_hint
import io.github.samolego.canta.generated.resources.pf_recovery_label
import io.github.samolego.canta.generated.resources.pf_recovery_need
import io.github.samolego.canta.generated.resources.pf_recovery_off
import io.github.samolego.canta.generated.resources.pf_recovery_on
import io.github.samolego.canta.generated.resources.pf_recovery_restore
import io.github.samolego.canta.generated.resources.pf_recovery_restored
import io.github.samolego.canta.generated.resources.pf_recovery_saved
import io.github.samolego.canta.generated.resources.pf_recovery_set
import io.github.samolego.canta.generated.resources.pf_recovery_too_short
import io.github.samolego.canta.generated.resources.pf_title
import io.github.samolego.canta.generated.resources.pf_bio_label
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.generated.resources.up_bio_failed
import io.github.samolego.canta.generated.resources.up_bio_hint
import io.github.samolego.canta.generated.resources.up_edit_bio
import io.github.samolego.canta.generated.resources.up_empty_bio
import io.github.samolego.canta.generated.resources.up_saving

/** 名字最长到这儿（和原来「我的」页那个对话框同一个数）：再长列表里那一行就该换行了。 */
private const val MAX_NAME_LENGTH = 24

/** 邮箱格式：与 Worker 端同一套粗判（一个 @、域名里有点、中间没有空白）。 */
private val EMAIL_PATTERN = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

/** 中间那个头像的直径。 */
private val AvatarSize = 96.dp

/** 头像右下角那支小笔。 */
private val BadgeSize = 26.dp

/** 上传中盖在头像上的那个转圈。 */
private val UploadSpinnerSize = 30.dp

/**
 * 「个人主页」：这个安装自己长什么样。
 *
 * 一页只回答三件事——**我叫什么**（改名）、**我长什么样**（换头像）、**我是几号**（身份号，只读）。
 * 方案数和评论数是可选的附加信息：拿不到（离线、后端没答）就不画那一组，不显示一半。
 *
 * 为什么单独一页而不是塞进「我的」：换头像要走相册、压缩、上传图床三步，每一步都可能失败，
 * 每一步都得说一句人话；「我的」那一页是入口清单，塞进这一套会把别的入口挤没。所以那一页的
 * 身份卡点一下进这里，改名与换头像都在这儿做。
 *
 * **这一页不认识 settings、也不认识平台层**：owner / 名字 / 头像直链 / 计数都由上层读好了传进来，
 * 相册与压缩是 [pickImage] / [compressImage] 两个函数。这样桌面和网页版（没有相册、没有解码器）
 * 用同一份页面，只是那两个函数回答 null，页面自己会说「换不了」。
 *
 * [repository] 只用来上传头像（`SocialRepository.uploadAvatar`），avatarId 与 overwrite 都在那边，
 * 这一层只管大小与压缩。传 null（比如测试或没有网络能力的宿主）时点换头像只会得到一句提示。
 */
@Composable
fun ProfileScreen(
    repository: SocialRepository? = null,
    /** 账号邮箱：在个人资料里绑定，澎湃更新与收藏应用新评论提醒共用。 */
    emailStore: UserEmailStore? = null,
    /** 这个安装的身份号，纯数字；还没拿到（没登录过）就是空串。 */
    owner: String,
    userName: String,
    avatarUrl: String,
    /** 我的个人介绍（简介）；空串 = 还没写过。这一页现在就是改它的地方。 */
    bio: String = "",
    /** 我上传过的方案数；null 表示"这一趟没拿到"，页面不画这一行。 */
    planCount: Int? = null,
    /** 我写过的评论数（第一页）；null 同上。 */
    commentCount: Int? = null,
    onSaveName: (String) -> Unit,
    onAvatarSaved: (String) -> Unit,
    pickImage: suspend () -> ByteArray?,
    /** 把一张图缩到预览尺寸（见 [ImageBed.AVATAR_PREVIEW_BYTES]）：裁剪框摆在这张缩图上，原图太大会 OOM。 */
    compressImage: (ByteArray) -> ByteArray?,
    /** 头像专用：按裁剪框裁成正方形、缩到头像尺寸，再压到 `20–200KB` 那一档（见 `ImageBed`）。 */
    compressAvatar: (ByteArray, ImageCrop?) -> ByteArray?,
    /**
     * 名字与头像设过了没有；没设过就发不了言（见 [IdentitySetup]）。
     *
     * 这一页就是设它们的地方，所以缺口直接写成一行提示摆在名字那一行上面，改完即刻消失。
     */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /** 恢复码设过了没有（本机那份副本在不在）；没设过就该劝人设一个。 */
    recoveryCodeSet: Boolean = false,
    /**
     * 这台机器的 `ANDROID_ID` 能不能用来区分机器（空、全零、全 F 都不算）。
     *
     * 为 false 时设备键只是一份能被删掉的锚点文件，而且这台机器很可能和别人共用过身份——
     * 这时才在页面上顶一句「需要设置密码」，稳定的机器不打扰。
     */
    deviceKeyStable: Boolean = true,
    /** 这台机器的 `ANDROID_ID` 原值，摆进密码弹窗给用户看一眼；空串 = 读不到。 */
    androidId: String = "",
    /** 设一个恢复码；true = 后端收下了（口令太短/被占用/断网都是 false）。 */
    onSetRecoveryCode: suspend (String) -> Boolean = { false },
    /** 用恢复码认回原来的身份；true = 认回来了。 */
    onRestoreWithCode: suspend (String) -> Boolean = { false },
    /** 用邮箱密码登录当前账号，并将本设备关联到该账号。 */
    onEmailLogin: suspend (String, String) -> UserEmailLoginResult = { _, _ ->
        UserEmailLoginResult(error = "service_unavailable")
    },
    onNavigateBack: () -> Unit,
) {
    val txtAvatarFailed = stringResource(Res.string.pf_avatar_failed)
    val scope = rememberCoroutineScope()
    val defaultName = stringResource(Res.string.profile_default_name)
    val txtEmailBound = stringResource(Res.string.pf_email_bound_notice)
    val txtEmailLogin = stringResource(Res.string.pf_email_login_notice)

    var uploading by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var showRecovery by rememberSaveable { mutableStateOf(false) }
    var showBio by rememberSaveable { mutableStateOf(false) }
    var showAvatarPicker by rememberSaveable(owner) { mutableStateOf(false) }
    var showEmail by rememberSaveable { mutableStateOf(false) }
    var boundEmail by remember { mutableStateOf("") }
    var emailNotice by remember { mutableStateOf<String?>(null) }
    var emailLoading by remember { mutableStateOf(true) }
    var emailFailed by remember { mutableStateOf(false) }
    var emailReload by remember { mutableStateOf(0) }
    LaunchedEffect(emailStore, owner, emailReload) {
        val store = emailStore
        if (store == null) {
            emailLoading = false
            emailFailed = false
            return@LaunchedEffect
        }
        // 清数据后先于身份恢复进入这一页：owner 还是空串，这时先别拿临时 token 去问
        //（那会命中一个没有邮箱的新身份），等 owner 恢复出来这个 effect 会再跑。
        if (owner.isBlank()) {
            emailLoading = true
            emailFailed = false
            return@LaunchedEffect
        }
        emailLoading = true
        emailFailed = false
        val fetched = store.email()
        if (fetched == null) {
            emailFailed = true
        } else {
            boundEmail = fetched
        }
        emailLoading = false
    }
    // 简介从后端读进来（进页时异步拿到）；保存后这里先本地更新，避免再等一次网络。
    var shownBio by remember(bio) { mutableStateOf(bio) }
    // 恢复码那一行的状态字：设过/没设过（口令本身这一页从不显示）。
    val recoveryOn = stringResource(Res.string.pf_recovery_on)
    val recoveryOff = stringResource(Res.string.pf_recovery_off)
    val recoverySetText = recoveryOn
    val recoveryUnsetText = recoveryOff
    // 设备那一行的值：读不到 ANDROID_ID 时说一句人话，别显示空白。
    val deviceIdNone = stringResource(Res.string.pf_device_none)
    // 换完头像要当场看见新的那张：上层把直链写进设置、再从 flow 传回来要绕一圈，
    // 这里先拿上传的结果画，等新值到了 `remember(avatarUrl)` 自然对齐。
    // 清完应用数据后这里收到的是空串，靠下面那条 `LaunchedEffect` 按身份号补。
    var shownAvatar by remember(avatarUrl) { mutableStateOf(avatarUrl) }
    // 换过头像就 +1：直链不变（覆盖式上传），但 `UserAvatar` 里记着的那张位图得重新读一次缓存，
    // 否则同一趟里换第二张时画出来的还是上一张。被 `key()` 用来重建那一个头像。
    var avatarVersion by remember { mutableStateOf(0) }
    // 身份号是异步传进来的：刚进这一页那几帧 [owner] 还是空串。这时收到的 [avatarUrl] 若也是空串
    // （清完应用数据就是这个样子），上面那次 `remember` 记下的就是空值，得等身份号到了补一次——
    // 按它推出图床地址（见 [personAvatarUrl]）。推出来的那条就是这台机器自己的头像
    // （后端没有头像列，图床对象名固定是 `<身份号>.jpg`），所以这不是"猜"，是同一条地址的另一种拼法。
    // 补完之后 +1 一次版本号，让 `UserAvatar` 重建成「再读一次缓存」，否则它会拿着上一份缓存不请求。
    LaunchedEffect(owner) {
        if (owner.isNotBlank() && shownAvatar.isBlank()) {
            shownAvatar = personAvatarUrl(owner)
            avatarVersion += 1
        }
    }
    // 已经选好、正等着摆裁剪框的那张图：原图字节（下刀用）与缩过的位图（摆框用）。
    var cropTarget by remember { mutableStateOf<AvatarCropSource?>(null) }
    // 点了头像上的照片：那张已经解码好的位图交给全屏预览（见 [AvatarViewerDialog]）。
    var photoPreview by remember { mutableStateOf<ImageBitmap?>(null) }

    val identityTag = if (owner.isNotBlank()) "#${owner.trim()}" else ""
    val shownName = userName.trim().ifEmpty { identityTag.ifEmpty { defaultName } }
    // 「还没起名字」和「我的」页同一个判断：名字就是身份号时，那一行说的是号码不是名字。
    val unnamed = shownName == identityTag && identityTag.isNotEmpty()

    if (showRename) {
        RenameDialog(
            current = userName.trim(),
            onDismiss = { showRename = false },
            onSave = { name ->
                onSaveName(name)
                showRename = false
            },
        )
    }

    if (showRecovery) {
        PasswordDialog(
            androidId = androidId,
            onDismiss = { showRecovery = false },
            onSet = onSetRecoveryCode,
            onRestore = onRestoreWithCode,
        )
    }

    if (showBio) {
        BioDialog(
            current = shownBio,
            onDismiss = { showBio = false },
            onSave = { newBio ->
                val ok = repository?.setBio(owner.trim(), newBio) ?: false
                if (ok) shownBio = newBio
                ok
            },
        )
    }

    if (showEmail) {
        EmailDialog(
            current = boundEmail,
            store = emailStore,
            onDismiss = { showEmail = false },
            onBindSuccess = { value ->
                boundEmail = value
                emailNotice = txtEmailBound
                showEmail = false
            },
            onLogin = onEmailLogin,
            onLoginSuccess = { value ->
                boundEmail = value
                emailNotice = txtEmailLogin
                showEmail = false
            },
        )
    }

    /**
     * 换头像：选 → 裁 → （压到 20–200KB）→ 传图床 → 记下直链。
     *
     * 和聊天发图不同的地方只有一处，就是那个裁剪框：头像最后画在一个圆里，把整张照片塞进去必然被
     * 裁得莫名其妙；让人自己挪一下、缩一下，比事后抱怨"怎么把我的头切掉了"要好。
     *
     * 规矩照旧：选图返回 null 是**取消**，静默退出；图读不出来、压不下来就说一句实话，不把原图硬塞
     * 上去；上传失败按 [SocialRepository.lastError] 说原因，没有原因就是"检查代理"。
     *
     * 解码、缩放、裁剪、编码都是同步的重活，全部挪到 [Dispatchers.Default]：
     * 在主线程调会卡住界面几百毫秒，人只会看见"点了没反应"。
     */
    // 三个提示都在协程里赋值，那里读不了 stringResource，先取好。
    val pfIdentityPending = stringResource(Res.string.pf_identity_pending)
    val pfImageBad = stringResource(Res.string.pf_image_bad)
    val pfCompressFailed = stringResource(Res.string.pf_image_compress)
    val pickAvatarPhoto: () -> Unit = {
        if (!uploading) {
            if (owner.isBlank()) {
                // 没有身份号就没有对象名：头像是 `unicanta/头像/<owner>.jpg`，这时候上传只会
                // 落到一个空名字上，下次谁也找不回来。
                hint = pfIdentityPending
            } else {
                scope.launch {
                    uploading = true
                    hint = null
                    try {
                        val picked = pickImage()
                        if (picked != null) {
                            // 上层已经把这个 lambda 绑到预览上限（长边 ≤2048、≤400KB），这里只传字节。
                            val preview = withContext(Dispatchers.Default) { compressImage(picked) }
                            val bitmap = preview?.let { bytes ->
                                runCatching { bytes.decodeToImageBitmap() }.getOrNull()
                            }
                            if (bitmap == null) {
                                // 预览都压不出来：要么字节不是图，要么大到连 400KB 都收不住。
                                hint = pfImageBad
                            } else {
                                // 交给裁剪框；上传在它按「确定」之后才开始。
                                cropTarget = AvatarCropSource(source = picked, preview = bitmap)
                            }
                        }
                    } finally {
                        // 选图被取消（页面走了、相册被杀）也要放开闸门，否则这个钮再也点不动。
                        uploading = false
                    }
                }
            }
        }
    }

    // 相册照片裁剪后再压缩；预设图已经是合适尺寸的 JPEG。两者最后都保存到自己的公开头像地址。
    fun saveAvatar(prepare: suspend () -> ByteArray?) {
        if (uploading) return
        val who = owner.trim()
        if (who.isEmpty()) {
            hint = pfIdentityPending
            return
        }
        uploading = true
        hint = null
        scope.launch {
            try {
                val ready = prepare()
                if (ready == null || ready.size !in 1..ImageBed.AVATAR_MAX_BYTES) {
                    hint = pfCompressFailed
                } else {
                    val repo = repository
                    val url = repo?.uploadAvatar(who, ready)
                    if (url == null) {
                        hint = repo?.lastError?.takeIf { it.isNotBlank() }
                            ?: txtAvatarFailed
                    } else {
                        // 头像是覆盖式上传，直链不会变：把刚上传的字节解出来盖掉缓存里那一格，
                        // 否则页面会立刻画出缓存中的旧头像，看起来像没换成功。
                        runCatching { ready.decodeToImageBitmap() }.getOrNull()
                            ?.let { bitmap -> cacheAvatarBytes(url, bitmap, ready) }
                        shownAvatar = url
                        avatarVersion += 1
                        onAvatarSaved(url)
                        // 后端也记一笔「设过头像」：清应用数据丢直链后还能读回来，这道闸才真正靠它。
                        repo?.markAvatar()
                    }
                }
            } finally {
                uploading = false
            }
        }
    }

    if (showAvatarPicker) {
        ProfileAvatarPicker(
            onDismiss = { showAvatarPicker = false },
            onUsePreset = { bytes ->
                showAvatarPicker = false
                saveAvatar { bytes }
            },
            onPickPhoto = {
                showAvatarPicker = false
                pickAvatarPhoto()
            },
        )
    }

    // 裁剪框：确定之后才真正压图、上传。
    cropTarget?.let { target ->
        AvatarCropDialog(
            bitmap = target.preview,
            onDismiss = { cropTarget = null },
            onConfirm = { crop ->
                cropTarget = null
                saveAvatar { withContext(Dispatchers.Default) { compressAvatar(target.source, crop) } }
            },
        )
    }

    // 头像大图：既然这一页的头像就是自己的照片，点开看一眼大图比"再看一眼 96dp 的圆"有用得多。
    photoPreview?.let { photo ->
        AvatarViewerDialog(bitmap = photo, name = shownName, onDismiss = { photoPreview = null })
    }

    Scaffold(
        topBar = { ScreenTopBar(onNavigateBack = onNavigateBack, title = stringResource(Res.string.pf_title)) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            // 头像在最上面，点右下角那支笔换一张。
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AvatarWithBadge(
                    name = shownName,
                    url = shownAvatar,
                    version = avatarVersion,
                    uploading = uploading,
                    onChangeAvatar = {
                        if (owner.isBlank()) hint = pfIdentityPending else showAvatarPicker = true
                    },
                    onPhotoClick = { photoPreview = it },
                )
            }

            // 一行实话：压不下来、传不上去、没身份号，都在这里说，说完不再堆第二句。
            val line = hint
            if (line != null) {
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp),
                )
            }

            // 设备标识不可用（空、全零、全 F）：这台机器的身份只靠一份能被删掉的文件，
            // 而且很可能已经和别人共用过号。只在「不可用 + 还没设密码」时顶这一句。
            if (!deviceKeyStable && !recoveryCodeSet) {
                Text(
                    text = stringResource(Res.string.pf_recovery_need),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                        .clickable { showRecovery = true },
                )
            }

            Spacer(Modifier.height(10.dp))

            // 两样没设完就发不了言：把这条规则和缺口摆在这里，别让人到评论区才发现发不出去。
            if (!setupGate.ready) {                Text(
                    text = setupGate.prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(6.dp))
            }

            SettingsGroup {
                SettingsItem(
                    title = stringResource(Res.string.pf_name_label),
                    description = when {
                        unnamed -> stringResource(Res.string.pf_name_hint_new, shownName)
                        else -> stringResource(Res.string.pf_name_hint)
                    },
                    onClick = { showRename = true },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = shownName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 150.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            SettingsChevron()
                        }
                    },
                )
                SettingsItem(
                    title = stringResource(Res.string.pf_bio_label),
                    description = shownBio.ifBlank { stringResource(Res.string.up_empty_bio) },
                    divider = true,
                    onClick = { showBio = true },
                    trailing = { SettingsChevron() },
                )
                SettingsItem(
                    title = stringResource(Res.string.pf_email_label),
                    description = stringResource(Res.string.pf_email_desc),
                    divider = true,
                    onClick = {
                        when {
                            emailLoading -> Unit
                            emailFailed -> {
                                emailReload += 1
                            }
                            else -> showEmail = true
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    emailLoading -> stringResource(Res.string.pf_email_loading)
                                    emailFailed -> stringResource(Res.string.pf_email_load_failed)
                                    boundEmail.isNotBlank() -> boundEmail
                                    else -> stringResource(Res.string.pf_email_unbound)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    emailFailed -> MaterialTheme.colorScheme.error
                                    boundEmail.isNotBlank() && !emailLoading -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 150.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            SettingsChevron()
                        }
                    },
                )
                SettingsItem(
                    title = stringResource(Res.string.pf_id_label),
                    description = stringResource(Res.string.pf_id_desc),
                    divider = true,
                    trailing = {
                        Text(
                            text = identityTag.ifEmpty { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                // 恢复码：token 跟设备文件一起丢时唯一还能认回这个号的东西，所以摆在身份号正下方。
                SettingsItem(
                    title = stringResource(Res.string.pf_recovery_label),
                    description = stringResource(Res.string.pf_recovery_desc),
                    divider = false,
                    onClick = { showRecovery = true },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (recoveryCodeSet) recoverySetText else recoveryUnsetText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (recoveryCodeSet) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 120.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            SettingsChevron()
                        }
                    },
                )
                // 设备：把 ANDROID_ID 直接摆在页面上，不用开弹窗也能看（它就是设备键的来源）。
                SettingsItem(
                    title = stringResource(Res.string.pf_device_label),
                    description = stringResource(Res.string.pf_device_desc),
                    divider = false,
                    trailing = {
                        Text(
                            text = androidId.ifBlank { deviceIdNone },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp),
                        )
                    },
                )
            }

            emailNotice?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp),
                )
            }

            // 这两行只在拿到数字时出现：拿不到就整组不画，不摆两个"—"。
            if (planCount != null || commentCount != null) {
                Spacer(Modifier.height(12.dp))
                SettingsGroup(title = stringResource(Res.string.pf_group_left)) {
                    if (planCount != null) {
                        SettingsItem(
                            title = stringResource(Res.string.pf_plans),
                            description = stringResource(Res.string.pf_plans_desc),
                            divider = commentCount != null,
                            trailing = { CountText(planCount) },
                        )
                    }
                    if (commentCount != null) {
                        SettingsItem(
                            title = stringResource(Res.string.pf_comments),
                            description = stringResource(Res.string.pf_comments_desc),
                            divider = false,
                            trailing = { CountText(commentCount) },
                        )
                    }
                }
            }
        }
    }
}

/** 一个计数：数字大一点，单位在描述里，所以这里只有数字。 */
@Composable
private fun CountText(value: Int) {
    Text(
        text = value.toString(),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * 大头像 + 右下角那支笔。
 *
 * 上传中：头像半透明、上面盖一个转圈、笔收起来（不收起来就是一个能连点的钮）。
 * 其余时间笔一直在——它是这一页唯一的"换"入口，藏起来就等于没有。
 *
 * [version] 只当 `key()` 用：直链不变时（覆盖式上传）靠它把 [UserAvatar] 重建成"再读一次缓存"。
 */
@Composable
private fun AvatarWithBadge(
    name: String,
    url: String,
    version: Int,
    uploading: Boolean,
    onChangeAvatar: () -> Unit,
    /** 点了照片本身：打开全屏预览。换头像仍然是右下角那支笔，两者不抢同一个热区。 */
    onPhotoClick: (ImageBitmap) -> Unit,
) {
    Box(
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(AvatarSize)
                .alpha(if (uploading) 0.4f else 1f),
            contentAlignment = Alignment.Center,
        ) {
            key(version) {
                UserAvatar(
                    name = name,
                    url = url,
                    size = AvatarSize,
                    // 上传中不给点：那时屏幕上是旧图 + 转圈，点开看到的是上一张。
                    onPhotoClick = if (uploading) null else onPhotoClick,
                )
            }
            if (uploading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(UploadSpinnerSize),
                    strokeWidth = 2.5.dp,
                )
            }
        }
        if (!uploading) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(BadgeSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onChangeAvatar),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(Res.string.pf_change_avatar),
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 改名：和「我的」页原来那个一样——一个输入框、取消/确定，长度卡在 [MAX_NAME_LENGTH]。
 *
 * 保存交给上层（`SettingsViewModel.saveUserName`），这一页只负责输入。
 */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(current) }
    val save = { onSave(value.trim()) }
    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.profile_name_title),
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = save) { Text(stringResource(Res.string.ok)) }
        },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.length <= MAX_NAME_LENGTH) value = it },
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(10.dp),
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(Res.string.profile_name_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmailDialog(
    current: String,
    store: UserEmailStore?,
    onDismiss: () -> Unit,
    onBindSuccess: (String) -> Unit,
    onLogin: suspend (String, String) -> UserEmailLoginResult,
    onLoginSuccess: (String) -> Unit,
) {
    val initialMode = if (current.isBlank()) "bind" else "login"
    var mode by rememberSaveable(current) { mutableStateOf(initialMode) }
    var email by rememberSaveable(current) { mutableStateOf(current) }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordAgain by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var passwordAgainVisible by rememberSaveable { mutableStateOf(false) }
    var codeSentFor by rememberSaveable { mutableStateOf("") }
    var cooldown by rememberSaveable { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val invalidEmail = stringResource(Res.string.pf_email_invalid)
    val passwordMismatch = stringResource(Res.string.pf_email_password_mismatch)
    val errorCode = stringResource(Res.string.pf_email_error_code)
    val errorExpired = stringResource(Res.string.pf_email_error_expired)
    val errorTaken = stringResource(Res.string.pf_email_error_taken)
    val errorUnauthorized = stringResource(Res.string.pf_email_error_unauthorized)
    val errorNetwork = stringResource(Res.string.pf_email_error_network)
    val errorRequest = stringResource(Res.string.pf_email_error_request)
    val errorMail = stringResource(Res.string.pf_email_error_mail)
    val errorCredentials = stringResource(Res.string.pf_email_error_credentials)
    val errorRate = stringResource(Res.string.pf_email_error_rate)
    val errorPassword = stringResource(Res.string.pf_email_error_password)
    val errorSave = stringResource(Res.string.pf_email_error_save)
    val errorPasswordHash = stringResource(Res.string.pf_email_error_password_hash)
    val errorUnavailable = stringResource(Res.string.pf_email_error_unavailable)
    val resendWait = stringResource(Res.string.pf_email_resend_wait)
    val sendCodeText = stringResource(Res.string.pf_email_send_code)
    val bindText = stringResource(Res.string.pf_email_bind)
    val loginText = stringResource(Res.string.pf_email_login)
    val recoverText = stringResource(Res.string.pf_email_recover)
    val submitBind = stringResource(Res.string.pf_email_submit_bind)
    val submitLogin = stringResource(Res.string.pf_email_submit_login)
    val submitRecover = stringResource(Res.string.pf_email_submit_recover)
    val recoveryDone = stringResource(Res.string.pf_email_recovery_done)
    val codeSentTo = stringResource(Res.string.pf_email_code_sent_to)
    val modeHint = when (mode) {
        "bind" -> stringResource(Res.string.pf_email_bind_hint)
        "recover" -> stringResource(Res.string.pf_email_recover_hint)
        else -> stringResource(Res.string.pf_email_login_hint)
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
        cursorColor = MaterialTheme.colorScheme.primary,
    )

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1_000L)
            cooldown -= 1
        }
    }

    fun errorText(error: String): String = when (error) {
        "invalid_code" -> errorCode
        "code_expired", "too_many_attempts" -> errorExpired
        "email_taken" -> errorTaken
        "conflict" -> errorTaken
        "unauthorized", "identity_unavailable" -> errorUnauthorized
        "network_error" -> errorNetwork
        "email_delivery_failed" -> errorMail
        "invalid_request", "request_failed" -> errorRequest
        "database_write_failed" -> errorSave
        "password_hash_failed" -> errorPasswordHash
        "invalid_credentials" -> errorCredentials
        "rate_limited" -> errorRate
        "password_too_short" -> errorPassword
        else -> errorUnavailable
    }

    fun sendCode(purpose: String) {
        val cleanEmail = email.trim()
        if (!EMAIL_PATTERN.matches(cleanEmail)) {
            message = invalidEmail
            return
        }
        if (busy || cooldown > 0) return
        scope.launch {
            busy = true
            message = null
            val result = runCatching { store?.requestCode(cleanEmail, purpose) }
                .getOrNull() ?: UserEmailActionResult("service_unavailable")
            busy = false
            if (result.success) {
                codeSentFor = "$purpose:${cleanEmail.lowercase()}"
                cooldown = 60
                message = null
            } else {
                message = errorText(result.error)
            }
        }
    }

    fun submit() {
        val cleanEmail = email.trim()
        if (!EMAIL_PATTERN.matches(cleanEmail)) {
            message = invalidEmail
            return
        }
        if (busy) return
        when (mode) {
            "login" -> {
                if (password.isBlank()) {
                    message = errorCredentials
                    return
                }
                scope.launch {
                    busy = true
                    message = null
                    val result = runCatching { onLogin(cleanEmail, password) }
                        .getOrElse { UserEmailLoginResult(error = "service_unavailable") }
                    busy = false
                    if (result.success) onLoginSuccess(cleanEmail.lowercase()) else message = errorText(result.error)
                }
            }
            "bind", "recover" -> {
                val purpose = if (mode == "bind") "bind" else "recovery"
                if (codeSentFor != "$purpose:${cleanEmail.lowercase()}" || !Regex("^\\d{6}$").matches(code.trim())) {
                    message = errorExpired
                    return
                }
                if (password.length < 8 || password.length > 128) {
                    message = errorPassword
                    return
                }
                if (password != passwordAgain) {
                    message = passwordMismatch
                    return
                }
                scope.launch {
                    busy = true
                    message = null
                    val result = runCatching {
                        if (mode == "bind") store?.bind(cleanEmail, code.trim(), password)
                        else store?.recover(cleanEmail, code.trim(), password)
                    }.getOrNull() ?: UserEmailActionResult("service_unavailable")
                    busy = false
                    if (result.success) {
                        if (mode == "bind") onBindSuccess(cleanEmail.lowercase())
                        else {
                            mode = "login"
                            code = ""
                            password = ""
                            passwordAgain = ""
                            passwordVisible = false
                            passwordAgainVisible = false
                            codeSentFor = ""
                            message = recoveryDone
                        }
                    } else {
                        message = errorText(result.error)
                    }
                }
            }
        }
    }

    BasicAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.38f))
                    .clickable(onClick = { if (!busy) onDismiss() }),
            )
            AnimatedVisibility(
                visible = true,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 760.dp)
                        .fillMaxHeight(0.92f),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(42.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AlternateEmail,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(13.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.pf_email_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(Res.string.pf_email_intro),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(stringResource(Res.string.cancel))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(4.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                ) {
                        EmailModeTab(bindText, mode == "bind", modifier = Modifier.weight(1f)) {
                            if (!busy && mode != "bind") {
                                mode = "bind"
                                code = ""
                                password = ""
                                passwordAgain = ""
                                passwordVisible = false
                                passwordAgainVisible = false
                                codeSentFor = ""
                                message = null
                            }
                        }
                        EmailModeTab(loginText, mode == "login", modifier = Modifier.weight(1f)) {
                            if (!busy && mode != "login") {
                                mode = "login"
                                code = ""
                                password = ""
                                passwordAgain = ""
                                passwordVisible = false
                                passwordAgainVisible = false
                                codeSentFor = ""
                                message = null
                            }
                        }
                        EmailModeTab(recoverText, mode == "recover", modifier = Modifier.weight(1f)) {
                            if (!busy && mode != "recover") {
                                mode = "recover"
                                code = ""
                                password = ""
                                passwordAgain = ""
                                passwordVisible = false
                                passwordAgainVisible = false
                                codeSentFor = ""
                                message = null
                            }
                        }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                ) {
                    Text(
                        text = modeHint,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        if (it.length <= 254) {
                            if (!it.trim().equals(email.trim(), ignoreCase = true)) {
                                codeSentFor = ""
                                code = ""
                                cooldown = 0
                            }
                            email = it
                            message = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.pf_email_label)) },
                    placeholder = { Text(stringResource(Res.string.pf_email_hint)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.AlternateEmail,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )

                if (mode != "login") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) code = it },
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodyMedium,
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            label = { Text(stringResource(Res.string.pf_email_code_label)) },
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { sendCode(if (mode == "bind") "bind" else "recovery") },
                            enabled = !busy && cooldown == 0 && EMAIL_PATTERN.matches(email.trim()),
                            modifier = Modifier.height(56.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Text(
                                text = if (cooldown > 0) "$resendWait ${cooldown}s" else sendCodeText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (codeSentFor == "${if (mode == "bind") "bind" else "recovery"}:${email.trim().lowercase()}") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "$codeSentTo ${email.trim()}",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= 128) password = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.pf_email_password_label)) },
                    placeholder = { Text(stringResource(Res.string.pf_email_password_hint)) },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(
                                    if (passwordVisible) Res.string.pf_email_hide_password else Res.string.pf_email_show_password,
                                ),
                            )
                        }
                    },
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (mode == "login") ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )

                if (mode != "login") {
                    OutlinedTextField(
                        value = passwordAgain,
                        onValueChange = { if (it.length <= 128) passwordAgain = it },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(16.dp),
                        singleLine = true,
                        label = { Text(stringResource(Res.string.pf_email_password_again)) },
                        visualTransformation = if (passwordAgainVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordAgainVisible = !passwordAgainVisible }) {
                                Icon(
                                    imageVector = if (passwordAgainVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(
                                        if (passwordAgainVisible) Res.string.pf_email_hide_password else Res.string.pf_email_show_password,
                                    ),
                                )
                            }
                        },
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                    )
                }

                message?.let { line ->
                    val positive = line == recoveryDone
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = if (positive) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f)
                        },
                    ) {
                        Text(
                            text = line,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (positive) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }

                Button(
                    onClick = { submit() },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(when (mode) { "bind" -> submitBind; "recover" -> submitRecover; else -> submitLogin })
                }
            }
        }
    }
}
}
}

@Composable
private fun EmailModeTab(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(13.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 2.dp else 0.dp,
    ) {
        Text(
            text = label,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 11.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 改简介：一个多行输入框，预填当前简介，保存走 [SocialRepository.setBio]。
 * 成功就关窗（列表里的简介立刻换掉）；失败把原因留在框里、不关窗——常见是没网，让人重试。
 */
@Composable
private fun BioDialog(current: String, onDismiss: () -> Unit, onSave: suspend (String) -> Boolean) {
    var value by remember { mutableStateOf(current) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val failed = stringResource(Res.string.up_bio_failed)
    val saving = stringResource(Res.string.up_saving)

    fun submit() {
        if (busy) return
        scope.launch {
            busy = true
            message = null
            val ok = runCatching { onSave(value.trim()) }.getOrDefault(false)
            busy = false
            if (ok) onDismiss() else message = failed
        }
    }

    CantaDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = stringResource(Res.string.up_edit_bio),
        buttons = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = { submit() }, enabled = !busy) {
                Text(if (busy) saving else stringResource(Res.string.save))
            }
        },
    ) {
        Column {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= 200) value = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(10.dp),
                minLines = 3,
                maxLines = 6,
                placeholder = {
                    Text(
                        text = stringResource(Res.string.up_bio_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
            )
            message?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
