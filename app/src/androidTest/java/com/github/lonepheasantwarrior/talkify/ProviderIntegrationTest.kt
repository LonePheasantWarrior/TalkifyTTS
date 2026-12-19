package com.github.lonepheasantwarrior.talkify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.SearchableVoiceConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.modelId
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProviderIntegrationTest {
    /** 读取设备上的真实资源和偏好设置，不写入测试凭据，也不调用云端接口。 */
    @Test
    fun registeredProvidersLoadMatchingConfigAndVoiceCatalog() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (entry in TtsProviderRegistry.availableProviders) {
            val id = entry.id
            val provider = checkNotNull(TtsProviderFactory.createProvider(id)) { id }
            try {
                val configs = checkNotNull(TtsProviderFactory.createConfigRepository(id, context)) { id }
                val voices = checkNotNull(TtsProviderFactory.createVoiceRepository(id, context)) { id }
                val config = configs.getConfig(id)
                assertEquals(id, provider.createDefaultConfig().javaClass, config.javaClass)
                assertEquals(id, config is SearchableVoiceConfig, voices is SearchableVoiceRepository)
                val ids = voices.voicesFor(entry, config.modelId).map { it.voiceId }
                assertTrue(id, ids.none { it.isBlank() })
                assertEquals(id, ids.size, ids.toSet().size)

                // Android 框架按完整 Voice.name 回查，默认音色必须在同一模型的发现列表中。
                val discovery = provider.discoveryFor(config)
                val names = discovery.getSupportedVoices().map { it.name }.toSet()
                if (names.isNotEmpty()) {
                    val default = discovery.getDefaultVoiceId("zho", "CHN", "", config.voiceId)
                    assertTrue(id, default in names)
                    assertTrue(id, discovery.isVoiceIdCorrect(default))
                }
            } finally {
                provider.release()
            }
        }
    }
}
