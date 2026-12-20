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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelConfig
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.SearchableVoiceConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.apiUrl
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.model.modelId
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceRepository
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderApi
import com.github.lonepheasantwarrior.talkify.domain.repository.AppConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.infrastructure.app.permission.PermissionChecker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.power.PowerOptimizationHelper
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppPageTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.TelemetryIds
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
import com.github.lonepheasantwarrior.talkify.ui.components.filterLabel
import com.github.lonepheasantwarrior.talkify.ui.feedback.AppSnackbarHost
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackTone
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandMark
import com.github.lonepheasantwarrior.talkify.ui.theme.SharedKeyBrandTitle
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyMotion
import com.github.lonepheasantwarrior.talkify.ui.theme.fillContentWidth
import com.github.lonepheasantwarrior.talkify.ui.theme.horizontalSafeArea
import com.github.lonepheasantwarrior.talkify.ui.theme.sharedBrandBounds
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.MainViewModel
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.preview.PreviewVoiceOptions
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.startup.StartupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    val isDefaultEngine by viewModel.isDefaultEngine.collectAsStateWithLifecycle()
    val immersiveReadingStorageState by viewModel.immersiveReadingStorageState.collectAsStateWithLifecycle()
    val immersiveReadingEnabled = immersiveReadingStorageState?.let { state ->
        state.failure == null && state.settings.enabled && state.settings.activeProfile() != null
    } == true

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        // 从系统设置返回时，若仍停留在网络阻断态则重查网络，避免用户开网后仍被困在弹窗
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                when {
                    startupState == StartupState.Completed -> viewModel.refreshDefaultEngineStatus()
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

    val appConfigRepository: AppConfigRepository = remember {
        SharedPreferencesAppConfigRepository(context)
    }

    val availableProviders = TtsProviderRegistry.availableProviders
    val defaultProvider = TtsProviderRegistry.defaultProvider

    val initialProviderId = remember(appConfigRepository) { appConfigRepository.getSelectedProviderId() }
    var currentProvider by remember(initialProviderId) {
        mutableStateOf(TtsProviderRegistry.getProviderOrDefault(initialProviderId))
    }
    LaunchedEffect(initialProviderId) {
        if (initialProviderId == null) appConfigRepository.saveSelectedProviderId(defaultProvider.id)
    }

    var configVersion by remember { mutableIntStateOf(0) }

    val isPreviewPlaying by viewModel.isPreviewPlaying.collectAsStateWithLifecycle()
    val previewError by viewModel.previewErrorMessage.collectAsStateWithLifecycle()
    val previewWaveform = viewModel.previewWaveform.collectAsStateWithLifecycle()
    // 提示文案提升到 Composable 顶层获取（回调 lambda 内不可调用 stringResource）
    val configSavedHint = stringResource(R.string.config_saved)
    val emptyInputHint = stringResource(R.string.input_empty_hint)
    val providerNotConfiguredHint = stringResource(R.string.provider_not_configured_hint)
    val immersiveClosedOnProviderSwitchHint =
        stringResource(R.string.immersive_disabled_on_provider_switch)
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

    val currentResources = rememberProviderResources(currentProvider.id)
    val (providerApi, configRepository, voiceRepository) = currentResources
    val savedConfig = remember(currentProvider.id, configVersion) {
        configRepository?.getConfig(currentProvider.id)
    }

    var previewOptions by remember(currentProvider.id, configVersion) { mutableStateOf(PreviewVoiceOptions()) }
    val customVoiceLabel = stringResource(R.string.voice_custom_display)
    var selectedVoice by remember(currentProvider.id, configVersion) { mutableStateOf<VoiceInfo?>(null) }
    var voicesLoading by remember(currentProvider.id, configVersion) { mutableStateOf(true) }

    val resources = LocalResources.current
    var inputText by rememberSaveable { mutableStateOf(resources.getStringArray(R.array.demo_texts).random()) }
    val configProviderId by viewModel.configProviderId.collectAsStateWithLifecycle()

    fun classifyVoice(id: String) =
        TelemetryIds.voice(id, isKnown = previewOptions::isCatalogVoice,
            forcedCustom = savedConfig?.hasPrivateVoiceIds ?: true)

    // 预览"播放"按钮点击埋点（含被拦截的分支，构成完整漏斗）；
    // 音色先经白名单分类，避免自定义声音 ID 原样外传
    val trackPlayClick: (String) -> Unit = { outcome ->
        val selectedVoiceId = selectedVoice?.voiceId.orEmpty()
        AppActionTracker.previewPlayClick(
            currentProvider.id,
            classifyVoice(selectedVoiceId),
            inputText.length,
            outcome
        )
    }

    // 本地模型下载确认对话框状态
    var pendingLocalModelConfig by remember { mutableStateOf<LocalModelConfig?>(null) }

    LaunchedEffect(currentProvider, configVersion) {
        val freshConfig = savedConfig
        if (freshConfig == null || voiceRepository == null || providerApi == null) {
            // 未配置/资源缺失时不能停留在“音色加载中”，否则音色区域会永久转圈
            voicesLoading = false
            return@LaunchedEffect
        }
        try {
            val voices = voiceRepository.voicesFor(currentProvider, freshConfig.modelId)
            previewOptions = PreviewVoiceOptions(voices, freshConfig, providerApi.getEffectiveVoiceId(freshConfig), customVoiceLabel)
            selectedVoice = previewOptions.initial
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 资源目录读取失败：降级为空音色列表，不崩溃且避免永久停在加载态
            TtsLogger.e("Failed to load voices for ${currentProvider.id}", e, "MainScreen")
        } finally {
            voicesLoading = false
        }
    }

    // 展示副标题不参与供应商身份和路由；当前配置变更时只刷新本项。
    val displayProvider = remember(savedConfig, currentProvider) {
        currentProvider.copy(subtitle = savedConfig?.modelId.orEmpty().ifBlank { currentProvider.subtitle })
    }
    // 仅首次展开时在后台读取其他供应商的模型名，避免启动和每次保存都遍历所有仓储。
    var loadModelNames by remember { mutableStateOf(false) }
    var modelNames by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(loadModelNames) {
        if (!loadModelNames) return@LaunchedEffect
        val names = withContext(Dispatchers.IO) {
            availableProviders.associate { provider ->
                val repo = TtsProviderFactory.createConfigRepository(provider.id, context)
                provider.id to repo?.getConfig(provider.id)?.modelId.orEmpty()
            }
        }
        // 读取期间可能已保存配置，新值优先。
        modelNames = names + modelNames
    }
    val displayProviders = remember(modelNames, displayProvider) {
        availableProviders.map { provider ->
            if (provider.id == displayProvider.id) displayProvider
            else provider.copy(subtitle = modelNames[provider.id].orEmpty().ifBlank { provider.subtitle })
        }
    }

    val unavailableHint = stringResource(R.string.provider_unavailable)
    val providerReady = providerApi != null && savedConfig != null && voiceRepository != null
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
                ImmersiveReadingEntryFab(
                    storageState = immersiveReadingStorageState,
                    enabled = immersiveReadingEnabled,
                    onClick = {
                        AppActionTracker.immersiveReadingEntryClick(AppActionTracker.IMMERSIVE_ENTRY_ICON)
                        onImmersiveReadingClick()
                    },
                )
                FloatingActionButton(
                    onClick = {
                        if (providerReady) viewModel.openConfigSheet(currentProvider.id)
                        else messenger.show(unavailableHint, FeedbackTone.ERROR)
                    },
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
                            .clickable(role = Role.Button, onClick = onAboutClick),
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

                AnimatedVisibility(
                    visible = !aboutPageOpenedBefore && startupState == StartupState.Completed,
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
                        onClick = onAboutClick
                    )
                }

                AnimatedVisibility(
                    visible = !isDefaultEngine && startupState == StartupState.Completed,
                    enter = expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeIn(TalkifyMotion.effectsDefault),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                    ) + fadeOut(TalkifyMotion.effectsDefault)
                ) {
                     DefaultEngineBanner(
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
                                onOpen = { loadModelNames = true },
                                onProviderSelected = { provider ->
                                    if (provider.id != currentProvider.id) {
                                        val wasImmersiveReadingEnabled = immersiveReadingEnabled
                                        AppActionTracker.providerSwitched(currentProvider.id, provider.id)
                                        currentProvider = TtsProviderRegistry.getProviderOrDefault(provider.id)
                                        appConfigRepository.saveSelectedProviderId(provider.id)
                                        // 切换供应商后退出沉浸式朗读，新供应商立即接管系统朗读
                                        viewModel.onProviderSwitched()
                                        if (wasImmersiveReadingEnabled) {
                                            messenger.show(immersiveClosedOnProviderSwitchHint)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (!providerReady) {
                                Text(unavailableHint, color = MaterialTheme.colorScheme.error)
                                return@Column
                            }
                            VoicePreview(
                                inputText = inputText,
                                onInputTextChange = { inputText = it },
                                availableVoices = previewOptions.voices,
                                voicesLoading = voicesLoading,
                                selectedVoice = selectedVoice,
                                languageLabel = (savedConfig as? SearchableVoiceConfig)?.voiceLanguage?.filterLabel(),
                                onBrowseVoices = if (voiceRepository is SearchableVoiceRepository) {
                                    { viewModel.openConfigSheet(currentProvider.id) }
                                } else null,
                                onVoiceSelected = { voice ->
                                    AppActionTracker.previewVoiceSelected(
                                        currentProvider.id,
                                        classifyVoice(voice.voiceId)
                                    )
                                    if (isPreviewPlaying && voice.voiceId != selectedVoice?.voiceId) {
                                        viewModel.stopPreview()
                                    }
                                    selectedVoice = voice
                                },
                                isPlaying = isPreviewPlaying,
                                waveform = { previewWaveform.value },
                                onPlayClick = {
                                    if (inputText.isBlank()) {
                                        trackPlayClick(AppActionTracker.OUTCOME_EMPTY_TEXT)
                                        messenger.show(emptyInputHint, FeedbackTone.ERROR)
                                        return@VoicePreview
                                    }

                                    // 首页音色列表是试听视图：选中音色作为请求级覆盖传入，
                                    // 不复制/改写持久配置；合成入口仍以 isConfigured(savedConfig) 预检。
                                    val config = savedConfig
                                    val voiceId = previewOptions.overrideFor(selectedVoice)
                                    val isConfigured = providerApi.isConfigured(config)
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
                                            val reason = providerApi.validateConfig(config) ?: providerNotConfiguredHint
                                            messenger.show(reason, FeedbackTone.ERROR)
                                            viewModel.openConfigSheet(currentProvider.id)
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
                                    viewModel.playPreview(
                                        currentProvider.id,
                                        inputText,
                                        config,
                                        voiceOverride = voiceId,
                                    )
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

    configProviderId?.let { id ->
        androidx.compose.runtime.key(id) {
            val target = TtsProviderRegistry.getProvider(id)
            val (api, configs, voices) = if (id == currentProvider.id) currentResources else rememberProviderResources(id)
            if (target == null || api == null || configs == null || voices == null) {
                LaunchedEffect(id) {
                    viewModel.closeConfigSheet()
                    messenger.show(unavailableHint, FeedbackTone.ERROR)
                }
            } else {
                ConfigBottomSheet(
                    provider = api,
                    currentProvider = target,
                    configRepository = configs,
                    voiceRepository = voices,
                    downloadProgress = downloadProgress,
                    onDismiss = viewModel::closeConfigSheet,
                    onConfigSaved = {
                        val config = configs.getConfig(id)
                        AppActionTracker.configSaved(
                            id,
                            isLocalModel = config is LocalModelConfig,
                            hasCustomApiUrl = config.apiUrl.isNotBlank() && config !is LocalModelConfig,
                            hasCustomModelId = config.modelId.isNotBlank() && config !is LocalModelConfig,
                            voiceId = TelemetryIds.voice(
                                api.getEffectiveVoiceId(config),
                                api.discoveryFor(config)::isVoiceIdCorrect,
                                forcedCustom = config.hasPrivateVoiceIds,
                            ),
                        )
                        messenger.show(configSavedHint)
                        modelNames = modelNames + (id to config.modelId)
                        if (id == currentProvider.id) {
                            if (isPreviewPlaying) viewModel.stopPreview()
                            configVersion++
                        }
                    },
                    onDownloadRequested = { modelId ->
                        viewModel.startModelDownload(modelId)?.let { messenger.show(it, FeedbackTone.ERROR) }
                    },
                )
            }
        }
    }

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
fun DefaultEngineBanner(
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
                    text = stringResource(R.string.default_engine_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.default_engine_banner_content),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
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

/**
 * 首页底栏沉浸式朗读入口。
 *
 * 开启时容器在主色与浅色间缓慢往返，形成呼吸态提示（始终保持不透明）；
 * 关闭、异常与加载态保持原有静态配色。只有开启态才创建无限动画，避免无谓的帧驱动。
 */
@Composable
private fun ImmersiveReadingEntryFab(
    storageState: ImmersiveReadingStorageState?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val failure = storageState?.failure != null
    val loading = storageState == null
    val breathing = enabled && !failure && !loading
    val breath = rememberBreathingFraction(breathing)
    val description = when {
        loading -> stringResource(R.string.cd_immersive_button_loading)
        failure -> stringResource(R.string.cd_immersive_button_error)
        breathing -> stringResource(R.string.cd_immersive_button_enabled)
        else -> stringResource(R.string.cd_immersive_button_disabled)
    }
    val (containerColor, contentColor) = when {
        failure -> colors.errorContainer to colors.onErrorContainer
        loading -> colors.surfaceVariant to colors.onSurfaceVariant
        // 保持前景与主色的高对比，仅让容器明暗柔和呼吸，避免图标在中间色丢失对比。
        // 呼吸采用不透明混色而非降低容器 alpha：半透明容器在部分机型上会透出图标区域/底层内容的浅色方块
        breathing -> lerp(colors.primary, colors.surface, 0.22f * breath) to colors.onPrimary
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    FloatingActionButton(
        onClick = onClick,
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Icon(Icons.Rounded.Headphones, contentDescription = description)
    }
}

@Composable
private fun rememberBreathingFraction(active: Boolean): Float {
    if (!active) return 0f
    val transition = rememberInfiniteTransition(label = "immersive_fab_breath")
    val fraction by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "immersive_fab_breath_fraction",
    )
    return fraction
}

/** 首页与配置抽屉共享当前供应商；编辑其他方案时单独持有，离开组合即释放。 */
private data class ProviderResources(
    val api: TtsProviderApi?,
    val configs: ProviderConfigRepository?,
    val voices: VoiceRepository?,
)

@Composable
private fun rememberProviderResources(id: String): ProviderResources {
    val context = LocalContext.current
    val resources = remember(id, context) {
        ProviderResources(
            TtsProviderFactory.createProvider(id),
            TtsProviderFactory.createConfigRepository(id, context),
            TtsProviderFactory.createVoiceRepository(id, context),
        )
    }
    DisposableEffect(resources) {
        onDispose {
            try {
                resources.api?.release()
            } catch (e: Exception) {
                TtsLogger.w("MainScreen: provider release failed: ${e.javaClass.simpleName}")
            }
        }
    }
    return resources
}
