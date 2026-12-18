package com.github.lonepheasantwarrior.talkify.ui.screens

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SettingsSuggest
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig
import com.github.lonepheasantwarrior.talkify.domain.model.GoogleConfig
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelConfig
import com.github.lonepheasantwarrior.talkify.domain.model.apiUrl
import com.github.lonepheasantwarrior.talkify.domain.model.modelId
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.MiniMaxConfig
import com.github.lonepheasantwarrior.talkify.domain.model.OpenAIConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.domain.model.XiaomiConfig
import com.github.lonepheasantwarrior.talkify.domain.repository.AppConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.permission.PermissionChecker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.power.PowerOptimizationHelper
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppPageTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.TelemetryIds
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.local.LocalModelManager
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo.AliyunBailianConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo.AliyunBailianVoiceRepository
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import com.github.lonepheasantwarrior.talkify.ui.components.BatteryOptimizationDialog
import com.github.lonepheasantwarrior.talkify.ui.components.ConfigBottomSheet
import com.github.lonepheasantwarrior.talkify.ui.components.EqualizerBars
import com.github.lonepheasantwarrior.talkify.ui.components.NetworkBlockedDialog
import com.github.lonepheasantwarrior.talkify.ui.components.NotificationPermissionDialog
import com.github.lonepheasantwarrior.talkify.ui.components.ProviderSelector
import com.github.lonepheasantwarrior.talkify.ui.components.TelemetryScrollObserver
import com.github.lonepheasantwarrior.talkify.ui.components.UpdateDialog
import com.github.lonepheasantwarrior.talkify.ui.components.VoicePreview
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.horizontalSafeArea
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandMark
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandTitle
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyMotion
import com.github.lonepheasantwarrior.talkify.ui.theme.fillContentWidth
import com.github.lonepheasantwarrior.talkify.ui.theme.sharedBrandBounds
import com.github.lonepheasantwarrior.talkify.ui.feedback.AppSnackbarHost
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackTone
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.MainViewModel
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.startup.StartupState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(),
    onAboutClick: () -> Unit = {},
    onImmersiveReadingClick: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val activity = context as? Activity
    val messenger = LocalAppMessenger.current
    val windowLayout = LocalWindowLayout.current

    // --- 启动流程状态管理 ---
    val startupState by viewModel.startupState.collectAsStateWithLifecycle()
    val isDefaultProvider by viewModel.isDefaultProvider.collectAsStateWithLifecycle()
    val immersiveReadingStorageState by viewModel.immersiveReadingStorageState.collectAsStateWithLifecycle()
    val immersiveReadingActiveProfile = immersiveReadingStorageState?.settings?.activeProfile()
    val immersiveReadingEnabled = immersiveReadingStorageState?.settings?.enabled == true && immersiveReadingActiveProfile != null

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        // 从系统设置返回时，若仍停留在网络阻断态则重查网络，避免用户开网后仍被困在弹窗
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                when {
                    startupState == StartupState.Completed -> viewModel.refreshDefaultProviderStatus()
                    startupState is StartupState.NetworkBlocked -> viewModel.retryStartupCheck()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 权限请求 Launcher
    val permissionDeniedHint = stringResource(R.string.notification_permission_denied)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        AppActionTracker.notificationPermission(
            if (granted) AppActionTracker.ACTION_GRANTED else AppActionTracker.ACTION_DENIED
        )
        viewModel.onNotificationPermissionResult()
        if (!granted) {
            // 用户拒绝后补充后果说明，避免后台朗读无通知时误以为功能异常
            messenger.show(permissionDeniedHint, FeedbackTone.ERROR)
        }
    }

    // --- 现有业务逻辑 ---

    // 根据当前供应商获取对应的声音仓储
    fun getVoiceRepository(providerId: String): VoiceRepository {
        return TtsProviderFactory.createVoiceRepository(providerId, context)
            ?: AliyunBailianVoiceRepository(context)
    }

    // 根据当前供应商获取对应的配置仓储
    fun getConfigRepository(providerId: String): ProviderConfigRepository {
        return TtsProviderFactory.createConfigRepository(providerId, context)
            ?: AliyunBailianConfigRepository(context)
    }

    val appConfigRepository: AppConfigRepository = remember {
        SharedPreferencesAppConfigRepository(context)
    }

    val availableProviders = TtsProviderRegistry.availableProviders
    val defaultProvider = TtsProviderRegistry.defaultProvider

    var currentProvider by remember {
        mutableStateOf(defaultProvider)
    }

    // 配置版本号，用于在配置保存后触发供应商列表展示刷新
    var configVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(appConfigRepository) {
        val savedProviderId = appConfigRepository.getSelectedProviderId()
        if (savedProviderId != null) {
            TtsProviderRegistry.getProvider(savedProviderId)?.let { provider ->
                currentProvider = provider
            }
        } else {
            appConfigRepository.saveSelectedProviderId(defaultProvider.id)
        }
    }

    // 语音预览状态观察
    val isPreviewPlaying by viewModel.isPreviewPlaying.collectAsStateWithLifecycle()
    val previewError by viewModel.previewErrorMessage.collectAsStateWithLifecycle()
    val previewWaveform by viewModel.previewWaveform.collectAsStateWithLifecycle()
    // 提示文案提升到 Composable 顶层获取（回调 lambda 内不可调用 stringResource）
    val emptyInputHint = stringResource(R.string.input_empty_hint)
    val providerNotConfiguredHint = stringResource(R.string.provider_not_configured_hint)
    val batteryOpenFailed = stringResource(R.string.battery_optimization_open_failed)
    val modelSizeUnknownHint = stringResource(R.string.model_size_unknown)

    LaunchedEffect(previewError) {
        previewError?.let { msg ->
            viewModel.clearPreviewError()
            messenger.show(msg, FeedbackTone.ERROR)
        }
    }

    // 下载完成/失败状态反馈
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    @Suppress("LocalContextGetResourceValueCall")
    LaunchedEffect(downloadProgress) {
        val progress = downloadProgress
        if (progress != null && progress.isCompleted) {
            val message = context.getString(R.string.model_download_complete, progress.displayName)
            messenger.show(message)
            viewModel.clearDownloadProgress()
            // 刷新配置版本以更新下拉菜单状态
            configVersion++
        } else if (progress != null && progress.isFailed) {
            // 失败终态显式提示：此前失败仅静默清空进度，用户只见进度条消失（P1-6）
            val reason = viewModel.downloadFailureMessage
            val message = if (reason.isNullOrBlank()) {
                context.getString(R.string.model_download_failed, progress.displayName)
            } else {
                context.getString(R.string.model_download_failed_reason, progress.displayName, reason)
            }
            messenger.show(message, FeedbackTone.ERROR)
            viewModel.clearDownloadProgress()
        }
    }

    var availableVoices by remember { mutableStateOf<List<VoiceInfo>>(emptyList()) }
    var selectedVoice by remember { mutableStateOf<VoiceInfo?>(null) }

    val sampleTexts = stringArrayResource(R.array.demo_texts)
    val defaultInputText = remember(sampleTexts) {
        sampleTexts.random()
    }
    var inputText by rememberSaveable { mutableStateOf(defaultInputText) }
    val isConfigSheetOpen by viewModel.isConfigSheetOpen.collectAsStateWithLifecycle()

    // 预览"播放"按钮点击埋点（含被拦截的分支，构成完整漏斗）；
    // 音色先经白名单分类，避免自定义声音 ID 原样外传
    val trackPlayClick: (String) -> Unit = { outcome ->
        val selectedVoiceId = selectedVoice?.voiceId.orEmpty()
        AppActionTracker.previewPlayClick(
            currentProvider.id,
            TelemetryIds.voice(selectedVoiceId, isKnown = { id -> availableVoices.any { it.voiceId == id } }),
            inputText.length,
            outcome
        )
    }

    var savedConfig by remember(currentProvider.id) {
        mutableStateOf(getConfigRepository(currentProvider.id).getConfig(currentProvider.id))
    }

    // 本地模型下载确认对话框状态
    var pendingLocalModelConfig by remember { mutableStateOf<LocalModelConfig?>(null) }

    LaunchedEffect(currentProvider, configVersion) {
        val freshConfig = getConfigRepository(currentProvider.id).getConfig(currentProvider.id)
        savedConfig = freshConfig
        val voices = getVoiceRepository(currentProvider.id)
            .voicesFor(currentProvider, freshConfig.modelId)
        availableVoices = voices
        selectedVoice = voices.find { it.voiceId == freshConfig.voiceId } ?: voices.firstOrNull()
    }

    // 根据用户自定义模型 ID 计算当前供应商的展示信息（模型名称自适应）
    val displayProvider = remember(savedConfig, currentProvider, configVersion) {
        val effectiveModelId = savedConfig.modelId.ifBlank {
            // 用户未自定义模型 ID 时，使用供应商默认模型 ID（若支持），否则保持原始展示
            defaultModelIdOf(currentProvider.id).ifBlank { currentProvider.subtitle }
        }
        currentProvider.copy(subtitle = effectiveModelId)
    }

    // 供应商列表展示也自适应各供应商的自定义模型 ID
    val displayProviders = remember(availableProviders, configVersion) {
        availableProviders.map { provider ->
            val config = getConfigRepository(provider.id).getConfig(provider.id)
            val effectiveModelId = config.modelId.ifBlank {
                defaultModelIdOf(provider.id).ifBlank { provider.subtitle }
            }
            provider.copy(subtitle = effectiveModelId)
        }
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        bottomBar = {
            // 宽屏下悬浮按钮与居中内容列的右边缘对齐，避免紧贴屏幕边角显得孤立
            val barHorizontalPadding = 16.dp + windowLayout.contentEdgeInset
            val barVerticalPadding = if (windowLayout.isCompactWidth) 10.dp else 16.dp
            Row(
                modifier = Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.horizontalSafeArea)
                    .navigationBarsPadding()
                    .padding(horizontal = barHorizontalPadding, vertical = barVerticalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val immersiveReadingDescription = when {
                    immersiveReadingStorageState == null -> stringResource(R.string.cd_immersive_button_loading)
                    immersiveReadingStorageState?.failure != null -> stringResource(R.string.cd_immersive_button_error)
                    immersiveReadingEnabled -> stringResource(R.string.cd_immersive_button_enabled)
                    else -> stringResource(R.string.cd_immersive_button_disabled)
                }
                FloatingActionButton(
                    onClick = {
                        AppActionTracker.immersiveReadingEntryClick(AppActionTracker.IMMERSIVE_ENTRY_ICON)
                        onImmersiveReadingClick()
                    },
                    containerColor = when {
                        immersiveReadingStorageState?.failure != null -> MaterialTheme.colorScheme.errorContainer
                        immersiveReadingStorageState == null -> MaterialTheme.colorScheme.surfaceVariant
                        immersiveReadingEnabled -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = when {
                        immersiveReadingStorageState?.failure != null -> MaterialTheme.colorScheme.onErrorContainer
                        immersiveReadingStorageState == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        immersiveReadingEnabled -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = immersiveReadingDescription)
                }
                FloatingActionButton(
                    onClick = { viewModel.openConfigSheet() },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.cd_settings_button)
                    )
                }
            }
        },
        topBar = {
            LargeTopAppBar(
                title = {
                    // LargeTopAppBar 内部（TwoRowsTopAppBar）会把 title 槽位同时组合进折叠行与
                    // 展开行：折叠行固定在左上角（ambient 字号 TitleLarge 22sp），展开行即大标题
                    // 位置（HeadlineMedium 28sp）。共享元素只能注册在"当前可见行"的实例上，
                    // 否则同一 shared key 有两份边界，转场目标在两者间漂移——表现为先飞向
                    // 左上角折叠行、结束时回落到展开行。
                    // 注意：下行的 ≥25f 字号指纹与 material3 内部两行样式耦合，升级
                    // material3 时必须回归验证本守卫（指纹失效会静默复发漂移）。
                    val isBottomRow = LocalTextStyle.current.fontSize.value >= 25f
                    val isBottomRowVisible by remember {
                        derivedStateOf { scrollBehavior.state.collapsedFraction < 0.5f }
                    }
                    val attachShared = isBottomRow == isBottomRowVisible
                    val brandMarkModifier =
                        if (attachShared) {
                            Modifier.sharedBrandBounds(
                                SharedKeyBrandMark,
                                sharedTransitionScope,
                                animatedVisibilityScope
                            )
                        } else {
                            Modifier
                        }
                    val brandTitleModifier =
                        if (attachShared) {
                            Modifier.sharedBrandBounds(
                                SharedKeyBrandTitle,
                                sharedTransitionScope,
                                animatedVisibilityScope
                            )
                        } else {
                            Modifier
                        }
                    Row(
                        modifier = Modifier
                            .padding(start = windowLayout.contentEdgeInset)
                            .clickable(onClick = onAboutClick),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EqualizerBars(
                            barCount = 4,
                            color = MaterialTheme.colorScheme.primary,
                            animated = isPreviewPlaying,
                            minHeight = 8.dp,
                            maxHeight = 24.dp,
                            modifier = brandMarkModifier
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = if (isBottomRow) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
                                modifier = brandTitleModifier
                            )
                            if (isBottomRow) Text(
                                text = stringResource(R.string.app_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {},
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        snackbarHost = { AppSnackbarHost(messenger) }
    ) { innerPadding ->
        val scrollState = rememberScrollState()
        TelemetryScrollObserver(scrollState)
        // 把底部操作区的实测高度留在滚动内容末尾，而不是裁掉这部分视口。
        val viewport = if (startupState == StartupState.Completed) {
            Modifier
                .padding(
                    start = innerPadding.calculateStartPadding(LocalLayoutDirection.current),
                    end = innerPadding.calculateEndPadding(LocalLayoutDirection.current),
                    top = innerPadding.calculateTopPadding()
                )
                .verticalScroll(scrollState)
                .padding(bottom = innerPadding.calculateBottomPadding())
        } else {
            Modifier.padding(innerPadding)
        }
        Column(
            modifier = Modifier.fillMaxSize().then(viewport)
        ) {
            // 宽屏（平板横竖屏、分屏窗口）内容收束到居中最大宽度列，避免卡片横跨整屏
            Column(
                modifier = Modifier
                    .fillContentWidth(windowLayout)
                    .align(Alignment.CenterHorizontally)
            ) {
                // 经领域仓储读取，键名收敛在仓储实现内（与 MainActivity 的写入对称）
                val aboutPageOpenedBefore = remember { appConfigRepository.hasOpenedAboutPage() }
                var aboutHintDismissed by remember { mutableStateOf(false) }

                AnimatedVisibility(
                    visible = !aboutPageOpenedBefore && !aboutHintDismissed && startupState == StartupState.Completed,
                    enter = expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeIn(TalkifyMotion.effectsDefault),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeOut(TalkifyMotion.effectsDefault)
                ) {
                    AboutPageHintBanner(
                        onClick = { aboutHintDismissed = true }
                    )
                }

                AnimatedVisibility(
                    visible = immersiveReadingEnabled && immersiveReadingStorageState?.failure == null &&
                        startupState == StartupState.Completed,
                    enter = expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeIn(TalkifyMotion.effectsDefault),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeOut(TalkifyMotion.effectsDefault)
                ) {
                    val profile = immersiveReadingActiveProfile
                    if (profile != null) {
                        ImmersiveReadingBanner(
                            profileName = profile.name,
                            providerName = TtsProviderRegistry.getProvider(profile.providerId)?.name
                                ?: profile.providerId,
                            onClick = {
                                AppActionTracker.immersiveReadingEntryClick(AppActionTracker.IMMERSIVE_ENTRY_BANNER)
                                onImmersiveReadingClick()
                            },
                        )
                    }
                }

                AnimatedVisibility(
                    visible = !isDefaultProvider && startupState == StartupState.Completed,
                    enter = expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeIn(TalkifyMotion.effectsDefault),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeOut(TalkifyMotion.effectsDefault)
                ) {
                     DefaultProviderBanner(
                         onClick = {
                             AppActionTracker.settingsJump(
                                 AppActionTracker.TARGET_TTS,
                                 AppActionTracker.SOURCE_DEFAULT_BANNER
                             )
                             viewModel.openTtsSettings()
                         }
                     )
                }

                when (val state = startupState) {
                    StartupState.CheckingNetwork -> {
                        // 显示加载中
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                EqualizerBars(
                                    barCount = 5,
                                    color = MaterialTheme.colorScheme.primary,
                                    barWidth = 5.dp,
                                    minHeight = 10.dp,
                                    maxHeight = 36.dp
                                )
                                Text(
                                    text = stringResource(R.string.checking_network),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    is StartupState.NetworkBlocked -> {
                        NetworkBlockedDialog(
                            offlineCapable = state.offlineCapable,
                            onOpenSettings = {
                                AppActionTracker.startupNetworkAction(
                                    AppActionTracker.ACTION_OPEN_SETTINGS,
                                    state.offlineCapable
                                )
                                viewModel.openNetworkSettings()
                            },
                            onAcknowledge = {
                                AppActionTracker.startupNetworkAction(
                                    AppActionTracker.ACTION_ACKNOWLEDGED,
                                    state.offlineCapable
                                )
                                viewModel.onNetworkBlockedAcknowledged()
                            }
                        )
                    }
                    else -> {
                        // 网络检查通过，显示主界面内容
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Spacer(modifier = Modifier.height(8.dp))

                            ProviderSelector(
                                currentProvider = displayProvider,
                                availableProviders = displayProviders,
                                onProviderSelected = { provider ->
                                    AppActionTracker.providerSwitched(currentProvider.id, provider.id)
                                    currentProvider = provider
                                    appConfigRepository.saveSelectedProviderId(provider.id)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            VoicePreview(
                                inputText = inputText,
                                onInputTextChange = { inputText = it },
                                availableVoices = availableVoices,
                                selectedVoice = selectedVoice,
                                onVoiceSelected = { voice ->
                                    AppActionTracker.previewVoiceSelected(
                                        currentProvider.id,
                                        TelemetryIds.voice(voice.voiceId, isKnown = { id ->
                                            availableVoices.any { it.voiceId == id }
                                        })
                                    )
                                    selectedVoice = voice
                                },
                                isPlaying = isPreviewPlaying,
                                waveform = previewWaveform,
                                onPlayClick = {
                                    if (inputText.isBlank()) {
                                        trackPlayClick(AppActionTracker.OUTCOME_EMPTY_TEXT)
                                        messenger.show(emptyInputHint, FeedbackTone.ERROR)
                                        return@VoicePreview
                                    }

                                    val config = when (savedConfig) {
                                        is AliyunBailianConfig -> {
                                            val qwenConfig = savedConfig as? AliyunBailianConfig ?: AliyunBailianConfig()
                                            qwenConfig.copy(voiceId = selectedVoice?.voiceId ?: qwenConfig.voiceId)
                                        }
                                        is VolcengineConfig -> {
                                            val seedConfig = savedConfig as? VolcengineConfig ?: VolcengineConfig()
                                            seedConfig.copy(voiceId = selectedVoice?.voiceId ?: seedConfig.voiceId)
                                        }
                                        is TencentCloudConfig -> {
                                            val tencentConfig = savedConfig as? TencentCloudConfig ?: TencentCloudConfig()
                                            tencentConfig.copy(voiceId = selectedVoice?.voiceId ?: tencentConfig.voiceId)
                                        }
                                        is AzureConfig -> {
                                            val msConfig = savedConfig as? AzureConfig ?: AzureConfig()
                                            msConfig.copy(voiceId = selectedVoice?.voiceId ?: msConfig.voiceId)
                                        }
                                        is XiaomiConfig -> {
                                            val xmConfig = savedConfig as? XiaomiConfig ?: XiaomiConfig()
                                            xmConfig.copy(voiceId = selectedVoice?.voiceId ?: xmConfig.voiceId)
                                        }
                                        is MiniMaxConfig -> {
                                            val mmConfig = savedConfig as? MiniMaxConfig ?: MiniMaxConfig()
                                            mmConfig.copy(voiceId = selectedVoice?.voiceId ?: mmConfig.voiceId)
                                        }
                                        is GoogleConfig -> {
                                            val googleConfig = savedConfig as? GoogleConfig ?: GoogleConfig()
                                            googleConfig.copy(voiceId = selectedVoice?.voiceId ?: googleConfig.voiceId)
                                        }
                                        is OpenAIConfig -> {
                                            val openaiConfig = savedConfig as? OpenAIConfig ?: OpenAIConfig()
                                            openaiConfig.copy(voiceId = selectedVoice?.voiceId ?: openaiConfig.voiceId)
                                        }
                                        is LocalModelConfig -> {
                                            val lmConfig = savedConfig as? LocalModelConfig ?: LocalModelConfig()
                                            lmConfig.copy(voiceId = selectedVoice?.voiceId ?: lmConfig.voiceId)
                                        }
                                        else -> savedConfig
                                    }

                                    val isConfigured = when (config) {
                                        is AliyunBailianConfig -> config.apiKey.isNotBlank()
                                        is VolcengineConfig -> config.apiKey.isNotBlank()
                                        is TencentCloudConfig -> config.appId.isNotBlank() &&
                                                config.secretId.isNotBlank() &&
                                                config.secretKey.isNotBlank()
                                        is AzureConfig -> true
                                        is XiaomiConfig -> config.apiKey.isNotBlank()
                                        is MiniMaxConfig -> config.apiKey.isNotBlank()
                                        is GoogleConfig -> config.apiKey.isNotBlank()
                                        is OpenAIConfig -> config.apiKey.isNotBlank()
                                        is LocalModelConfig -> config.modelId.isNotBlank() && LocalModelManager.isModelDownloaded(config.modelId)
                                        else -> false
                                    }

                                    if (!isConfigured) {
                                        // 本地模型：已选择模型但未下载 → 弹出下载确认对话框
                                        if (config is LocalModelConfig && config.modelId.isNotBlank()) {
                                            trackPlayClick(AppActionTracker.OUTCOME_MODEL_NEED_DOWNLOAD)
                                            AppPageTracker.surfaceOpened(
                                                AppPageTracker.SURFACE_MODEL_DOWNLOAD_CONFIRM,
                                                AppPageTracker.SOURCE_PREVIEW
                                            )
                                            pendingLocalModelConfig = config
                                        } else {
                                            trackPlayClick(AppActionTracker.OUTCOME_NOT_CONFIGURED)
                                            messenger.show(providerNotConfiguredHint, FeedbackTone.ERROR)
                                            viewModel.openConfigSheet()
                                        }
                                        return@VoicePreview
                                    }

                                    // 本地模型下载中时阻止播放
                                    if (config is LocalModelConfig) {
                                        val conflict = viewModel.checkLocalModelPlayable(config.modelId)
                                        if (conflict != null) {
                                            trackPlayClick(AppActionTracker.OUTCOME_MODEL_DOWNLOADING)
                                            messenger.show(conflict, FeedbackTone.ERROR)
                                            return@VoicePreview
                                        }
                                    }

                                    trackPlayClick(AppActionTracker.OUTCOME_STARTED)
                                    viewModel.playPreview(currentProvider.id, inputText, config)
                                },
                                onStopClick = {
                                    viewModel.stopPreview()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }

    // 抽屉依赖的仓储按 providerId 记忆：MainScreen body 订阅了预览波形等高频状态
    // （预览播放期约 30 次重组/秒），实参表达式直接内联会让每次重组都构造全新仓储
    // 并重跑一遍构造期迁移扫描
    val sheetConfigRepository = remember(currentProvider.id) {
        getConfigRepository(currentProvider.id)
    }
    val sheetVoiceRepository = remember(currentProvider.id) {
        getVoiceRepository(currentProvider.id)
    }

    ConfigBottomSheet(
        onConfigSaved = {
            val freshConfig = getConfigRepository(currentProvider.id).getConfig(currentProvider.id)
            AppActionTracker.configSaved(
                currentProvider.id,
                isLocalModel = freshConfig is LocalModelConfig,
                hasCustomApiUrl = freshConfig.apiUrl.isNotBlank() && freshConfig !is LocalModelConfig,
                hasCustomModelId = freshConfig.modelId.isNotBlank() && freshConfig !is LocalModelConfig,
                voiceId = TelemetryIds.voice(freshConfig.voiceId, isKnown = { id ->
                    availableVoices.any { it.voiceId == id }
                })
            )
            savedConfig = freshConfig
            configVersion++
        },
        isOpen = isConfigSheetOpen,
        onDismiss = { viewModel.closeConfigSheet() },
        downloadProgress = downloadProgress,
        currentProvider = currentProvider,
        configRepository = sheetConfigRepository,
        voiceRepository = sheetVoiceRepository,
        onDownloadRequested = { modelId ->
            val conflict = viewModel.startModelDownload(modelId)
            if (conflict != null) {
                messenger.show(conflict, FeedbackTone.ERROR)
            }
        }
    )

    // --- 本地模型下载确认对话框 ---
    val pendingConfig = pendingLocalModelConfig
    if (pendingConfig != null) {
        val modelInfo = LocalModelRegistry.getModel(pendingConfig.modelId)
        AlertDialog(
            onDismissRequest = {
                AppActionTracker.modelDownloadDialog(
                    pendingConfig.modelId,
                    modelInfo?.downloadSizeDisplay.orEmpty(),
                    AppActionTracker.SOURCE_PREVIEW,
                    confirmed = false
                )
                pendingLocalModelConfig = null
            },
            title = { Text(stringResource(R.string.model_download_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.model_download_confirm_message,
                        modelInfo?.downloadSizeDisplay ?: modelSizeUnknownHint
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        AppActionTracker.modelDownloadDialog(
                            pendingConfig.modelId,
                            modelInfo?.downloadSizeDisplay.orEmpty(),
                            AppActionTracker.SOURCE_PREVIEW,
                            confirmed = true
                        )
                        pendingLocalModelConfig = null
                        val conflict = viewModel.startModelDownload(pendingConfig.modelId)
                        if (conflict != null) {
                            messenger.show(conflict, FeedbackTone.ERROR)
                        }
                    }
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        AppActionTracker.modelDownloadDialog(
                            pendingConfig.modelId,
                            modelInfo?.downloadSizeDisplay.orEmpty(),
                            AppActionTracker.SOURCE_PREVIEW,
                            confirmed = false
                        )
                        pendingLocalModelConfig = null
                    }
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    // --- 启动流程中的非阻塞弹窗 ---

    when (startupState) {
        StartupState.RequestingNotificationPermission -> {
            NotificationPermissionDialog(
                onConfirm = {
                    AppActionTracker.notificationPermission(AppActionTracker.ACTION_REQUESTED)
                    val permission = PermissionChecker.NOTIFICATION_PERMISSION
                    if (activity != null) {
                        val shouldShowRationale = activity.shouldShowRequestPermissionRationale(permission)
                        val hasRequestedBefore = viewModel.hasRequestedNotificationPermission()

                        if (!shouldShowRationale && hasRequestedBefore) {
                            AppActionTracker.settingsJump(
                                AppActionTracker.TARGET_NOTIFICATION,
                                AppActionTracker.SOURCE_PERMISSION_DIALOG
                            )
                            viewModel.openNotificationSettings()
                            viewModel.onNotificationPermissionResult()
                        } else {
                            viewModel.markNotificationPermissionRequested()
                            notificationPermissionLauncher.launch(permission)
                        }
                    } else {
                        notificationPermissionLauncher.launch(permission)
                    }
                },
                onDismiss = {
                    AppActionTracker.notificationPermission(AppActionTracker.ACTION_SKIPPED)
                    viewModel.onSkipNotificationPermission()
                }
            )
        }
        StartupState.RequestingBatteryOptimization -> {
            BatteryOptimizationDialog(
                onConfirm = {
                    AppActionTracker.batteryOptimization(AppActionTracker.ACTION_GO_SETTINGS)
                    try {
                        val intent = PowerOptimizationHelper.createRequestIgnoreBatteryOptimizationsIntent(context)
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        TtsLogger.e("Failed to start direct request intent, falling back to settings list", e, "MainScreen")
                        try {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            messenger.show(batteryOpenFailed, FeedbackTone.ERROR)
                        }
                    }
                    viewModel.onBatteryOptimizationResult()
                },
                onSkip = {
                    AppActionTracker.batteryOptimization(AppActionTracker.ACTION_SKIPPED)
                    viewModel.onBatteryOptimizationSkipped()
                },
                // 点弹窗外/返回键不是明确的跳过选择：不上报、不持久化，仅本次继续流程
                onDismiss = {
                    viewModel.onBatteryOptimizationDialogDismissed()
                }
            )
        }
        is StartupState.UpdateAvailable -> {
            val updateInfo = (startupState as StartupState.UpdateAvailable).updateInfo
            UpdateDialog(
                updateInfo = updateInfo,
                onDismiss = { viewModel.onUpdateDialogDismissed() },
                onRemindLater = { viewModel.onUpdateDialogDismissed() }
            )
        }
        else -> { /* 其他状态无需弹窗 */ }
    }
}

@Composable
fun DefaultProviderBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.SettingsSuggest,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.default_provider_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.default_provider_banner_content),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun ImmersiveReadingBanner(
    profileName: String,
    providerName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        R.string.immersive_home_banner,
                        profileName,
                        providerName,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.immersive_home_banner_content),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun AboutPageHintBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.about_page_hint_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.about_page_hint_banner_content),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

/** 供应商默认模型 ID 直接取自静态元数据，不为展示创建临时 Provider 实例 */
private fun defaultModelIdOf(providerId: String): String =
    ProviderIds.entries.firstOrNull { it.providerId == providerId }?.defaultModelId.orEmpty()
