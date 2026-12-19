package com.github.lonepheasantwarrior.talkify.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingUpdateResult
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.ImmersiveReadingRepositoryProvider
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.localmodel.DownloadProgress
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.localmodel.LocalModelDownloadController
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.preview.PreviewPlaybackController
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.startup.StartupCoordinator
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.startup.StartupState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 主界面 ViewModel —— 组合根
 *
 * 本身不承载业务状态，仅将独立状态域组合后暴露给 MainScreen：
 * - [StartupCoordinator]：启动检查状态机（网络/权限/电池/更新/默认引擎检测）
 * - [PreviewPlaybackController]：语音预览播放
 * - [LocalModelDownloadController]：本地模型下载进度与冲突管理
 * - 沉浸式朗读状态：首页只消费开关态与异常态（呼吸按钮），切换供应商时退出该模式
 *
 * 供应商配置面板开关与系统设置跳转属于界面编排职责，保留在此处。
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val logTag = "MainViewModel"
    private val context = application

    private val startup = StartupCoordinator(application, viewModelScope)
    private val previewPlayback = PreviewPlaybackController()
    private val modelDownload = LocalModelDownloadController(application)
    private val immersiveReadingRepository: ImmersiveReadingRepository =
        ImmersiveReadingRepositoryProvider.get(application)

    // --- 启动流程状态（委托 StartupCoordinator）---
    val startupState: StateFlow<StartupState> = startup.startupState
    val isDefaultEngine: StateFlow<Boolean> = startup.isDefaultEngine

    // --- 语音预览状态（委托 PreviewPlaybackController）---
    val isPreviewPlaying: StateFlow<Boolean> = previewPlayback.isPreviewPlaying
    val previewErrorMessage: StateFlow<String?> = previewPlayback.previewErrorMessage
    val previewWaveform: StateFlow<FloatArray> = previewPlayback.previewWaveform

    // --- 沉浸式朗读状态（首页仅用于入口按钮的开启呼吸态与异常态）---
    val immersiveReadingStorageState: StateFlow<ImmersiveReadingStorageState?> = immersiveReadingRepository.state
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    // --- 下载进度状态（委托 LocalModelDownloadController）---
    val downloadProgress: StateFlow<DownloadProgress?> = modelDownload.downloadProgress

    /** 最近一次下载失败的原因（P1-6 失败提示用） */
    val downloadFailureMessage: String?
        get() = modelDownload.lastFailureMessage

    // --- 配置面板状态 ---
    // 编辑目标独立于当前朗读供应商，修复其他方案时不应改变主路由。
    private val _configProviderId = MutableStateFlow<String?>(null)
    val configProviderId: StateFlow<String?> = _configProviderId.asStateFlow()

    fun openConfigSheet(providerId: String) {
        _configProviderId.value = providerId
    }

    /**
     * 切换主供应商后退出沉浸式朗读模式，让新供应商立即接管系统朗读。
     * 方案与角色配置保持不变，用户可随时在沉浸式朗读页重新开启。
     */
    fun onProviderSwitched() {
        previewPlayback.release()
        viewModelScope.launch {
            val result = immersiveReadingRepository.update { it.disabledOnProviderSwitch() }
            if (result is ImmersiveReadingUpdateResult.Failure) {
                TtsLogger.w(
                    "Failed to close immersive reading on provider switch: ${result.failure}",
                    logTag,
                )
            }
        }
    }

    fun closeConfigSheet() {
        _configProviderId.value = null
    }

    // --- 委托：启动流程 ---

    fun refreshDefaultEngineStatus() = startup.refreshDefaultEngineStatus()

    fun onNetworkBlockedAcknowledged() = startup.onNetworkBlockedAcknowledged()

    fun retryStartupCheck() = startup.startStartupSequence()

    fun hasRequestedNotificationPermission(): Boolean =
        startup.hasRequestedNotificationPermission()

    fun markNotificationPermissionRequested() =
        startup.markNotificationPermissionRequested()

    fun onNotificationPermissionResult() = startup.onNotificationPermissionResult()

    fun onSkipNotificationPermission() = startup.onSkipNotificationPermission()

    fun onBatteryOptimizationResult() = startup.onBatteryOptimizationResult()

    fun onBatteryOptimizationSkipped() = startup.onBatteryOptimizationSkipped()

    fun onBatteryOptimizationDialogDismissed() = startup.onBatteryOptimizationDialogDismissed()

    fun onUpdateDialogDismissed() = startup.onUpdateDialogDismissed()

    // --- 委托：语音预览 ---

    fun playPreview(
        providerId: String,
        text: String,
        config: BaseProviderConfig,
        voiceOverride: String? = null,
    ) = previewPlayback.playPreview(providerId, text, config, voiceOverride)

    fun stopPreview() = previewPlayback.stopPreview()

    fun clearPreviewError() = previewPlayback.clearPreviewError()

    // --- 委托：本地模型下载 ---

    fun startModelDownload(modelId: String): String? = modelDownload.startModelDownload(modelId)

    fun checkLocalModelPlayable(modelId: String?): String? =
        modelDownload.checkLocalModelPlayable(modelId)

    fun clearDownloadProgress() = modelDownload.clearDownloadProgress()

    // --- 系统设置跳转 ---

    fun openNetworkSettings() {
        try {
            // 联网面板为轻量弹层，可直接开关 Wi-Fi/流量，关闭后立即回到应用触发网络重查
            val action = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            } else {
                Settings.ACTION_WIRELESS_SETTINGS
            }
            context.startActivity(Intent(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            TtsLogger.e("Internet connectivity panel unavailable, falling back", e, logTag)
            try {
                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (inner: Exception) {
                TtsLogger.e("Failed to open network settings", inner, logTag)
                openSystemSettings()
            }
        }
    }

    fun openSystemSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            TtsLogger.e("Failed to open settings", e, logTag)
        }
    }

    fun openTtsSettings() {
        try {
            val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            TtsLogger.e("Failed to open TTS settings", e, logTag)
            openSystemSettings()
        }
    }

    fun openNotificationSettings() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return openSystemSettings()
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            openSystemSettings()
        }
    }

    override fun onCleared() {
        TtsLogger.d(logTag) { "ViewModel cleared, releasing resources" }
        modelDownload.unregister()
        previewPlayback.release()
    }
}
