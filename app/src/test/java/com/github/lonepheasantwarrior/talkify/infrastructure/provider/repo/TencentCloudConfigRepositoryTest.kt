package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TencentCloudConfigRepository] 字段读写与已下架旧音色迁移单测。
 *
 * 存储后端使用内存实现，不依赖 Android API。
 */
class TencentCloudConfigRepositoryTest {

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

    private val providerId = ProviderIds.TencentCloud.providerId

    @Test
    fun `roundtrips config with latest preset voice`() {
        val store = InMemoryKeyValueStore()
        val repo = TencentCloudConfigRepository(store)
        val config = TencentCloudConfig(
            appId = "1250000000",
            secretId = "id",
            secretKey = "key",
            voiceId = "402000",
        )

        repo.saveConfig(providerId, config)

        assertEquals(config, repo.getConfig(providerId))
    }

    @Test
    fun `clears removed legacy preset voices while preserving current and custom voices`() {
        val removed = listOf(
            "601008", "601014",
            "602003", "602004", "602005",
            "603000", "603007",
        )
        removed.forEach { legacy ->
            assertEquals("", TencentCloudConfigMigration.voiceId(legacy))
        }

        assertEquals("402000", TencentCloudConfigMigration.voiceId("402000"))
        assertEquals("101027", TencentCloudConfigMigration.voiceId("101027"))
        // 旧配置带 "::语言" 后缀：归一出纯音色 ID，已下架音色同样清空
        assertEquals("402000", TencentCloudConfigMigration.voiceId("402000::zh-CN"))
        assertEquals("", TencentCloudConfigMigration.voiceId("603002::zh-CN"))
        assertEquals("402000", TencentCloudConfigMigration.voiceId("  402000  "))
        // 一句话复刻自定义音色不受预置列表迁移影响
        assertEquals("200000400", TencentCloudConfigMigration.voiceId("200000400"))
        assertEquals("custom_voice", TencentCloudConfigMigration.voiceId("custom_voice"))
    }

    @Test
    fun `deserializes legacy stored preset voice to blank`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            it.putString("engine_${providerId}_app_id", "1250000000")
            it.putString("engine_${providerId}_voice_id", "603002")
        }

        val loaded = TencentCloudConfigRepository(store).getConfig(providerId) as TencentCloudConfig
        assertEquals("", loaded.voiceId)
        assertEquals("1250000000", loaded.appId)
    }

    @Test
    fun `legacy unused api url and model id are ignored and removed on save`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            it.putString("engine_${providerId}_api_url", "https://legacy.example/wss")
            it.putString("engine_${providerId}_model_id", "tencent-tts")
            it.putString("engine_${providerId}_voice_id", "402000")
        }

        val repo = TencentCloudConfigRepository(store)
        val loaded = repo.getConfig(providerId) as TencentCloudConfig
        assertEquals("", loaded.apiUrl)
        assertEquals("", loaded.modelId)
        assertEquals("402000", loaded.voiceId)

        repo.saveConfig(providerId, loaded)
        val keys = store.all.keys
        assertTrue(keys.none { it.endsWith("_api_url") || it.endsWith("_model_id") })
        assertEquals(loaded, repo.getConfig(providerId))
    }

    @Test
    fun `missing required fields default to empty`() {
        val repo = TencentCloudConfigRepository(InMemoryKeyValueStore())
        val config = repo.getConfig(providerId) as TencentCloudConfig
        assertEquals(TencentCloudConfig(), config)
    }
}
