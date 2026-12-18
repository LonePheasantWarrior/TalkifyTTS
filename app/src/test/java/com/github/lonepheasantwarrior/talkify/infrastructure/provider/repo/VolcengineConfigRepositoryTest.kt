package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [VolcengineConfigRepository] 字段读写与旧版配置迁移单测。
 *
 * 存储后端使用内存实现，不依赖 Android API。
 */
class VolcengineConfigRepositoryTest {

    private class InMemoryKeyValueStore : KeyValueStore {
        val map = LinkedHashMap<String, Any?>()

        override val all: Map<String, Any?> get() = map.toMap()
        override fun getString(key: String): String? = map[key] as? String
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defaultValue

        override fun edit(transform: (KeyValueStore.Editor) -> Unit) {
            val pending = LinkedHashMap<String, Any?>()
            val removed = mutableSetOf<String>()
            transform(object : KeyValueStore.Editor {
                override fun putString(key: String, value: String) { pending[key] = value }
                override fun putBoolean(key: String, value: Boolean) { pending[key] = value }
                override fun remove(key: String) { removed += key }
            })
            removed.forEach { map.remove(it) }
            map.putAll(pending)
        }
    }

    private val providerId = ProviderIds.Volcengine.providerId

    @Test
    fun `roundtrips 3_0 config including style instruction`() {
        val store = InMemoryKeyValueStore()
        val repo = VolcengineConfigRepository(store)
        val config = VolcengineConfig(
            apiKey = "key",
            voiceId = "multi_female_tuanzi_v3_uranus_bigtts",
            apiUrl = "https://proxy.example.com/tts",
            modelId = "doubao-seed-tts-3.0-custom",
            styleInstruction = "用温柔的语气朗读",
        )

        repo.saveConfig(providerId, config)

        assertEquals(config, repo.getConfig(providerId))
    }

    @Test
    fun `clears legacy 2_0 preset voice for both voice families`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            it.putString("engine_${providerId}_api_key", "key")
            it.putString("engine_${providerId}_voice_id", "zh_female_vv_uranus_bigtts")
        }
        assertEquals("", (VolcengineConfigRepository(store).getConfig(providerId) as VolcengineConfig).voiceId)

        store.edit { it.putString("engine_${providerId}_voice_id", "zh_male_taocheng_tob") }
        assertEquals("", (VolcengineConfigRepository(store).getConfig(providerId) as VolcengineConfig).voiceId)
    }

    @Test
    fun `preserves 3_0 and unknown custom voice ids`() {
        assertEquals(
            "multi_female_tuanzi_v3_uranus_bigtts",
            VolcengineConfigMigration.voiceId("multi_female_tuanzi_v3_uranus_bigtts")
        )
        assertEquals(
            "S_custom_clone_voice",
            VolcengineConfigMigration.voiceId("S_custom_clone_voice")
        )
    }

    @Test
    fun `clears legacy model and endpoint while preserving custom values`() {
        val legacy = VolcengineConfig(
            apiKey = "key",
            voiceId = "multi_female_tuanzi_v3_uranus_bigtts",
            apiUrl = "https://openspeech.bytedance.com/api/v3/tts/unidirectional/",
            modelId = "seed-tts-2.0",
        )
        val migrated = VolcengineConfigMigration
        assertEquals("", migrated.apiUrl(legacy.apiUrl))
        assertEquals("", migrated.modelId(legacy.modelId))

        assertEquals("https://proxy.example.com/tts", migrated.apiUrl("https://proxy.example.com/tts"))
        assertEquals("doubao-seed-tts-3.0-custom", migrated.modelId("doubao-seed-tts-3.0-custom"))
    }

    @Test
    fun `missing required fields default to empty`() {
        val repo = VolcengineConfigRepository(InMemoryKeyValueStore())
        val config = repo.getConfig(providerId) as VolcengineConfig
        assertEquals(VolcengineConfig(), config)
    }
}
