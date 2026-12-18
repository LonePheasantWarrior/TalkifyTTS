package com.github.lonepheasantwarrior.talkify

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.ImmersiveReadingRepositoryProvider
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.service.RuntimeTargetResolver
import com.github.lonepheasantwarrior.talkify.service.TtsLanguages
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.provider.ProviderPool
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import com.github.lonepheasantwarrior.talkify.service.readRoutingSnapshot

/**
 * TTS 数据检查 Activity
 *
 * 响应系统或其他应用的 CHECK_TTS_DATA 请求，返回**当前生效供应商**支持的语言列表。
 * 生效供应商与系统发现/合成入口使用同一决策：沉浸式朗读开启且方案有效时使用方案
 * 绑定供应商，否则使用主界面普通供应商。方案音色/格式不兼容时回退普通单音色。
 *
 * 配置读取在后台线程完成并有界；Activity 完成前不会阻塞主线程等待磁盘。
 */
class TalkifyCheckDataActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        TtsLogger.d("CHECK_TTS_DATA: TalkifyCheckDataActivity started")
        super.onCreate(savedInstanceState)

        Thread {
            val result = runCatching { resolveEffectiveProvider() }
            if (result.isFailure) {
                TtsLogger.e("CHECK_TTS_DATA: resolve failed", result.exceptionOrNull())
            }
            val target = result.getOrNull()
            if (target == null || !target.configured) {
                TtsLogger.i("CHECK_TTS_DATA: effective provider is not configured, returning FAIL")
                finishWithResult(TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL, null)
                return@Thread
            }
            val supportedLanguages = target.languages
            // 客户端可携带 EXTRA_CHECK_VOICE_DATA_FOR 只询问特定 locale；
            // 未携带时报告全量支持语言。
            @Suppress("DEPRECATION")
            val requested = intent?.getStringArrayListExtra(TextToSpeech.Engine.EXTRA_CHECK_VOICE_DATA_FOR)
                ?: intent?.getStringExtra(TextToSpeech.Engine.EXTRA_CHECK_VOICE_DATA_FOR)?.let(::listOf)
            val (available, unavailable) =
                TtsLanguages.partition(supportedLanguages, requested)
            val returnData = Intent()
            returnData.putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, available
            )
            returnData.putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, unavailable
            )
            finishWithResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, returnData)
        }.start()
    }

    private data class Target(
        val configured: Boolean,
        val languages: Set<String>,
    )

    /**
     * 读取沉浸式朗读快照并决策生效供应商，随后创建一次 Provider 校验配置、取语言表。
     */
    private fun resolveEffectiveProvider(): Target {
        val appConfigRepository = SharedPreferencesAppConfigRepository(this)
        val mainProviderId = appConfigRepository.getSelectedProviderId()
            ?: TtsProviderRegistry.defaultProvider.id
        val state = ImmersiveReadingRepositoryProvider.get(applicationContext).readRoutingSnapshot()
        return ProviderPool().use { pool ->
            val resolver = RuntimeTargetResolver(pool) { id ->
                TtsProviderFactory.createConfigRepository(id, applicationContext)?.getConfig(id)
            }
            resolver.acquire(mainProviderId, state).use { target ->
                val provider = target.provider
                val configured = target.config != null && provider?.isConfigured(target.config) == true
                Target(configured, provider?.discoveryFor(target.config)?.getSupportedLanguages().orEmpty())
            }
        }
    }

    private fun finishWithResult(resultCode: Int, data: Intent?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            setResult(resultCode, data)
            finish()
        }
    }
}
