package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AliyunBailianConfigRepository] 字段读写与旧版 dashscope 配置迁移单测（纯 JVM）。
 */
class AliyunBailianConfigRepositoryTest {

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

    private val providerId = ProviderIds.AliyunBailian.providerId

    @Test
    fun `roundtrips new engine config`() {
        val store = InMemoryKeyValueStore()
        val repo = AliyunBailianConfigRepository(store)
        val config = AliyunBailianConfig(
            apiKey = "sk-test",
            voiceId = "longanhuan_v3.1",
            apiUrl = "wss://ws-test.cn-beijing.maas.aliyuncs.com/api-ws/v1/inference",
            modelId = "qwen-audio-3.1-tts-plus",
        )

        repo.saveConfig(providerId, config)

        assertEquals(config, repo.getConfig(providerId))
    }

    @Test
    fun `clears legacy qwen3 preset voices while preserving new and custom voices`() {
        val legacy = listOf(
            "Cherry", "Serena", "Bella", "Eric", "Kiki",
            "CHERRY::zh-CN", "Cherry::zho",
        )
        legacy.forEach { id ->
            assertEquals("legacy voice $id", "", AliyunBailianConfigMigration.voiceId(id))
        }
        assertEquals("longanhuan_v3.1", AliyunBailianConfigMigration.voiceId("longanhuan_v3.1"))
        assertEquals("Emily_v3.1", AliyunBailianConfigMigration.voiceId("Emily_v3.1"))
        assertEquals("yuxiaoyun_v3.1", AliyunBailianConfigMigration.voiceId(" yuxiaoyun_v3.1::zh "))
        assertEquals(
            "qwen-audio-3.1-tts-flash-zora_bg",
            AliyunBailianConfigMigration.voiceId("qwen-audio-3.1-tts-flash-zora_bg")
        )
        // 复刻/声音设计音色不在旧预置表内，原样保留
        assertEquals("cosyvoice-v3-flash-myclone", AliyunBailianConfigMigration.voiceId("cosyvoice-v3-flash-myclone"))
    }

    @Test
    fun `clears legacy models and http endpoint only`() {
        listOf(
            "qwen3-tts-flash",
            "qwen3-tts-instruct-flash",
            "qwen3-tts",
            "qwen-tts",
            "qwen-tts-latest",
        ).forEach { model ->
            assertEquals("legacy model $model", "", AliyunBailianConfigMigration.modelId(model))
        }
        assertEquals("qwen-audio-3.1-tts-flash", AliyunBailianConfigMigration.modelId("qwen-audio-3.1-tts-flash"))
        assertEquals("qwen-audio-3.1-tts-plus", AliyunBailianConfigMigration.modelId("qwen-audio-3.1-tts-plus"))

        assertEquals(
            "",
            AliyunBailianConfigMigration.apiUrl("https://dashscope.aliyuncs.com/api/v1")
        )
        assertEquals(
            "",
            AliyunBailianConfigMigration.apiUrl("https://dashscope.aliyuncs.com/api/v1/")
        )
        val custom = "wss://ws-test.cn-beijing.maas.aliyuncs.com/api-ws/v1/inference"
        assertEquals(custom, AliyunBailianConfigMigration.apiUrl(custom))
        assertEquals("https://proxy.example.com/custom", AliyunBailianConfigMigration.apiUrl("https://proxy.example.com/custom"))
    }

    @Test
    fun `deserializes legacy stored config for migration`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            it.putString("engine_${providerId}_api_key", "sk-old")
            it.putString("engine_${providerId}_voice_id", "Cherry")
            it.putString("engine_${providerId}_api_url", "https://dashscope.aliyuncs.com/api/v1")
            it.putString("engine_${providerId}_model_id", "qwen3-tts-flash")
        }

        val loaded = AliyunBailianConfigRepository(store).getConfig(providerId) as AliyunBailianConfig
        assertEquals("sk-old", loaded.apiKey)
        assertEquals("", loaded.voiceId)
        assertEquals("", loaded.apiUrl)
        assertEquals("", loaded.modelId)
    }

    @Test
    fun `missing fields default to empty`() {
        val repo = AliyunBailianConfigRepository(InMemoryKeyValueStore())
        assertEquals(AliyunBailianConfig(), repo.getConfig(providerId))
        assertTrue(repo.getConfig(providerId) is AliyunBailianConfig)
    }
}
