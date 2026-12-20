package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.model.toTtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import com.github.lonepheasantwarrior.talkify.service.provider.impl.FishAudioProvider
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FishAudioRepositoryTest {
    private val provider = ProviderIds.FishAudio.toTtsProvider()
    private val store = object : KeyValueStore, KeyValueStore.Editor {
        override val all = mutableMapOf<String, Any>()
        override fun getString(key: String) = all[key] as? String
        override fun getBoolean(key: String, defaultValue: Boolean) = all[key] as? Boolean ?: defaultValue
        override fun edit(transform: (KeyValueStore.Editor) -> Unit) = transform(this)
        override fun putString(key: String, value: String) { all[key] = value }
        override fun putBoolean(key: String, value: Boolean) { all[key] = value }
        override fun remove(key: String) { all.remove(key) }
    }
    private val configs = FishAudioConfigRepository(store)
    private val recent = SharedPrefsRecentVoiceRepository(store)

    @Test
    fun keyAndProxyCanBeSavedBeforeVoiceSelection() {
        val original = configs.getConfig(provider.id) as FishAudioConfig
        assertEquals("", original.apiUrl)
        assertEquals("none", original.proxyProtocol)
        configs.saveConfig(provider.id, original.copy(
            apiUrl = "https://gateway.example/fish", modelId = "custom-fish",
            apiKey = "key", proxyProtocol = "socks", proxyHost = "127.0.0.1", proxyPort = "1080",
        ))
        val saved = configs.getConfig(provider.id) as FishAudioConfig
        assertEquals("key", saved.apiKey)
        assertEquals("https://gateway.example/fish", saved.apiUrl)
        assertEquals("custom-fish", saved.modelId)
        assertTrue(saved.voiceId.isEmpty())
        val engine = FishAudioProvider()
        assertFalse(engine.isConfigured(saved))
        assertTrue(engine.isConfigured(saved.copy(voiceId = "a".repeat(32))))
        assertEquals("socks", saved.proxyProtocol)
        assertEquals("127.0.0.1", saved.proxyHost)
        assertEquals("1080", saved.proxyPort)
        assertEquals("s3-pro-free", ProviderIds.FishAudio.defaultModelId)
    }

    @Test
    fun listAndDetailUseDraftProxyBeforeSave() = runBlocking {
        // 本地只接收代理握手，拒绝隧道；测试不连接 Fish Audio，也不依赖外部代理。
        val loopback = InetAddress.getByName("127.0.0.1")
        val client = OkHttpClient.Builder().dns(object : okhttp3.Dns {
            override fun lookup(hostname: String) = listOf(loopback)
        })
            .retryOnConnectionFailure(false).callTimeout(5, TimeUnit.SECONDS).build()
        val repo = FishAudioVoiceRepository(configs, recent, client)
        ServerSocket(0, 2, loopback).use { server ->
            server.soTimeout = 5000
            for ((protocol, query) in listOf("http" to "hello", "socks" to "a".repeat(32))) {
                val handshake = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream()
                        if (protocol == "http") {
                            assertEquals("CONNECT api.fish.audio:443 HTTP/1.1", input.bufferedReader().readLine())
                        } else {
                            assertEquals(5, input.read())
                            socket.getOutputStream().write(byteArrayOf(5, -1))
                        }
                    }
                }
                val draft = ProxyConfig(protocol, "127.0.0.1", server.localPort.toString())
                val failure = runCatching { repo.search("test", query, VoiceSource.PUBLIC, proxy = draft) }.exceptionOrNull()
                handshake.await()
                assertTrue(failure is IOException)
            }
        }
        assertFalse(configs.hasConfig(provider.id))
    }

    @Test
    fun invalidProxyNeverFallsBackToDirectSearch() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { throw IOException("unexpected request") }.build()
        val repo = FishAudioVoiceRepository(configs, recent, client)
        val failure = runCatching {
            repo.search("test", "", VoiceSource.PUBLIC, proxy = ProxyConfig("http", "localhost", "65536"))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun recentCatalogIsBoundedClampedAndStoredOutsideConfig() = runBlocking {
        val old = (1..200).map { VoiceInfo("id$it", "old") }
        val selected = VoiceInfo("id200", "新名字")
        val merged = RecentVoiceCatalog.merge(selected, listOf(selected, VoiceInfo("b", "B")), old)
        recent.replace(provider, merged)
        configs.saveConfig(provider.id, FishAudioConfig("key", selected.voiceId, "s2-pro"))
        val config = configs.getConfig(provider.id) as FishAudioConfig
        assertEquals("s2-pro", config.modelId)
        assertEquals(selected.voiceId, config.voiceId)
        assertEquals(config, configs.getConfig(provider.id))
        assertEquals(150, recent.recent(provider).size)
        assertEquals(selected, recent.recent(provider).first())
        assertEquals("b", recent.recent(provider)[1].voiceId)
        assertTrue(store.all.keys.none { it.endsWith("voice_snapshot") })
        assertTrue(store.all.containsKey("voice_recent_fishAudio"))
        val catalog = FishAudioVoiceRepository(configs, recent).catalogFor(provider)
        assertEquals(150, catalog.voices.size)
        assertEquals(selected, catalog.voices.first())
        recent.replace(provider, RecentVoiceCatalogCodec.decode("bad"))
        assertEquals(listOf(selected.voiceId), FishAudioVoiceRepository(configs, recent).catalogFor(provider).ids)
    }

    @Test
    fun missingCurrentVoiceSurvivesFilteringWithoutExceedingRecentLimit() = runBlocking {
        val recentVoices = (1..175).map {
            VoiceInfo("id$it", "Name", languages = VoiceLanguages.fromTags(listOf("en")))
        }
        recent.replace(provider, recentVoices)
        configs.saveConfig(provider.id, FishAudioConfig("key", "current", voiceLanguage = VoiceLanguage.CHINESE))
        val saved = configs.getConfig(provider.id) as FishAudioConfig
        val all = FishAudioVoiceRepository(configs, recent).catalogFor(provider).voices
        assertEquals(150, recent.recent(provider).size)
        assertEquals(150, all.size)
        assertEquals("current", saved.previewVoices(all).single().voiceId)
        assertEquals("current", all.first().voiceId)
    }

    @Test
    fun legacySnapshotMigratesFromConfigStoreOnFirstRead() = runBlocking {
        val voices = listOf(
            VoiceInfo("a", "Anna", languages = VoiceLanguages.fromTags(listOf("en", "ja"))),
            VoiceInfo("b", "小雨"),
        )
        configs.saveConfig(provider.id, FishAudioConfig("key", "a"))
        store.edit { it.putString("engine_${provider.id}_voice_snapshot", RecentVoiceCatalogCodec.encode(voices)) }
        val catalog = FishAudioVoiceRepository(configs, recent).catalogFor(provider)
        assertEquals(voices, catalog.voices)
        assertFalse(store.all.containsKey("engine_${provider.id}_voice_snapshot"))
        assertTrue(store.all.containsKey("voice_recent_${provider.id}"))
        // 旧格式快照：语言后缀和名称都能还原。
        val migrated = RecentVoiceCatalogCodec.decode("""[["a","Anna · en/ja"],["b","小雨"],["c","Kim · ko"]]""")
        assertEquals("Anna", migrated.single(VoiceLanguage.JAPANESE::matches).displayName)
        assertEquals("小雨", migrated[1].displayName)
        assertEquals("Kim", migrated.single(VoiceLanguage.KOREAN::matches).displayName)
    }

    @Test
    fun reselectingRecentVoicePromotesOnlyThatVoice() {
        val voices = (1..150).map { VoiceInfo("id$it", "Name $it") }
        val updated = RecentVoiceCatalog.merge(voices.last(), emptyList(), voices)
        assertEquals(listOf(voices.last()) + voices.dropLast(1), updated)
    }

    @Test
    fun searchUsesDraftKeyEscapesQueryAndResolvesExactId() = runBlocking {
        val requests = mutableListOf<Request>()
        val id = "933563129e564b19a115bedd57b7406a"
        val voice = """{"_id":"$id","type":"tts","title":"Sarah","state":"trained","languages":["en"]}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val body = if (request.url.encodedPath.endsWith(id)) voice else """{"items":[$voice],"total":1}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
                .code(if (requests.size == 3) 401 else 200).body(body.toResponseBody()).build()
        }.build()
        val repo = FishAudioVoiceRepository(configs, recent, client)
        val result = repo.search(" draft ", "茶 & 书", VoiceSource.WORKSPACE, "2", language = VoiceLanguage.ENGLISH)
        assertEquals("Sarah", result.voices.single().displayName)
        assertEquals(listOf("en"), result.voices.single().languages.tags)
        assertEquals(listOf("en"), requests.first().url.queryParameterValues("language"))
        assertEquals("Bearer draft", requests.first().header("Authorization"))
        val url = requests.first().url
        assertEquals("api.fish.audio", url.host)
        assertEquals("茶 & 书", url.queryParameter("title"))
        assertEquals("true", url.queryParameter("self"))
        assertEquals("2", url.queryParameter("page_number"))
        assertEquals(result.voices, repo.search("draft", id.uppercase(), VoiceSource.PUBLIC).voices)
        assertEquals("/model/$id", requests.last().url.encodedPath)
        val error = runCatching { repo.search("bad", "", VoiceSource.PUBLIC) }.exceptionOrNull()
        assertEquals(401, (error as VoiceLookupException).status)
        val base = "https://gateway.example/fish/"
        repo.search("draft", "", VoiceSource.PUBLIC, apiUrl = base)
        assertEquals(base + "model", requests.last().url.toString().substringBefore('?'))
        repo.search("draft", id, VoiceSource.PUBLIC, apiUrl = base)
        assertEquals(base + "model/$id", requests.last().url.toString())
        assertFalse(configs.hasConfig(provider.id))
    }

    @Test
    fun chineseQueriesIncludeBothScriptsAndRegionalTags() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val tags = request.url.queryParameterValues("language")
            assertTrue(tags.containsAll(listOf("zh", "zh-TW", "zh-Hant")))
            assertTrue(tags.containsAll(listOf("zh-CN", "zh-Hans")))
            val body = """{"items":[{"_id":"a","languages":["zh-Hans"]},{"_id":"b","languages":["zh"]},
                {"_id":"c","languages":["zh-TW"]}],"has_more":true}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
                .code(200).body(body.toResponseBody()).build()
        }.build()
        val page = FishAudioVoiceRepository(configs, recent, client).search(
            "key", "", VoiceSource.PUBLIC, language = VoiceLanguage.CHINESE,
        )
        assertTrue(page.hasNext)
        assertEquals(listOf("a", "b", "c"), page.voices.map { it.voiceId })
    }

    @Test
    fun filterPersistsWithoutTrimmingSavedCatalog() = runBlocking {
        val voices = listOf(
            VoiceInfo("a", "A", languages = VoiceLanguages.fromTags(listOf("zh_CN", "en-US"))),
            VoiceInfo("b", "B", languages = VoiceLanguages.fromTags(listOf("zh-Hant-TW"))),
            VoiceInfo("c", "C", languages = VoiceLanguages.fromTags(listOf("zh"))),
            VoiceInfo("d", "D"),
        )
        recent.replace(provider, voices)
        configs.saveConfig(provider.id, FishAudioConfig("key", "b", voiceLanguage = VoiceLanguage.CHINESE))
        val saved = configs.getConfig(provider.id) as FishAudioConfig
        val full = FishAudioVoiceRepository(configs, recent).catalogFor(provider).voices
        assertEquals(voices, full)
        assertEquals(listOf("a", "b", "c"), full.filter(saved.voiceLanguage::matches).map { it.voiceId })
        assertEquals(VoiceLanguage.CHINESE, VoiceLanguage.fromTag("zh-Hans"))
        assertEquals(VoiceLanguage.CHINESE, VoiceLanguage.fromTag("zh-Hant"))
        assertEquals("a", full.single(VoiceLanguage.ENGLISH::matches).voiceId)
        assertEquals(full, full.filter(VoiceLanguage.ALL::matches))
        assertEquals(VoiceLanguage.ALL, VoiceLanguage.fromTag("unknown"))
    }

    @Test
    fun pagingRespectsSearchWindowAndFiltersUnsupportedEntries() {
        val json = JSONObject("""{"items":[{"_id":"a"},{"_id":"a"},{"_id":"b","state":"training"},
            {"_id":"c","type":"svc"},{"_id":"d","dmca_taken_down":true},{}],
            "total":1,"total_is_exact":false,"has_more":true,"max_offset":60}""")
        val page = FishAudioVoiceRepository.parsePage(json, 1)
        assertEquals(listOf("a"), page.voices.map { it.voiceId })
        assertTrue(page.hasNext)
        assertFalse(FishAudioVoiceRepository.parsePage(json, 2).hasNext)
        assertFalse(FishAudioVoiceRepository.parsePage(json.put("has_more", false), 1).hasNext)
    }
}
