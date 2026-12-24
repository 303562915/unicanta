package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.BuildFlags
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.DeviceUser
import io.github.samolego.canta.core.PrivilegeChoice
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.advanced_settings
import io.github.samolego.canta.generated.resources.allow_unsafe_selections
import io.github.samolego.canta.generated.resources.auto_freeze_google
import io.github.samolego.canta.generated.resources.auto_update_bloat_list
import io.github.samolego.canta.generated.resources.bloat_list_url
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.commits_url
import io.github.samolego.canta.generated.resources.confirm_uninstall
import io.github.samolego.canta.generated.resources.device_user
import io.github.samolego.canta.generated.resources.settings_group_authorization
import io.github.samolego.canta.generated.resources.fake_community_scores
import io.github.samolego.canta.generated.resources.hide_success_dialog
import io.github.samolego.canta.generated.resources.language_system
import io.github.samolego.canta.generated.resources.lp_credential_required
import io.github.samolego.canta.generated.resources.lp_credential_wrong
import io.github.samolego.canta.generated.resources.lp_confirm
import io.github.samolego.canta.generated.resources.lp_confirm_change
import io.github.samolego.canta.generated.resources.lp_confirm_disable
import io.github.samolego.canta.generated.resources.lp_hidden_entry_tap_count
import io.github.samolego.canta.generated.resources.lp_hidden_entry_text
import io.github.samolego.canta.generated.resources.lp_old_password
import io.github.samolego.canta.generated.resources.lp_relock_delay
import io.github.samolego.canta.generated.resources.lp_relock_now
import io.github.samolego.canta.generated.resources.lp_seconds
import io.github.samolego.canta.generated.resources.lp_tap_count_error
import io.github.samolego.canta.generated.resources.lp_verify_current
import io.github.samolego.canta.generated.resources.privilege_state_not_authorized
import io.github.samolego.canta.generated.resources.require_auth_setting
import io.github.samolego.canta.generated.resources.require_auth_setting_desc
import io.github.samolego.canta.generated.resources.dock_ball_motion_title
import io.github.samolego.canta.generated.resources.dock_ball_motion_desc
import io.github.samolego.canta.generated.resources.settings
import io.github.samolego.canta.generated.resources.settings_group_theme
import io.github.samolego.canta.generated.resources.settings_group_language
import io.github.samolego.canta.generated.resources.settings_privilege_dhizuku
import io.github.samolego.canta.generated.resources.settings_privilege_root
import io.github.samolego.canta.generated.resources.settings_privilege_shizuku_short
import io.github.samolego.canta.generated.resources.theme_mode_auto
import io.github.samolego.canta.generated.resources.theme_mode_dark
import io.github.samolego.canta.generated.resources.theme_mode_light
import io.github.samolego.canta.generated.resources.theme_mode_system
import io.github.samolego.canta.ui.component.AppBarSlotsCard
import io.github.samolego.canta.ui.component.AppCardCorner
import io.github.samolego.canta.ui.component.AppCardInset
import io.github.samolego.canta.ui.component.AppCardRowGap
import io.github.samolego.canta.ui.component.AppCardPair
import io.github.samolego.canta.ui.component.AppLinkCard
import io.github.samolego.canta.ui.component.AppLinkTile
import io.github.samolego.canta.ui.component.AppToggleTile
import io.github.samolego.canta.ui.component.AppToggleCard
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.ExpandIcon
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.SettingsTextItem
import io.github.samolego.canta.ui.component.SwitchSettingsItem
import io.github.samolego.canta.ui.dialog.LaunchGateDialog
import io.github.samolego.canta.ui.fl.FlAccent
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlThemeMode
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.lock.LaunchPassword
import io.github.samolego.canta.ui.lock.LaunchPattern
import io.github.samolego.canta.ui.lock.LaunchUnlockMode
import io.github.samolego.canta.ui.lock.launchGateOf
import io.github.samolego.canta.ui.lock.launchUnlockConfigOf
import io.github.samolego.canta.ui.locale.AppLanguageOptions
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.st_detail
import io.github.samolego.canta.generated.resources.st_gate
import io.github.samolego.canta.generated.resources.st_gate_on
import io.github.samolego.canta.generated.resources.st_images
import io.github.samolego.canta.generated.resources.st_learning_info_body
import io.github.samolego.canta.generated.resources.st_learning_info_title
import io.github.samolego.canta.generated.resources.st_learning_mode
import io.github.samolego.canta.generated.resources.st_learning_mode_sub
import io.github.samolego.canta.generated.resources.st_learning_hidden_guide
import io.github.samolego.canta.generated.resources.st_learning_return_guide
import io.github.samolego.canta.generated.resources.st_learning_privacy_scope_title
import io.github.samolego.canta.generated.resources.st_learning_privacy_scope_body
import io.github.samolego.canta.generated.resources.st_privacy_entry
import io.github.samolego.canta.generated.resources.st_privacy_entry_sub
import io.github.samolego.canta.generated.resources.st_records
import io.github.samolego.canta.generated.resources.st_show_disabled
import io.github.samolego.canta.generated.resources.st_show_disabled_sub
import io.github.samolego.canta.generated.resources.st_unlock_biometric
import io.github.samolego.canta.generated.resources.st_unlock_biometric_ready
import io.github.samolego.canta.generated.resources.st_unlock_bad_password
import io.github.samolego.canta.generated.resources.st_unlock_bad_pattern
import io.github.samolego.canta.generated.resources.st_unlock_confirm
import io.github.samolego.canta.generated.resources.st_unlock_legacy
import io.github.samolego.canta.generated.resources.st_unlock_mismatch
import io.github.samolego.canta.generated.resources.st_unlock_mode
import io.github.samolego.canta.generated.resources.st_unlock_password
import io.github.samolego.canta.generated.resources.st_unlock_password_hint
import io.github.samolego.canta.generated.resources.st_unlock_pattern
import io.github.samolego.canta.generated.resources.st_unlock_pattern_hint
import io.github.samolego.canta.generated.resources.st_unlock_save

/**
 * 「设置」页：从「我的」页进来，摆的是那些不常改、但总要能改到的开关。
 *
 * 布局沿用关于页的卡片流——一张卡一个决定，比一张长表读得快；权限、多用户、主题、
 * 底栏槽位和启动锁这些原本散在设置页与关于页两头的东西，在这里合成一页。
 *
 * 「应用推荐」与「机场」两整页的入口**不在这一页**：它们在「我的」页（见 `MineScreen`），
 * 和商城挨着——那是"去哪儿逛"，不是"怎么改应用"。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun SettingsScreen(
    platform: CantaPlatform,
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    /** 打开主题页：配色与深浅色在那页里选，这里只写当前值。 */
    onOpenTheme: () -> Unit = {},
    /** 打开备份与恢复页：导出、导入应用备份，还原已移除的应用（见 [DeletionListScreen]）。 */
    onOpenDeletionList: () -> Unit = {},
    /**
     * 现在实际生效的是哪一种特权运行时，以及走到哪一步。读 handler 而不是记着：
     * 昨天能 root、今天丢了的手机，得在这一页说清楚。
     */
    privilegeKind: PrivilegeKind = PrivilegeKind.NONE,
    /**
     * 这台手机可走的路由，由 handler 报出。页面上不用它（选择器自己有），
     * 保留是为了调用方接线口径一致。
     */
    privilegeChoices: List<PrivilegeChoice> = emptyList(),
    /** 打开选择器，让用户手选 root 或 Stellar/Shizuku。 */
    onOpenPrivilegeChooser: () -> Unit = {},
    deviceUsers: List<DeviceUser> = emptyList(),
    selectedUserId: Int? = null,
    onUserSelected: (Int) -> Unit = {},
    fakeScores: Boolean = false,
    onFakeScoresChange: (Boolean) -> Unit = {},
) {
    val autoUpdateBloatList by settingsViewModel.autoUpdateBloatList.collectAsStateWithLifecycle()
    val confirmBeforeUninstall by settingsViewModel.confirmBeforeUninstall.collectAsStateWithLifecycle()
    val allowUnsafe by settingsViewModel.allowUnsafeUninstalls.collectAsStateWithLifecycle()
    val hideSuccessDialog by settingsViewModel.hideSuccessDialog.collectAsStateWithLifecycle()
    // 锁屏自动冻结 Google 服务组：开关同时负责起停那个前台服务。
    val autoFreezeGoogle by settingsViewModel.autoFreezeGoogle.collectAsStateWithLifecycle()
    // 存的是「点一下弹小窗」，所以下面那个开关读的是它的反；见 AppSettingsProto.appTapOpensDialog。
    val appTapOpensDialog by settingsViewModel.appTapOpensDialog.collectAsStateWithLifecycle()
    val authEnabled by settingsViewModel.authEnabled.collectAsStateWithLifecycle()
    val bloatListUrl by settingsViewModel.bloatListUrl.collectAsStateWithLifecycle()
    val commitsUrl by settingsViewModel.commitsUrl.collectAsStateWithLifecycle()
    val showTweaksTab by settingsViewModel.showTweaksTab.collectAsStateWithLifecycle()
    val showPostsTab by settingsViewModel.showPostsTab.collectAsStateWithLifecycle()
    val bottomBarOrder by settingsViewModel.bottomBarOrder.collectAsStateWithLifecycle()
    val dockBallMotionEnabled by settingsViewModel.dockBallMotionEnabled.collectAsStateWithLifecycle()
    // 商城那一格不再有开关：它从底栏挪到了这一页（见下面的「商城」那一行），
    // 存着的 `showStoreTab` 因此没有读者，字段留着不动。
    val themeAccent by settingsViewModel.themeAccent.collectAsStateWithLifecycle()
    val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    /** 手动挑的界面语言（BCP-47 标签）；空串 = 跟随系统。 */
    val appLanguage by settingsViewModel.appLanguage.collectAsStateWithLifecycle()
    val learningModeEnabled by settingsViewModel.learningModeEnabled.collectAsStateWithLifecycle()
    val privacyEntryEnabled by settingsViewModel.privacyEntryEnabled.collectAsStateWithLifecycle()
    val hiddenEntryText by settingsViewModel.hiddenEntryText.collectAsStateWithLifecycle()
    val hiddenEntryTapCount by settingsViewModel.hiddenEntryTapCount.collectAsStateWithLifecycle()
    val learningRelockDelaySeconds by settingsViewModel.learningRelockDelaySeconds.collectAsStateWithLifecycle()
    val showDevicePhoto by settingsViewModel.showDevicePhoto.collectAsStateWithLifecycle()
    /** 「已停用」那一页要不要也列出系统自动停用的包；出厂关。 */
    val showDisabledApps by settingsViewModel.showDisabledApps.collectAsStateWithLifecycle()

    // 启动锁，按库里的值摊开。认不出的题加一个真日期的组合也按「未设置」显示，
    // 免得关锁的那一页自己先被一个没人答得出的问题挡住。
    val lockQuestion by settingsViewModel.launchQuestion.collectAsStateWithLifecycle()
    val lockAnswer by settingsViewModel.launchAnswer.collectAsStateWithLifecycle()
    val activeGate = lockQuestion?.let { question ->
        lockAnswer?.let { answer -> launchGateOf(question, answer) }
    }
    val unlockMode by settingsViewModel.launchUnlockMode.collectAsStateWithLifecycle()
    val launchPattern by settingsViewModel.launchPattern.collectAsStateWithLifecycle()
    val launchPasswordVerifier by settingsViewModel.launchPasswordVerifier.collectAsStateWithLifecycle()
    val unlockConfig = launchUnlockConfigOf(unlockMode, launchPattern, launchPasswordVerifier)
    var gateDialogShown by remember { mutableStateOf(false) }
    var unlockDialogShown by remember { mutableStateOf(false) }
    var privacyDialogShown by remember { mutableStateOf(false) }
    var privacyCredentialAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var privacyConfirmDisable by remember { mutableStateOf(false) }
    var privacyChangeConfirm by remember { mutableStateOf(false) }
    var pendingUnlockSave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var privacyNotice by remember { mutableStateOf<String?>(null) }
    var unlockForPrivacy by remember { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    /** 语言选择框开着没有。 */
    var languageDialogShown by rememberSaveable { mutableStateOf(false) }

    val authRequiredTitle = stringResource(Res.string.require_auth_setting)
    val authRequiredSubtitle = stringResource(Res.string.require_auth_setting_desc)
    val privacyCredentialRequired = stringResource(Res.string.lp_credential_required)
    val privacyVerifyTitle = stringResource(Res.string.lp_verify_current)
    val privacyCredentialWrong = stringResource(Res.string.lp_credential_wrong)
    val privacyChangeTitle = stringResource(Res.string.lp_confirm_change)
    val privacyDisableTitle = stringResource(Res.string.lp_confirm_disable)
    val privacyTapCountError = stringResource(Res.string.lp_tap_count_error)
    val privacyRelockChoices = listOf(
        0 to stringResource(Res.string.lp_relock_now),
        30 to stringResource(Res.string.lp_seconds, 30),
        60 to stringResource(Res.string.lp_seconds, 60),
        300 to stringResource(Res.string.lp_seconds, 300),
    )
    val privilegeSource = stringResource(
        when (privilegeKind) {
            PrivilegeKind.ROOT -> Res.string.settings_privilege_root
            PrivilegeKind.SHIZUKU -> Res.string.settings_privilege_shizuku_short
            PrivilegeKind.DHIZUKU -> Res.string.settings_privilege_dhizuku
            PrivilegeKind.NONE -> Res.string.privilege_state_not_authorized
        },
    )
    val themeModeLabel = when (FlThemeMode.ofStored(themeMode)) {
        FlThemeMode.System -> stringResource(Res.string.theme_mode_system)
        FlThemeMode.Light -> stringResource(Res.string.theme_mode_light)
        FlThemeMode.Dark -> stringResource(Res.string.theme_mode_dark)
        FlThemeMode.Auto -> stringResource(Res.string.theme_mode_auto)
    }
    // 现在用的是哪门语言：清单里的原生写法（「简体中文」「English」）；空串或清单里没有的标签
    // 都算「跟随系统」——存的东西可能是手改过的设置文件，界面上不该出现一格看不懂的字符串。
    val languageSystemLabel = stringResource(Res.string.language_system)
    val languageLabel = AppLanguageOptions
        .firstOrNull { option -> option.tag == appLanguage }
        ?.name
        ?.ifBlank { languageSystemLabel }
        ?: languageSystemLabel

    Scaffold(
        topBar = {
            // 从「我的」页进来，所以顶栏带回退箭头。
            ScreenTopBar(
                title = stringResource(Res.string.settings),
                onNavigateBack = onNavigateBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 28.dp),
        ) {
            // 授权来源与设备用户并排，避免两行卡片占用过多设置页高度。
            AppCardPair {
                PrivilegeSourceCard(
                    title = stringResource(Res.string.settings_group_authorization),
                    source = privilegeSource,
                    onClick = onOpenPrivilegeChooser,
                )
                DeviceUserCard(
                    users = deviceUsers,
                    selectedId = selectedUserId,
                    onSelected = onUserSelected,
                )
            }
            // 前两个开关并排：标题都短，一上一行纯浪费高度。
            // 「更新应用名单」不放图标：不带图标那 28dp 正好够把「应用」两个字写全，
            // 免得和「关于」页那个 App 自身的自动更新混成一件东西。
            AppCardPair {
                AppToggleTile(
                    title = stringResource(Res.string.auto_update_bloat_list),
                    checked = autoUpdateBloatList,
                    onCheckedChange = settingsViewModel::saveAutoUpdateBloatList,
                )
                AppToggleTile(
                    glyph = FlGlyphs.warning,
                    title = stringResource(Res.string.confirm_uninstall),
                    checked = confirmBeforeUninstall,
                    onCheckedChange = settingsViewModel::saveConfirmBeforeUninstall,
                )
            }
            Spacer(Modifier.height(AppCardRowGap))
            // 主题与语言并排，一行两格：配色与深浅色在主题页里选，语言在这一格点开挑。
            //
            // 语言为什么要有自己的开关：Compose Resources 取的是手机报的语言，而不少 ROM 的语言列表
            // 只有「简体中文 / English」，系统被识别成英文的机器上界面就整页英文。挑完立刻按新语言
            // 重画（见 `CantaTheme` 的 appLocale），不必去改系统设置、也不用重启应用。
            AppCardPair {
                AppLinkTile(
                    glyph = FlGlyphs.settings,
                    title = stringResource(Res.string.settings_group_theme),
                    subtitle = "${FlAccent.ofArgb(themeAccent).label} · $themeModeLabel",
                    swatch = FlAccent.ofArgb(themeAccent).color,
                    onClick = onOpenTheme,
                )
                AppLinkTile(
                    glyph = FlGlyphs.resources,
                    title = stringResource(Res.string.settings_group_language),
                    subtitle = languageLabel,
                    onClick = { languageDialogShown = true },
                )
            }
            Spacer(Modifier.height(AppCardRowGap))

            // 底栏槽位都在同一行：工具 / 帖子点亮即启用；长按任一槽位可拖动排序。
            // 「应用推荐」「机场」不在这张卡里：它们已经整页搬出底栏，入口在「我的」页
            // （见 `MineScreen` 的 onOpenRecommendations / onOpenAirports）。
            // 商城也不在这张卡里：它的入口在「我的」页。
            AppBarSlotsCard(
                showTweaks = showTweaksTab,
                showPosts = showPostsTab,
                onToggleTweaks = settingsViewModel::saveShowTweaksTab,
                onTogglePosts = settingsViewModel::saveShowPostsTab,
                savedOrder = bottomBarOrder,
                onOrderChange = settingsViewModel::saveBottomBarOrder,
                motionEnabled = dockBallMotionEnabled,
                onMotionEnabledChange = settingsViewModel::saveDockBallMotionEnabled,
            )
            Spacer(Modifier.height(AppCardRowGap))

            // 商城不在这张卡里，也不在这一页：它的入口在「我的」页（和「我的方案」挨着），
            // 见 `MineScreen` 的 onOpenStore。

            // 安全页顶部的名字与机型照片：两者都是装饰，机型串有些人不想露在外面，
            // 所以合成一个开关，出厂关着。第二格是列表里点一个包去哪——都只有一行标题。
            AppCardPair {
                AppToggleTile(
                    glyph = FlGlyphs.iconTile,
                    title = stringResource(Res.string.st_images),
                    checked = showDevicePhoto,
                    onCheckedChange = settingsViewModel::saveShowDevicePhoto,
                )
                AppToggleTile(
                    glyph = FlGlyphs.appsList,
                    title = stringResource(Res.string.st_detail),
                    checked = !appTapOpensDialog,
                    onCheckedChange = { openPage ->
                        settingsViewModel.saveAppTapOpensDialog(!openPage)
                    },
                )
            }
            Spacer(Modifier.height(AppCardRowGap))

            // 「已停用」那一页的范围：默认只列自己动手停的（出厂），打开后连厂家预设停用的
            // 预装一起列出来。放在设置页而不是那一页的页首，是因为它是"这个列表怎么读"的偏好，
            // 不是每次进那一页都要改的东西。
            AppToggleCard(
                glyph = FlGlyphs.block,
                title = stringResource(Res.string.st_show_disabled),
                subtitle = stringResource(Res.string.st_show_disabled_sub),
                checked = showDisabledApps,
                onCheckedChange = settingsViewModel::saveShowDisabledApps,
            )
            Spacer(Modifier.height(AppCardRowGap))
            AppCardPair {
                AppToggleTile(
                    glyph = FlGlyphs.resources,
                    title = stringResource(Res.string.st_learning_mode),
                    subtitle = stringResource(Res.string.st_learning_mode_sub),
                    checked = learningModeEnabled,
                    onCheckedChange = { enabled ->
                        settingsViewModel.saveLearningModeEnabled(enabled)
                        if (!enabled) platform.scheduleLearningReminder(false, "")
                    },
                )
                AppToggleTile(
                    glyph = FlGlyphs.lock,
                    title = stringResource(Res.string.st_privacy_entry),
                    subtitle = stringResource(Res.string.st_privacy_entry_sub),
                    checked = privacyEntryEnabled,
                    onCheckedChange = { enabled ->
                        privacyNotice = null
                        if (enabled) {
                            if (!unlockConfig.isUsable || unlockConfig.mode == LaunchUnlockMode.Legacy) {
                                privacyNotice = privacyCredentialRequired
                                unlockForPrivacy = true
                                unlockDialogShown = true
                            } else {
                                settingsViewModel.savePrivacyEntryEnabled(true)
                            }
                        } else {
                            if (privacyEntryEnabled && unlockConfig.mode != LaunchUnlockMode.Legacy) {
                                privacyCredentialAction = { privacyConfirmDisable = true; privacyDialogShown = false }
                                privacyDialogShown = true
                            } else {
                                settingsViewModel.savePrivacyEntryEnabled(false)
                            }
                        }
                    },
                )
            }
            if (learningModeEnabled) {
                Spacer(Modifier.height(2.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppCardInset, vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.st_learning_info_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(Res.string.st_learning_info_body),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = stringResource(Res.string.st_learning_return_guide),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(
                                Res.string.st_learning_hidden_guide,
                                hiddenEntryText.ifBlank { "UniCanta" },
                                hiddenEntryTapCount.coerceIn(1, 20),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = stringResource(Res.string.st_learning_privacy_scope_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(Res.string.st_learning_privacy_scope_body),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (privacyNotice != null) {
                Text(
                    text = privacyNotice!!,
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = AppCardInset + 2.dp, vertical = 4.dp),
                )
            }
            if (privacyEntryEnabled) {
                SettingsGroup {
                    SettingsTextItem(
                        title = stringResource(Res.string.lp_hidden_entry_text),
                        storedValue = hiddenEntryText,
                        onCommit = settingsViewModel::saveHiddenEntryText,
                        keyboardType = KeyboardType.Text,
                    )
                    SettingsTextItem(
                        title = stringResource(Res.string.lp_hidden_entry_tap_count),
                        storedValue = hiddenEntryTapCount.toString(),
                        onCommit = { raw ->
                            val count = raw.toIntOrNull()
                            if (count != null && count in 1..20) {
                                settingsViewModel.saveHiddenEntryTapCount(count)
                                privacyNotice = null
                            } else {
                                privacyNotice = privacyTapCountError
                            }
                        },
                        keyboardType = KeyboardType.Number,
                    )
                    Column(modifier = Modifier.padding(horizontal = AppCardInset + 2.dp, vertical = 8.dp)) {
                        Text(
                            text = stringResource(Res.string.lp_relock_delay),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            privacyRelockChoices.forEach { (seconds, label) ->
                                OutlinedButton(
                                    onClick = { settingsViewModel.saveLearningRelockDelaySeconds(seconds) },
                                    enabled = learningRelockDelaySeconds != seconds,
                                ) { Text(label) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppCardRowGap))

            // 两个"别被人乱动"的入口并排：
            //  - 长辈锁：一道生日挡在开屏前，没设置之前是关着的；
            //  - 备份与恢复：可以备份、导入并还原删过的应用。
            // 都只写一行标题，所以一格一半。锁"已开启"那句话写不进去，单独摆在下面一行。
            AppCardPair {
                AppLinkTile(
                    glyph = FlGlyphs.lock,
                    title = stringResource(Res.string.st_gate),
                    onClick = { gateDialogShown = true },
                )
                AppLinkTile(
                    glyph = FlGlyphs.archive,
                    title = stringResource(Res.string.st_records),
                    onClick = onOpenDeletionList,
                )
            }
            Spacer(Modifier.height(2.dp))
            AppLinkCard(
                glyph = FlGlyphs.lock,
                title = stringResource(Res.string.st_unlock_mode),
                subtitle = stringResource(
                    when (unlockConfig.mode) {
                        LaunchUnlockMode.Pattern -> Res.string.st_unlock_pattern
                        LaunchUnlockMode.Password -> Res.string.st_unlock_password
                        LaunchUnlockMode.Biometric -> Res.string.st_unlock_biometric
                        LaunchUnlockMode.Legacy -> Res.string.st_unlock_legacy
                    },
                ),
                onClick = {
                    val mustVerifyOldCredential = privacyEntryEnabled ||
                        unlockConfig.mode == LaunchUnlockMode.Password ||
                        unlockConfig.mode == LaunchUnlockMode.Pattern
                    if (mustVerifyOldCredential && unlockConfig.mode != LaunchUnlockMode.Legacy) {
                        unlockForPrivacy = false
                        privacyCredentialAction = { unlockDialogShown = true; privacyDialogShown = false }
                        privacyDialogShown = true
                    } else {
                        unlockForPrivacy = false
                        unlockDialogShown = true
                    }
                },
            )
            // 生日那道锁设了什么，单独一行说清楚：并排的格子太窄，写不下「已开启 / 未设置」。
            if (activeGate != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(Res.string.st_gate_on, stringResource(activeGate.question.labelRes)),
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppCardInset + 2.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            // 需要身份认证：和上面那两件放在一起——都是"这台手机别被别人乱动"。
            // 它和「隐藏完成提示」并排：两个都只有一句标题，一上一行纯浪费高度。
            // 身份认证的解释在弹窗里（系统的指纹框自己会说），格子只留开关。
            AppCardPair {
                AppToggleTile(
                    title = stringResource(Res.string.require_auth_setting),
                    checked = authEnabled,
                    onCheckedChange = { enabled ->
                        platform.requireBiometric(title = authRequiredTitle, subtitle = authRequiredSubtitle) {
                            settingsViewModel.saveAuthEnabled(enabled)
                        }
                    },
                )
                AppToggleTile(
                    title = stringResource(Res.string.hide_success_dialog),
                    checked = hideSuccessDialog,
                    onCheckedChange = settingsViewModel::saveHideSuccessDialog,
                )
            }
            Spacer(Modifier.height(AppCardRowGap))

            // 高级设置：地址和危险开关收在折叠里，平时看不见，免得一页里全是需要读的句子。
            ExpandTriggerCard(
                glyph = FlGlyphs.tools,
                title = stringResource(Res.string.advanced_settings),
                expanded = advancedExpanded,
                onClick = { advancedExpanded = !advancedExpanded },
            )
            AnimatedVisibility(
                visible = advancedExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.padding(top = AppCardRowGap)) {
                    SettingsGroup {
                        SwitchSettingsItem(
                            title = stringResource(Res.string.allow_unsafe_selections),
                            checked = allowUnsafe,
                            onCheckedChange = settingsViewModel::saveAllowUnsafeUninstalls,
                        )
                        SwitchSettingsItem(
                            title = stringResource(Res.string.auto_freeze_google),
                            checked = autoFreezeGoogle,
                            onCheckedChange = { enabled ->
                                settingsViewModel.saveAutoFreezeGoogle(enabled)
                                // 设置只是"记下来"，真正挂着的那个前台服务要在这里起停。
                                platform.setGoogleAutoFreeze(enabled)
                            },
                        )
                        SettingsTextItem(
                            title = stringResource(Res.string.bloat_list_url),
                            keyboardType = KeyboardType.Uri,
                            storedValue = bloatListUrl,
                            onCommit = settingsViewModel::saveBloatListUrl,
                        )
                        SettingsTextItem(
                            title = stringResource(Res.string.commits_url),
                            keyboardType = KeyboardType.Uri,
                            storedValue = commitsUrl,
                            onCommit = settingsViewModel::saveCommitsUrl,
                            divider = false,
                        )
                    }
                }
            }

            // 调试包的开关：只在开发版里出现，正式包里这一整块不存在。
            if (BuildFlags.IS_DEBUG) {
                Spacer(Modifier.height(AppCardRowGap))
                AppToggleCard(
                    glyph = FlGlyphs.warning,
                    title = stringResource(Res.string.fake_community_scores),
                    checked = fakeScores,
                    onCheckedChange = onFakeScoresChange,
                )
            }
        }

        // 设置、换题、关锁都在这个对话框里完成；写进库之后，下次启动由锁屏页读回来。
        if (gateDialogShown) {
            LaunchGateDialog(
                existing = activeGate,
                onSave = { questionId, answer -> settingsViewModel.saveLaunchGate(questionId, answer) },
                onClear = { settingsViewModel.clearLaunchGate() },
                onDismiss = { gateDialogShown = false },
            )
        }

        if (unlockDialogShown) {
            LaunchUnlockDialog(
                currentMode = unlockConfig.mode,
                currentPattern = unlockConfig.pattern,
                allowLegacy = !privacyEntryEnabled && !unlockForPrivacy,
                onSave = { mode, pattern, verifier ->
                    val save = {
                        settingsViewModel.saveLaunchUnlockConfig(mode, pattern, verifier)
                        if (unlockForPrivacy && mode.isNotEmpty()) {
                            settingsViewModel.savePrivacyEntryEnabled(true)
                        }
                        unlockForPrivacy = false
                        privacyNotice = null
                    }
                    unlockDialogShown = false
                    if (privacyEntryEnabled || unlockForPrivacy) {
                        pendingUnlockSave = save
                        privacyChangeConfirm = true
                    } else {
                        save()
                    }
                },
                onDismiss = { unlockForPrivacy = false; unlockDialogShown = false },
            )
        }
        if (privacyDialogShown) {
            PrivacyCredentialDialog(
                platform = platform,
                mode = unlockConfig.mode,
                pattern = unlockConfig.pattern,
                passwordVerifier = unlockConfig.passwordVerifier,
                title = privacyVerifyTitle,
                wrongMessage = privacyCredentialWrong,
                onVerified = {
                    val action = privacyCredentialAction
                    privacyCredentialAction = null
                    action?.invoke()
                },
                onDismiss = { privacyDialogShown = false; privacyCredentialAction = null },
            )
        }
        if (privacyChangeConfirm) {
            CantaDialog(
                onDismissRequest = {
                    privacyChangeConfirm = false
                    pendingUnlockSave = null
                    unlockForPrivacy = false
                },
                title = privacyChangeTitle,
                buttons = {
                    TextButton(onClick = {
                        privacyChangeConfirm = false
                        pendingUnlockSave = null
                        unlockForPrivacy = false
                    }) { Text(stringResource(Res.string.cancel)) }
                    TextButton(onClick = {
                        val save = pendingUnlockSave
                        privacyChangeConfirm = false
                        pendingUnlockSave = null
                        save?.invoke()
                        unlockForPrivacy = false
                    }) { Text(stringResource(Res.string.lp_confirm)) }
                },
            ) { Text(privacyChangeTitle) }
        }
        if (privacyConfirmDisable) {
            CantaDialog(
                onDismissRequest = { privacyConfirmDisable = false },
                title = privacyDisableTitle,
                buttons = {
                    TextButton(onClick = { privacyConfirmDisable = false }) { Text(stringResource(Res.string.cancel)) }
                    TextButton(onClick = {
                        privacyConfirmDisable = false
                        settingsViewModel.savePrivacyEntryEnabled(false)
                    }) { Text(stringResource(Res.string.lp_confirm)) }
                },
            ) { Text(privacyDisableTitle) }
        }

        // 挑界面语言：选完立刻写进设置，`CantaTheme` 那一层会按新语言把整页重画一遍。
        if (languageDialogShown) {
            LanguagePickerDialog(
                selected = appLanguage,
                onPick = { tag ->
                    languageDialogShown = false
                    settingsViewModel.saveAppLanguage(tag)
                },
                onDismiss = { languageDialogShown = false },
            )
        }
    }
}

/**
 * 挑界面语言：一门一行，用这门语言自己的写法，当前那门右边一个勾。
 *
 * 四十门语言一屏放不下，所以借 [CantaDialog] 的 `scrollable`：标题、清单和取消钮一起滚，
 * 清单再长也不会被窗口裁掉一半。
 */
@Composable
private fun LaunchUnlockDialog(
    currentMode: LaunchUnlockMode,
    currentPattern: String,
    allowLegacy: Boolean,
    onSave: (mode: String, pattern: String, verifier: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by remember { mutableStateOf(currentMode) }
    var pattern by remember { mutableStateOf(currentPattern) }
    var patternConfirm by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordConfirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val badPattern = stringResource(Res.string.st_unlock_bad_pattern)
    val badPassword = stringResource(Res.string.st_unlock_bad_password)
    val mismatch = stringResource(Res.string.st_unlock_mismatch)
    val credentialRequired = stringResource(Res.string.lp_credential_required)

    val save = {
        error = null
        when (mode) {
            LaunchUnlockMode.Legacy -> {
                if (allowLegacy) onSave("", "", "") else error = credentialRequired
            }
            LaunchUnlockMode.Biometric -> {
                onSave(LaunchUnlockMode.Biometric.wire, "", "")
            }
            LaunchUnlockMode.Pattern -> {
                val normalized = LaunchPattern.normalize(pattern)
                val confirmed = LaunchPattern.normalize(patternConfirm)
                if (!LaunchPattern.isValid(normalized)) {
                    error = badPattern
                } else if (normalized != confirmed) {
                    error = mismatch
                } else {
                    onSave(LaunchUnlockMode.Pattern.wire, normalized, "")
                }
            }
            LaunchUnlockMode.Password -> {
                if (!LaunchPassword.isValid(password)) {
                    error = badPassword
                } else if (password != passwordConfirm) {
                    error = mismatch
                } else {
                    onSave(LaunchUnlockMode.Password.wire, "", LaunchPassword.hash(password))
                }
            }
        }
    }

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.st_unlock_mode),
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = save) { Text(stringResource(Res.string.st_unlock_save)) }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            listOf(
                LaunchUnlockMode.Legacy to stringResource(Res.string.st_unlock_legacy),
                LaunchUnlockMode.Pattern to stringResource(Res.string.st_unlock_pattern),
                LaunchUnlockMode.Password to stringResource(Res.string.st_unlock_password),
                LaunchUnlockMode.Biometric to stringResource(Res.string.st_unlock_biometric),
            ).filter { allowLegacy || it.first != LaunchUnlockMode.Legacy }.forEach { (choice, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { mode = choice; error = null }
                        .padding(horizontal = 6.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (mode == choice) {
                        FlGlyphIcon(glyph = FlGlyphs.check, size = 16.dp, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (mode == LaunchUnlockMode.Pattern) {
                Text(
                    text = stringResource(Res.string.st_unlock_pattern_hint),
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                )
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = LaunchPattern.normalize(it); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.st_unlock_pattern)) },
                )
                OutlinedTextField(
                    value = patternConfirm,
                    onValueChange = { patternConfirm = LaunchPattern.normalize(it); error = null },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.st_unlock_confirm)) },
                )
            }
            if (mode == LaunchUnlockMode.Password) {
                Text(
                    text = stringResource(Res.string.st_unlock_password_hint),
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text(stringResource(Res.string.st_unlock_password)) },
                )
                OutlinedTextField(
                    value = passwordConfirm,
                    onValueChange = { passwordConfirm = it; error = null },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text(stringResource(Res.string.st_unlock_confirm)) },
                )
            }
            if (mode == LaunchUnlockMode.Biometric) {
                Text(
                    text = stringResource(Res.string.st_unlock_biometric_ready),
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            error?.let {
                Text(
                    text = it,
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PrivacyCredentialDialog(
    platform: CantaPlatform,
    mode: LaunchUnlockMode,
    pattern: String,
    passwordVerifier: String,
    title: String,
    wrongMessage: String,
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by remember(mode, pattern) { mutableStateOf("") }
    var password by remember(mode, passwordVerifier) { mutableStateOf("") }
    var error by remember(mode, pattern, passwordVerifier) { mutableStateOf<String?>(null) }
    val expectedPattern = remember(pattern) { pattern.takeIf { LaunchPattern.isValid(it) } ?: "" }
    val badCredential = mode == LaunchUnlockMode.Legacy ||
        (mode == LaunchUnlockMode.Pattern && !LaunchPattern.isValid(expectedPattern)) ||
        (mode == LaunchUnlockMode.Password && !LaunchPassword.isValidVerifier(passwordVerifier))
    val verifyLabel = stringResource(Res.string.st_unlock_save)
    val biometricLabel = stringResource(Res.string.st_unlock_biometric)
    val oldPasswordLabel = stringResource(Res.string.lp_old_password)

    CantaDialog(
        onDismissRequest = onDismiss,
        title = title,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (badCredential) {
                Text(wrongMessage, color = MaterialTheme.colorScheme.error)
            } else {
                when (mode) {
                    LaunchUnlockMode.Pattern -> {
                        (0..2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (1..3).forEach { col ->
                                    val cell = (row * 3 + col).toString()
                                    OutlinedButton(
                                        onClick = {
                                            val next = typed + cell
                                            if (!expectedPattern.startsWith(next)) {
                                                typed = ""
                                                error = wrongMessage
                                            } else if (next.length == expectedPattern.length) {
                                                if (LaunchPattern.matches(next, expectedPattern)) {
                                                    onVerified()
                                                } else {
                                                    typed = ""
                                                    error = wrongMessage
                                                }
                                            } else {
                                                typed = next
                                                error = null
                                            }
                                        },
                                        enabled = cell !in typed,
                                        modifier = Modifier.width(64.dp).height(52.dp),
                                        contentPadding = PaddingValues(0.dp),
                                    ) { Text(cell) }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    LaunchUnlockMode.Password -> {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; error = null },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            label = { Text(oldPasswordLabel) },
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                if (LaunchPassword.matches(password, passwordVerifier)) {
                                    password = ""
                                    onVerified()
                                } else {
                                    password = ""
                                    error = wrongMessage
                                }
                            },
                            enabled = password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(verifyLabel) }
                    }
                    LaunchUnlockMode.Biometric -> {
                        if (platform.supportsSecureBiometricAuthentication) {
                            Button(
                                onClick = {
                                    platform.requireBiometric(title = title, subtitle = title) { onVerified() }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(biometricLabel) }
                        } else {
                            Text(wrongMessage, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    LaunchUnlockMode.Legacy -> Text(wrongMessage, color = MaterialTheme.colorScheme.error)
                }
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * 挑界面语言：一门一行，用这门语言自己的写法，当前那门右边一个勾。
 *
 * 四十门语言一屏放不下，所以借 [CantaDialog] 的 `scrollable`：标题、清单和取消钮一起滚，
 * 清单再长也不会被窗口裁掉一半。
 */
@Composable
private fun LanguagePickerDialog(
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_group_language),
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    ) {
        AppLanguageOptions.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPick(option.tag) }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = option.name.ifBlank { stringResource(Res.string.language_system) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (option.tag == selected) {
                    FlGlyphIcon(
                        glyph = FlGlyphs.check,
                        size = 16.dp,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.PrivilegeSourceCard(
    title: String,
    source: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = FlGlyphs.lock, size = 17.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(7.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = FlText.subheadline,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = source,
            style = FlText.caption1,
            color = scheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 多用户设备那一行：当前用户，外加一个下拉换人。
 *
 * 手写而不是用 [AppLinkCard]，因为右端要放的是「当前用户 + 菜单」而不是箭头；
 * 卡片几何与 [AppLinkCard] 逐项对齐，混在卡片流里看不出区别。
 */
@Composable
private fun RowScope.DeviceUserCard(
    users: List<DeviceUser>,
    selectedId: Int?,
    onSelected: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable { expanded = true }
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = FlGlyphs.profiles, size = 19.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.device_user),
                style = FlText.subheadline,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box {
            Text(
                text = users.firstOrNull { it.id == selectedId }?.label().orEmpty(),
                style = FlText.caption1,
                color = scheme.primary,
            )
        }
      }
      GlassDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          users.forEach { user ->
              DropdownMenuItem(
                  text = { Text(user.label()) },
                  onClick = {
                      expanded = false
                      if (user.id != selectedId) onSelected(user.id)
                  },
              )
          }
      }
    }
}

/**
 * 折叠区的触发行：[AppLinkCard] 的几何，右端换成展开/收起箭头，
 * 让人看得出这一行下面还有东西。
 */
@Composable
private fun ExpandTriggerCard(
    glyph: FlGlyph,
    title: String,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = 4.dp)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(11.dp))
        Text(
            text = title,
            style = FlText.subheadline,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ExpandIcon(expanded)
    }
}

/** "名字 (id)"，用户没起名字时就只写 id。 */
private fun DeviceUser.label() = if (name.isBlank()) "$id" else "$name ($id)"
