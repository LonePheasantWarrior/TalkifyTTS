package com.github.lonepheasantwarrior.talkify.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.UpdateCheckResult
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppPageTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.TelemetryController
import com.github.lonepheasantwarrior.talkify.infrastructure.app.update.UpdateChecker
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.ui.components.TelemetryScrollObserver
import com.github.lonepheasantwarrior.talkify.ui.feedback.AppSnackbarHost
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackTone
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.components.UpdateDialog
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.horizontalSafeArea
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandMark
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandTitle
import com.github.lonepheasantwarrior.talkify.ui.theme.fillContentWidth
import com.github.lonepheasantwarrior.talkify.ui.theme.sharedBrandBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class DonateChannel {
    WECHAT,
    ALIPAY
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AboutScreen(
    onBackClick: () -> Unit,
    versionName: String,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val messenger = LocalAppMessenger.current
    val windowLayout = LocalWindowLayout.current

    var showDonateSheet by remember { mutableStateOf(false) }
    var showDonateInstruction by remember { mutableStateOf<DonateChannel?>(null) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    // API 24-28 写入公共 Pictures 目录前需运行时申请旧存储权限；记住等待授权的渠道
    var pendingQrChannel by remember { mutableStateOf<DonateChannel?>(null) }

    val githubUrl = stringResource(R.string.about_github_url)
    // 回调内取资源须用顶层 stringResource（组合期解析，配置变化安全）
    val qqClipboardLabel = stringResource(R.string.about_clipboard_qq_label)
    val donateSaveFailedMessage = stringResource(R.string.donate_save_failed)
    val qqGroupCopiedMessage = stringResource(R.string.about_qq_group_copied)

    val updateChecker = remember { UpdateChecker() }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var showUpdateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    fun donateChannelKey(channel: DonateChannel): String = when (channel) {
        DonateChannel.WECHAT -> AppActionTracker.CHANNEL_WECHAT
        DonateChannel.ALIPAY -> AppActionTracker.CHANNEL_ALIPAY
    }

    fun saveAndReportQr(channel: DonateChannel) {
        scope.launch {
            val success = saveQrCodeToGallery(context, channel)
            AppActionTracker.donateQrSaved(donateChannelKey(channel), success, AppActionTracker.URL_ABOUT)
            if (success) {
                showDonateInstruction = channel
            } else {
                messenger.show(donateSaveFailedMessage, FeedbackTone.ERROR)
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val channel = pendingQrChannel
        pendingQrChannel = null
        if (channel == null) return@rememberLauncherForActivityResult
        if (granted) {
            saveAndReportQr(channel)
        } else {
            AppActionTracker.donateQrSaved(donateChannelKey(channel), false, AppActionTracker.URL_ABOUT)
            messenger.show(donateSaveFailedMessage, FeedbackTone.ERROR)
        }
    }

    fun requestSaveQrCode(channel: DonateChannel) {
        AppActionTracker.donateChannelClick(donateChannelKey(channel), AppActionTracker.URL_ABOUT)
        val needsLegacyStoragePermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsLegacyStoragePermission) {
            pendingQrChannel = channel
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            saveAndReportQr(channel)
        }
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost(messenger) },
        topBar = {
            // 顶栏内容与居中内容列同宽，宽屏下返回键/标题不会贴屏幕左侧
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(WindowInsets.horizontalSafeArea),
                contentAlignment = Alignment.TopCenter
            ) {
                TopAppBar(
                    modifier = Modifier.fillContentWidth(windowLayout),
                    title = {
                        Text(
                            text = stringResource(R.string.about_title),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        }
    ) { innerPadding ->
        val scrollState = rememberScrollState()
        TelemetryScrollObserver(scrollState)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillContentWidth(windowLayout)
                    .fillMaxHeight()
                    .padding(horizontal = 24.dp)
                    .verticalScroll(scrollState),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(32.dp))

                // adaptive 图标不能直接 painterResource，经 PackageManager 取渲染后的位图
                val appIconBitmap = remember {
                    context.packageManager
                        .getApplicationIcon(context.packageName)
                        .toBitmap()
                        .asImageBitmap()
                }
                Image(
                    bitmap = appIconBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(88.dp)
                        .clip(MaterialTheme.shapes.large)
                        .sharedBrandBounds(
                            SharedKeyBrandMark,
                            sharedTransitionScope,
                            animatedVisibilityScope
                        )
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.sharedBrandBounds(
                        SharedKeyBrandTitle,
                        sharedTransitionScope,
                        animatedVisibilityScope
                    )
                )

                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.about_version_format, versionName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.about_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                OutlinedButton(
                    onClick = {
                        isCheckingUpdate = true
                        scope.launch {
                            val startedAt = SystemClock.elapsedRealtime()
                            val result = withContext(Dispatchers.IO) {
                                updateChecker.checkForUpdates(versionName)
                            }
                            AppActionTracker.updateCheck(
                                AppActionTracker.TRIGGER_MANUAL,
                                result,
                                (SystemClock.elapsedRealtime() - startedAt).toInt()
                            )
                            if (result is UpdateCheckResult.UpdateAvailable) {
                                AppPageTracker.surfaceOpened(
                                    AppPageTracker.SURFACE_UPDATE,
                                    AppPageTracker.SOURCE_MANUAL
                                )
                            }
                            isCheckingUpdate = false
                            showUpdateResult = result
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isCheckingUpdate
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.check_for_updates))
                }

                Spacer(modifier = Modifier.height(32.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            // N19-i：TalkBack 语义标签——与下方 QQ 群"复制"卡片可区分
                            onClickLabel = stringResource(R.string.about_github_open_action)
                        ) {
                            AppActionTracker.externalLinkOpen(AppActionTracker.TARGET_GITHUB, AppActionTracker.URL_ABOUT)
                            openUriSafely(uriHandler, githubUrl)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.about_github),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = githubUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val qqGroupNumber = stringResource(R.string.about_qq_group_number)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            // N19-i：复制语义标签 + 复制图标（原 OpenInNew 与 GitHub 卡片对
                            // TalkBack 不可区分）
                            onClickLabel = stringResource(R.string.about_qq_group_copy_action)
                        ) {
                            AppActionTracker.qqGroupCopied(AppActionTracker.URL_ABOUT)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText(qqClipboardLabel, qqGroupNumber)
                            clipboard.setPrimaryClip(clip)
                            messenger.show(qqGroupCopiedMessage)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.about_qq_group),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = qqGroupNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.about_qq_group_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        // N19-i：复制语义图标（原 OpenInNew 与 GitHub 卡片对 TalkBack 不可区分）
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 关于隐私
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppPageTracker.surfaceOpened(
                                AppPageTracker.SURFACE_PRIVACY,
                                AppPageTracker.SOURCE_ABOUT
                            )
                            showPrivacyDialog = true
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.about_privacy),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.about_privacy_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // 匿名使用统计：关闭后立即停止新的上报
                        val appConfigRepository = remember {
                            com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository(context)
                        }
                        var telemetryEnabled by remember { mutableStateOf(appConfigRepository.isTelemetryEnabled()) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.about_telemetry_toggle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.about_telemetry_toggle_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = telemetryEnabled,
                                onCheckedChange = { checked ->
                                    telemetryEnabled = checked
                                    TelemetryController.setTelemetryEnabled(context, checked)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.about_donate),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.about_donate_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FilledTonalButton(
                            onClick = {
                                AppPageTracker.surfaceOpened(
                                    AppPageTracker.SURFACE_DONATE,
                                    AppPageTracker.SOURCE_ABOUT
                                )
                                showDonateSheet = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.about_donate))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }

    if (showDonateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDonateSheet = false },
            sheetState = sheetState,
            sheetMaxWidth = windowLayout.contentMaxWidth
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.donate_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            requestSaveQrCode(DonateChannel.WECHAT)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                    ) {
                        Text(stringResource(R.string.donate_wechat))
                    }
                    OutlinedButton(
                        onClick = {
                            requestSaveQrCode(DonateChannel.ALIPAY)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                    ) {
                        Text(stringResource(R.string.donate_alipay))
                    }
                }
            }
        }
    }

    showDonateInstruction?.let { channel ->
        val title = when (channel) {
            DonateChannel.WECHAT -> stringResource(R.string.donate_wechat_title)
            DonateChannel.ALIPAY -> stringResource(R.string.donate_alipay_title)
        }
        val message = when (channel) {
            DonateChannel.WECHAT -> stringResource(R.string.donate_wechat_message)
            DonateChannel.ALIPAY -> stringResource(R.string.donate_alipay_message)
        }

        AlertDialog(
            onDismissRequest = { showDonateInstruction = null },
            title = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Start
                )
            },
            confirmButton = {
                TextButton(onClick = { showDonateInstruction = null }) {
                    Text(stringResource(R.string.confirm))
                }
            }
        )
    }

    showUpdateResult?.let { result ->
        when (result) {
            is UpdateCheckResult.UpdateAvailable -> {
                UpdateDialog(
                    updateInfo = result.updateInfo,
                    onDismiss = { showUpdateResult = null },
                    onRemindLater = { showUpdateResult = null },
                    source = AppActionTracker.TRIGGER_MANUAL
                )
            }
            is UpdateCheckResult.NoUpdateAvailable -> {
                AlertDialog(
                    onDismissRequest = { showUpdateResult = null },
                    title = {
                        Text(
                            text = stringResource(R.string.update_already_latest),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.update_no_release),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showUpdateResult = null }) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                )
            }
            is UpdateCheckResult.NetworkTimeout -> {
                AlertDialog(
                    onDismissRequest = { showUpdateResult = null },
                    title = {
                        Text(
                            text = stringResource(R.string.update_check_failed),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.update_check_failed_network),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showUpdateResult = null }) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                )
            }
            is UpdateCheckResult.NetworkError -> {
                AlertDialog(
                    onDismissRequest = { showUpdateResult = null },
                    title = {
                        Text(
                            text = stringResource(R.string.update_check_failed),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.update_check_failed_network),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showUpdateResult = null }) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                )
            }
            is UpdateCheckResult.ServerError -> {
                AlertDialog(
                    onDismissRequest = { showUpdateResult = null },
                    title = {
                        Text(
                            text = stringResource(R.string.update_check_failed),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.update_check_failed_server),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showUpdateResult = null }) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                )
            }
            is UpdateCheckResult.ParseError -> {
                AlertDialog(
                    onDismissRequest = { showUpdateResult = null },
                    title = {
                        Text(
                            text = stringResource(R.string.update_check_failed),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.update_no_release),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showUpdateResult = null }) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                )
            }
        }
    }

    // 匿名信息收集声明弹窗
    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.about_privacy_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.about_privacy_dialog_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text(stringResource(R.string.about_privacy_confirm))
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }
}

@Suppress("DEPRECATION")
private suspend fun saveQrCodeToGallery(context: Context, channel: DonateChannel): Boolean {
    return withContext(Dispatchers.IO) {
        try {
            val drawableId = when (channel) {
                DonateChannel.WECHAT -> R.drawable.wechat_qr
                DonateChannel.ALIPAY -> R.drawable.alipay_qr
            }

            val drawable = ContextCompat.getDrawable(context, drawableId)
            val bitmap = drawable?.toBitmap() ?: return@withContext false

            val filename = when (channel) {
                DonateChannel.WECHAT -> "talkify_wechat_donate_qr.png"
                DonateChannel.ALIPAY -> "talkify_alipay_donate_qr.png"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+ 分区存储：经 MediaStore 写入 Pictures/Talkify，无需存储权限
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Talkify")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                ) ?: return@withContext false
                val written = try {
                    context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    } ?: false
                } catch (e: Exception) {
                    TtsLogger.e("Failed to write QR code to MediaStore", e)
                    false
                }
                if (!written) {
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                        // 清理半成品失败不影响失败结果
                    }
                    return@withContext false
                }
                val finished = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, finished, null, null)
                true
            } else {
                // Android 7-9：公共 Pictures 目录需要 WRITE_EXTERNAL_STORAGE（已按 maxSdkVersion=28 声明）
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Talkify"
                )
                if (!dir.exists() && !dir.mkdirs()) return@withContext false
                val file = File(dir, filename)
                val written = try {
                    FileOutputStream(file).use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    }
                } catch (e: Exception) {
                    TtsLogger.e("Failed to write QR code to gallery", e)
                    file.delete()
                    return@withContext false
                }
                if (!written) {
                    file.delete()
                    return@withContext false
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/png"),
                    null
                )
                true
            }
        } catch (e: Exception) {
            TtsLogger.e("Failed to save QR code to gallery", e)
            false
        }
    }
}


/**
 * 安全打开外部链接：无浏览器设备 / 受限用户配置文件下 [LocalUriHandler.openUri]
 * 会抛 ActivityNotFoundException，直接调用可致崩溃（P1-9）
 */
private fun openUriSafely(uriHandler: androidx.compose.ui.platform.UriHandler, url: String) {
    try {
        uriHandler.openUri(url)
    } catch (e: Exception) {
        TtsLogger.e("Failed to open uri: $url", e)
    }
}
