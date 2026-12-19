package com.github.lonepheasantwarrior.talkify.ui.viewmodel.preview

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.TtsPreviewPlayer
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 语音预览控制器
 *
 * 管理 [TtsPreviewPlayer] 的生命周期与预览播放状态，
 * 与启动检查、模型下载等状态域相互独立。
 */
class PreviewPlaybackController {

    private val logTag = "PreviewPlaybackController"

    private var previewPlayer: TtsPreviewPlayer? = null
    private var currentPreviewProviderId: String? = null

    private val _isPreviewPlaying = MutableStateFlow(false)
    val isPreviewPlaying: StateFlow<Boolean> = _isPreviewPlaying.asStateFlow()

    private val _previewErrorMessage = MutableStateFlow<String?>(null)
    val previewErrorMessage: StateFlow<String?> = _previewErrorMessage.asStateFlow()

    private val emptyWaveform = FloatArray(TtsPreviewPlayer.WAVE_POINTS)
    private val _previewWaveform = MutableStateFlow(emptyWaveform)
    val previewWaveform: StateFlow<FloatArray> = _previewWaveform.asStateFlow()

    fun playPreview(
        providerId: String,
        text: String,
        config: BaseProviderConfig,
        voiceOverride: String? = null,
    ) {
        if (previewPlayer == null || currentPreviewProviderId != providerId) {
            TtsLogger.d(logTag) { "Initializing preview player for provider: $providerId" }
            previewPlayer?.release()
            previewPlayer = TtsPreviewPlayer(providerId).apply {
                setAmplitudeListener { waveform -> _previewWaveform.value = waveform }
                setStateListener { state, errorMessage ->
                    _isPreviewPlaying.value = state == TtsPreviewPlayer.STATE_PLAYING
                    if (state == TtsPreviewPlayer.STATE_ERROR) {
                        _previewErrorMessage.value = errorMessage
                    }
                }
            }
            currentPreviewProviderId = providerId
        }

        // 清除之前的错误信息
        _previewErrorMessage.value = null
        _previewWaveform.value = emptyWaveform
        // 首页选中音色是试听级覆盖，不写回持久配置（与沉浸式朗读共用请求级覆盖机制）
        previewPlayer?.speak(
            text,
            config,
            SynthesisParams(language = "Auto", voiceOverride = voiceOverride?.takeIf { it.isNotBlank() }),
        )
    }

    fun stopPreview() {
        previewPlayer?.stop()
    }

    fun clearPreviewError() {
        _previewErrorMessage.value = null
    }

    fun release() {
        previewPlayer?.release()
        previewPlayer = null
        currentPreviewProviderId = null
        _isPreviewPlaying.value = false
        _previewWaveform.value = emptyWaveform
        _previewErrorMessage.value = null
    }
}
