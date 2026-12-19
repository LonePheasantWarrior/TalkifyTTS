package com.github.lonepheasantwarrior.talkify.service

import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.immersive.ImmersiveReadingParser
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechPlanBuilder
import com.github.lonepheasantwarrior.talkify.domain.immersive.TtsRoutingPolicy
import com.github.lonepheasantwarrior.talkify.domain.repository.AppConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.notification.NotificationIds
import com.github.lonepheasantwarrior.talkify.infrastructure.app.notification.TalkifyNotifications
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.ImmersiveReadingRepositoryProvider
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.TelemetryIds
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.TtsTelemetryTracker
import com.github.lonepheasantwarrior.talkify.service.delivery.SpeechPlanExecutor
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisCallbackConsumer
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge
import com.github.lonepheasantwarrior.talkify.service.provider.ProviderPool
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderApi
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import com.github.lonepheasantwarrior.talkify.service.provider.impl.LocalModelProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Talkify TTS 服务
 *
 * 实现 [TextToSpeechService]，作为系统 TTS 框架与本应用供应商之间的桥梁。
 *
 * 本版本在保留单音色外部行为的前提下，把交付层重构为：
 * - 供应商回调线程经 [SynthesisDeliveryBridge] 有界入队；
 * - `onSynthesizeText` 所在线程串行消费并调用 [SynthesisCallback]；
 * - 单音色与沉浸式朗读共用 [SpeechPlanExecutor]，沉浸式朗读逐段设置 `voiceOverride`；
 * - 所有系统发现入口（语言/音色/CHECK 数据）使用同一个生效配置解析器。
 *
 * 供应商生命周期使用引用计数池：并发 discovery 与合成切换不会被
 * release 掉另一个线程正在使用的实例。
 */
class TalkifyTtsService : TextToSpeechService() {

    private val destroyed = AtomicBoolean(false)

    private var wakeLock: PowerManager.WakeLock? = null

    // API 29+ 使用低延迟模式；API 24-28 仅有 HIGH_PERF 可用（高版本已标记废弃）
    @Suppress("DEPRECATION")
    private val wifiLock: WifiManager.WifiLock by lazy {
        val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiManager.createWifiLock(mode, "Talkify:WifiLock")
    }

    // 前台状态与延迟退出任务仅在主线程读写。
    private var isForegroundServiceRunning = false

    @Volatile
    private var appConfigRepository: AppConfigRepository? = null

    @Volatile
    private var immersiveReadingRepository: ImmersiveReadingRepository? = null

    private val activeRequest = AtomicReference<ActiveRequest?>()
    private val providerPool = ProviderPool()
    private val targets = RuntimeTargetResolver(providerPool, ::getConfig)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** onStop/onDestroy 递增；用于关闭“准备阶段尚未登记 activeRequest”的取消窗口 */
    private val stopGeneration = java.util.concurrent.atomic.AtomicLong(0)

    override fun onCreate() {
        super.onCreate()
        TtsLogger.i("TalkifyTtsService onCreate")
        initializeWakeLock()
        initializeRepositories()
        serviceScope.launch {
            withDiscoveryTarget { target ->
                val local = target.provider as? LocalModelProvider ?: return@withDiscoveryTarget
                val model = (target.config as? LocalModelConfig)?.modelId
                local.warmUp(model?.takeIf { it.isNotBlank() } ?: local.getDefaultModelId())
            }
        }
    }

    // ==================== 生命周期/通知 ====================

    private fun initializeWakeLock() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Talkify:TtsServiceWakeLock"
        ).apply { setReferenceCounted(false) }
        TtsLogger.d("WakeLock initialized")
    }

    private fun acquireWifiLock() {
        try {
            if (!wifiLock.isHeld) {
                wifiLock.acquire()
                TtsLogger.d("WifiLock acquired")
            }
        } catch (e: Exception) {
            TtsLogger.e("Failed to acquire WifiLock", e)
        }
    }

    private fun releaseWifiLock() {
        try {
            if (wifiLock.isHeld) {
                wifiLock.release()
                TtsLogger.d("WifiLock released")
            }
        } catch (e: Exception) {
            TtsLogger.e("Failed to release WifiLock", e)
        }
    }

    private fun acquireWakeLock() {
        wakeLock?.let {
            if (!it.isHeld) {
                it.acquire(10 * 60 * 1000L)
                TtsLogger.d("WakeLock acquired")
            }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                TtsLogger.d("WakeLock released")
            }
        }
    }

    private fun enterForegroundState() {
        if (destroyed.get()) return
        foregroundIdleHandler.removeCallbacks(exitForegroundRunnable)
        if (!isForegroundServiceRunning) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NotificationIds.PLAYBACK,
                        TalkifyNotifications.playbackForeground(this),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(
                        NotificationIds.PLAYBACK,
                        TalkifyNotifications.playbackForeground(this)
                    )
                }
                isForegroundServiceRunning = true
                TtsLogger.d("Foreground service started")
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is android.app.ForegroundServiceStartNotAllowedException
                ) {
                    TtsLogger.w("Cannot start foreground service from background, continuing without foreground status")
                } else {
                    TtsLogger.w("Failed to start foreground service: ${e.message}")
                    notifyOnce("foreground_failed", getString(R.string.tts_error_foreground_service_failed))
                }
                isForegroundServiceRunning = false
            }
        }
    }

    private fun exitForegroundState() {
        if (isForegroundServiceRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForegroundServiceRunning = false
            TtsLogger.d("Foreground service stopped")
        }
    }

    private fun scheduleForegroundIdleExit() {
        if (destroyed.get()) return
        foregroundIdleHandler.removeCallbacks(exitForegroundRunnable)
        foregroundIdleHandler.postDelayed(exitForegroundRunnable, FOREGROUND_IDLE_EXIT_DELAY_MS)
    }

    private val foregroundIdleHandler = Handler(Looper.getMainLooper())
    private val exitForegroundRunnable = Runnable { exitForegroundState() }

    /** 运行时提醒（同类 key 的限频由通知门面统一负责） */
    private fun notifyOnce(key: String, message: String) {
        TalkifyNotifications.notifyRuntimeAlert(this, key, message)
    }

    private companion object {
        const val FOREGROUND_IDLE_EXIT_DELAY_MS = 10_000L
        const val REQUEST_TIMEOUT_MS = 120_000L

        /** 框架 callback.stop() 先于 onStop() 回调服务，失败提交前等待停止信号落地。 */
        const val STOP_SETTLE_TIMEOUT_MS = 100L
    }

    // ==================== 仓储 ====================

    private val providerConfigRepositoryMap: MutableMap<String, ProviderConfigRepository> =
        ConcurrentHashMap()

    private fun getProviderConfigRepository(providerId: String): ProviderConfigRepository? {
        providerConfigRepositoryMap[providerId]?.let { return it }
        val repository = TtsProviderFactory.createConfigRepository(providerId, applicationContext)
        if (repository == null) {
            TtsLogger.e("Unknown provider ID: $providerId, config repository unavailable")
            return null
        }
        providerConfigRepositoryMap[providerId] = repository
        return repository
    }

    private fun getConfig(providerId: String): BaseProviderConfig? =
        getProviderConfigRepository(providerId)?.getConfig(providerId)

    private fun initializeRepositories() {
        TtsLogger.d("Initializing repositories")
        try {
            appConfigRepository = SharedPreferencesAppConfigRepository(applicationContext)
            immersiveReadingRepository = ImmersiveReadingRepositoryProvider.get(applicationContext)
            TtsLogger.i("Repositories initialized successfully")
        } catch (e: Exception) {
            TtsLogger.e("Failed to initialize repositories", e)
            notifyOnce("init_failed", getString(R.string.tts_error_init_failed))
        }
    }

    private fun mainProviderId(): String = try {
        appConfigRepository?.getSelectedProviderId() ?: TtsProviderRegistry.defaultProvider.id
    } catch (e: Exception) {
        TtsLogger.e("Failed to read selected provider", e)
        TtsProviderRegistry.defaultProvider.id
    }

    private fun acquireTarget(): RuntimeTarget =
        targets.acquire(mainProviderId(), immersiveReadingRepository.readRoutingSnapshot())

    private fun withDiscoveryTarget(block: (DiscoveryTarget) -> Unit) {
        try {
            acquireTarget().use { target ->
                val provider = target.provider ?: return
                block(DiscoveryTarget(provider, target.config, target.profile))
            }
        } catch (e: Exception) {
            TtsLogger.e("Discovery target failed: ${e.javaClass.simpleName}", e)
        }
    }

    private data class DiscoveryTarget(
        val provider: TtsProviderApi,
        val config: BaseProviderConfig?,
        val profile: ReadingProfile?,
    ) {
        val discovery get() = provider.discoveryFor(config)
    }

    private fun notifyFallbackOnce(fallback: TtsRoutingPolicy.Fallback) {
        val key = "fallback_${fallback.reason.name}"
        val message = when (fallback.reason) {
            TtsRoutingPolicy.FallbackReason.SETTINGS_UNREADABLE ->
                getString(R.string.immersive_fallback_settings_unreadable)
            TtsRoutingPolicy.FallbackReason.PROVIDER_NOT_CONFIGURED,
            TtsRoutingPolicy.FallbackReason.MODEL_NOT_READY ->
                getString(R.string.immersive_fallback_provider_unavailable)
            TtsRoutingPolicy.FallbackReason.VOICE_UNAVAILABLE,
            TtsRoutingPolicy.FallbackReason.OUTPUT_FORMAT_UNKNOWN,
            TtsRoutingPolicy.FallbackReason.OUTPUT_FORMAT_MISMATCH ->
                getString(R.string.immersive_fallback_voice_incompatible)
            else -> getString(R.string.immersive_fallback_single_voice)
        }
        notifyOnce(key, message)
    }

    // ==================== 语言/音色发现 ====================

    override fun onIsLanguageAvailable(
        lang: String?,
        country: String?,
        variant: String?,
    ): Int {
        val locale = buildLocaleSafely(lang, country, variant)
        if (locale == null) {
            TtsLogger.w("onIsLanguageAvailable: invalid locale tags [lang: $lang, country: $country, variant: $variant]")
            return TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (isLanguageSupported(locale.language)) {
            return TextToSpeech.LANG_AVAILABLE
        }
        return TextToSpeech.LANG_NOT_SUPPORTED
    }

    private fun isLanguageSupported(lang: String): Boolean {
        var supported = false
        withDiscoveryTarget { target ->
            supported = target.discovery.getSupportedLanguages().contains(TtsLanguages.languageCode(lang))
        }
        return supported
    }

    override fun onLoadLanguage(
        lang: String?,
        country: String?,
        variant: String?,
    ): Int {
        val locale = buildLocaleSafely(lang, country, variant)
        if (locale == null) return TextToSpeech.LANG_NOT_SUPPORTED
        return if (isLanguageSupported(locale.language)) {
            if (!country.isNullOrBlank()) {
                TextToSpeech.LANG_COUNTRY_AVAILABLE
            } else {
                TextToSpeech.LANG_AVAILABLE
            }
        } else {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun buildLocaleSafely(lang: String?, country: String?, variant: String?): Locale? {
        if (lang == null) return null
        return try {
            when {
                country != null && variant != null -> Locale.Builder()
                    .setLanguage(lang)
                    .setRegion(convertToValidRegionCode(country))
                    .setVariant(variant)
                    .build()

                country != null -> Locale.Builder()
                    .setLanguage(lang)
                    .setRegion(convertToValidRegionCode(country))
                    .build()

                else -> Locale.Builder().setLanguage(lang).build()
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private val iso3ToIso2Region: Map<String, String> by lazy {
        buildMap {
            for (iso2 in Locale.getISOCountries()) {
                val iso3 = Locale.Builder().setRegion(iso2).build().isO3Country
                if (iso3.isNotEmpty()) put(iso3, iso2)
            }
        }
    }

    private fun convertToValidRegionCode(country: String): String {
        val normalized = country.uppercase(Locale.US)
        if (normalized.length != 3) return normalized
        return iso3ToIso2Region[normalized] ?: normalized
    }

    override fun onGetLanguage(): Array<String> {
        var result = arrayOf("", "", "")
        withDiscoveryTarget { target ->
            val config = target.config
            if (config != null && target.provider.isConfigured(config)) {
                result = target.discovery.getDefaultLanguage()
            }
        }
        return result
    }

    override fun onGetVoices(): List<Voice> {
        var voices: List<Voice> = emptyList()
        withDiscoveryTarget { target ->
            voices = target.discovery.getSupportedVoices()
        }
        return voices
    }

    override fun onGetDefaultVoiceNameFor(
        lang: String?,
        country: String?,
        variant: String?,
    ): String? {
        val languageCode = lang?.let(TtsLanguages::languageCode) ?: return null
        var voiceName: String? = null
        withDiscoveryTarget { target ->
            val currentVoiceId = target.profile?.narratorVoice?.voiceId
                ?: target.config?.voiceId?.takeIf { it.isNotBlank() }
            voiceName = target.discovery.getDefaultVoiceId(
                languageCode, country, variant, currentVoiceId
            )
        }
        return voiceName
    }

    private fun isVoiceIdCorrect(voiceId: String?): Int {
        var correct = false
        withDiscoveryTarget { target ->
            correct = target.discovery.isVoiceIdCorrect(voiceId)
        }
        return if (correct) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    }

    override fun onIsValidVoiceName(voiceName: String?): Int = isVoiceIdCorrect(voiceName)

    override fun onLoadVoice(voiceName: String?): Int = isVoiceIdCorrect(voiceName)

    // ==================== 合成入口 ====================

    override fun onSynthesizeText(
        request: SynthesisRequest?,
        callback: SynthesisCallback?,
    ) {
        val generationAtStart = stopGeneration.get()
        if (request == null || callback == null) {
            TtsLogger.e("onSynthesizeText: null request or callback")
            return
        }
        processRequestSynchronously(request, callback, generationAtStart)
    }

    private fun processRequestSynchronously(
        request: SynthesisRequest,
        callback: SynthesisCallback,
        generationAtStart: Long,
    ) {
        val cancelled = AtomicBoolean(false)
        val requestStopped = { cancelled.get() || destroyed.get() || stopGeneration.get() != generationAtStart }
        if (requestStopped()) return
        val consumer = SynthesisCallbackConsumer(callback, STOP_SETTLE_TIMEOUT_MS, requestStopped)
        val text = request.charSequenceText?.toString()
        val startNanos = System.nanoTime()
        if (text.isNullOrBlank()) {
            // 空文本常被客户端当作“清空队列”的惯用法：框架对未 start 的 done() 会派发 onDone，
            // 客户端若把它当成上一段完成会推进自己的进度。这里不触发任何框架回调。
            val attempt = TtsTelemetryTracker.begin(mainProviderId(), 0)
            attempt.markIgnored("empty_text")
            attempt.report()
            return
        }

        val target = try {
            acquireTarget()
        } catch (e: Exception) {
            // 配置/供应商校验异常按单音色可用性失败处理，不能让 SynthThread 崩溃
            TtsLogger.e("Resolve request target failed: ${e.javaClass.simpleName}", e)
            RuntimeTarget(mainProviderId())
        }

        val attempt = TtsTelemetryTracker.begin(target.providerId, text.length)
        if (target.profile != null) attempt.markImmersiveReading()
        var active: ActiveRequest? = null
        var blockedByConfiguration = false

        try {
            attempt.updateTextLength(text.length)
            attempt.markPreparationStarted()
            if (requestStopped()) {
                attempt.markCancelled("stopped_before_start")
                return
            }

            // 前置配置校验必须先于前台状态与唤醒锁：配置不完整时并未开始朗读，
            // 不能出现“Talkify 正在朗读”的常驻通知（否则与错误提醒并存，误导用户）。
            // 同时此路径不调用 consumer.fail：
            // 阅读类客户端（如 Legado）把 onError 当作当前段落完成并自动跳到下一段，
            // 配置错误时逐段提交 onError 会让朗读进度快速推进、丢掉阅读位置。
            // 保持请求不产生框架终态（未 start 的请求框架也不会补 done），客户端会停在
            // 当前段落等待，且只展示唯一的可操作提醒通知。
            val providerInstance = target.provider
            if (providerInstance == null) {
                attempt.markError("no_provider", TtsTelemetryTracker.STAGE_PREPARATION)
                notifyOnce("no_provider", getString(R.string.tts_error_provider_not_ready))
                blockedByConfiguration = true
                return
            }
            val config = target.config
            if (config == null) {
                attempt.markError("config_unavailable", TtsTelemetryTracker.STAGE_PREPARATION)
                notifyOnce("not_configured", getString(R.string.tts_error_config_not_ready))
                blockedByConfiguration = true
                return
            }
            if (!providerInstance.isConfigured(config)) {
                attempt.markError("not_configured", TtsTelemetryTracker.STAGE_PREPARATION)
                val reason = providerInstance.validateConfig(config)
                notifyOnce("not_configured", reason ?: getString(R.string.tts_error_config_not_ready))
                blockedByConfiguration = true
                return
            }
            val validationError = providerInstance.validateConfig(config)
            if (validationError != null) {
                attempt.markError("invalid_config", TtsTelemetryTracker.STAGE_PREPARATION)
                notifyOnce("invalid_config", validationError)
                blockedByConfiguration = true
                return
            }

            val profile = target.profile
            val plan = if (profile != null) {
                ImmersiveReadingParser.parse(text, profile).plan
            } else {
                SpeechPlanBuilder.narration(text)
            }
            if (!plan.hasReadableContent || plan.segments.isEmpty()) {
                attempt.markError("no_readable_text", TtsTelemetryTracker.STAGE_SYNTHESIS)
                consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
                return
            }
            if (requestStopped()) {
                attempt.markCancelled("stopped_before_start")
                return
            }

            acquireWakeLock()
            acquireWifiLock()
            foregroundIdleHandler.post { enterForegroundState() }
            // 回退提醒只在主链路真正可合成时提示；主链路本身未配置时统一由上面的
            // 配置提醒告知，避免同一故障连续弹出两条不同提醒。
            target.fallback?.let(::notifyFallbackOnce)

            if (profile == null && config.voiceId.isNotBlank() && !request.voiceName.isNullOrEmpty()) {
                if (config.voiceId != request.voiceName) {
                    TtsLogger.w("Synthesize: request voice differs from configured voice (ignored)")
                }
            }

            val model = TelemetryIds.model(
                providerInstance.getEffectiveModelId(config),
                providerInstance.getDefaultModelId(),
                providerInstance.getKnownModelIds(),
            )
            val voice = if (profile != null) {
                // 沉浸式朗读没有单一“生效音色”；不伪装成某个角色声音
                TelemetryIds.immersiveReadingVoice()
            } else {
                val discovery = providerInstance.discoveryFor(config)
                TelemetryIds.voice(
                    providerInstance.getEffectiveVoiceId(config),
                    discovery::isVoiceIdCorrect,
                    forcedCustom = config.hasPrivateVoiceIds,
                )
            }
            attempt.updateMetadata(model, voice)

            val params = SynthesisParams(
                pitch = request.pitch.toFloat(),
                speechRate = request.speechRate.toFloat(),
                // 带上地区信息，供阿里云方言/粤语 language_hints 等按地区判定的映射使用
                language = TtsLanguages.requestTag(request.language, request.country),
            )
            val expectedAudioConfig = target.audioConfig

            attempt.markSynthesisStarted()
            val session = ActiveRequest(generationAtStart, providerInstance, cancelled)
            active = session
            activeRequest.set(session)
            if (requestStopped()) {
                attempt.markCancelled()
                return
            }
            SpeechPlanExecutor(session.scope).start(
                SpeechPlanExecutor.Config(
                    provider = providerInstance,
                    providerConfig = config,
                    params = params,
                    plan = plan,
                    bridge = session.bridge,
                    expectedAudioConfig = expectedAudioConfig,
                    timeoutMs = REQUEST_TIMEOUT_MS,
                ),
                isCancelled = requestStopped,
            )
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000
            val remainingMs = (REQUEST_TIMEOUT_MS - elapsedMs).coerceAtLeast(0)
            val result = consumer.deliver(session.bridge, remainingMs)
            if (result.providerCompleted) attempt.markProviderCompleted()
            result.firstSampleRate?.let { attempt.markFirstAudio(it) }
            attempt.recordAudioDelivered(result.audioBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

            if (requestStopped()) {
                attempt.markCancelled()
                return
            }
            when (result.status) {
                SynthesisCallbackConsumer.Status.SUCCESS -> {
                    val doneResult = consumer.complete()
                    if (doneResult == null) {
                        attempt.markCancelled()
                        return
                    }
                    if (doneResult != TextToSpeech.SUCCESS) {
                        attempt.markFrameworkFailure("done_$doneResult")
                    } else {
                        attempt.markSuccess()
                    }
                }

                SynthesisCallbackConsumer.Status.TIMEOUT -> {
                    attempt.markTimeout()
                    consumer.fail(TextToSpeech.ERROR_NETWORK_TIMEOUT)
                    notifyOnce(
                        "request_timeout",
                        TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_NETWORK_TIMEOUT)
                    )
                }

                SynthesisCallbackConsumer.Status.ERROR -> {
                    attempt.markError("synthesis_error", TtsTelemetryTracker.STAGE_SYNTHESIS)
                    consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
                    // 通知只给按错误码映射的安全文案，不透传供应商错误正文（可能含响应体/请求细节）
                    val message = if (profile != null) {
                        getString(R.string.immersive_error_synthesis_failed)
                    } else {
                        TtsErrorCode.getErrorMessage(
                            TtsErrorCode.inferErrorCodeFromMessage(result.errorMessage.orEmpty())
                        )
                    }
                    notifyOnce("synthesis_error", message)
                }

                SynthesisCallbackConsumer.Status.FORMAT_MISMATCH -> {
                    attempt.markError("audio_format_mismatch", TtsTelemetryTracker.STAGE_SYNTHESIS)
                    consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
                    notifyOnce(
                        "format_mismatch",
                        getString(R.string.immersive_error_audio_format)
                    )
                }

                SynthesisCallbackConsumer.Status.NO_AUDIO -> {
                    attempt.markError("empty_audio", TtsTelemetryTracker.STAGE_SYNTHESIS)
                    consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
                }

                SynthesisCallbackConsumer.Status.FRAMEWORK_REJECTED -> {
                    attempt.markFrameworkFailure(
                        result.frameworkDetail ?: "framework_rejected"
                    )
                    // 框架 start/audioAvailable 返回失败时，回调内部已是 STOPPED 或框架错误态，
                    // 由框架在 onSynthesizeText 返回后自行派发；这里再 error() 会覆盖状态。
                    if (!result.frameworkTerminalHandled) {
                        consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
                    }
                }

                SynthesisCallbackConsumer.Status.CANCELLED -> {
                    // 用户 stop 已在上方处理；桥因线程中断等内部原因取消时没有框架 onStop。
                    attempt.markError("delivery_cancelled")
                    consumer.fail(TextToSpeech.ERROR_SERVICE)
                }
            }
        } catch (_: InterruptedException) {
            TtsLogger.w("Synthesis interrupted")
            attempt.markError("InterruptedException")
            consumer.fail(TextToSpeech.ERROR_SERVICE)
            Thread.currentThread().interrupt()
        } catch (_: CancellationException) {
            TtsLogger.i("Synthesis cancelled")
            if (requestStopped()) {
                attempt.markCancelled()
            } else {
                attempt.markError("synthesis_cancelled")
                consumer.fail(TextToSpeech.ERROR_SERVICE)
            }
        } catch (e: Exception) {
            TtsLogger.e("Critical error in processRequestSynchronously", e)
            attempt.markError(e.javaClass.simpleName)
            consumer.fail(TextToSpeech.ERROR_SYNTHESIS)
            notifyOnce("critical_error", getString(R.string.immersive_error_synthesis_failed))
        } finally {
            active?.let {
                activeRequest.compareAndSet(it, null)
                it.cancel()
            }
            target.close()
            if (blockedByConfiguration) {
                // 前置失败可能发生在上一轮朗读刚结束的 10 秒保留窗口内；立即撤下
                // “正在朗读”通知，保证用户看到的只有配置提醒。
                foregroundIdleHandler.post { exitForegroundState() }
            } else {
                foregroundIdleHandler.post { scheduleForegroundIdleExit() }
            }
            releaseWifiLock()
            releaseWakeLock()
            attempt.report()
        }
    }

    /** 桥、生产协程和供应商停止操作归同一个请求所有。归还租约前须等并发 stop 退出。 */
    private class ActiveRequest(
        val generation: Long,
        private val provider: TtsProviderApi,
        private val cancelled: AtomicBoolean,
    ) {
        val bridge = SynthesisDeliveryBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Synchronized
        fun cancel() {
            if (cancelled.getAndSet(true)) return
            bridge.cancel()
            scope.cancel()
            try {
                provider.stop()
            } catch (e: Exception) {
                TtsLogger.w("Provider stop failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun cancelActiveSynthesis() {
        val generation = stopGeneration.incrementAndGet()
        activeRequest.get()?.takeIf { it.generation < generation }?.cancel()
    }

    override fun onDestroy() {
        TtsLogger.i("TalkifyTtsService onDestroy")
        destroyed.set(true)
        cancelActiveSynthesis()
        serviceScope.cancel()
        providerPool.close()
        appConfigRepository = null
        immersiveReadingRepository = null
        foregroundIdleHandler.removeCallbacks(exitForegroundRunnable)
        releaseWifiLock()
        releaseWakeLock()
        exitForegroundState()
        TtsTelemetryTracker.flushMetrics()
        super.onDestroy()
    }

    override fun onStop() {
        cancelActiveSynthesis()
        TtsLogger.d("onStop called")
        TtsTelemetryTracker.flushMetrics()
    }
}
