package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.toTtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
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

    @Test
    fun selectionIsBoundedAndReadableWithoutNetwork() = runBlocking {
        val old = VoiceCatalog((1..200).map { VoiceInfo("id$it", "old") })
        val selected = VoiceInfo("id200", "新名字")
        val merged = FishAudioConfig.mergeSelection(selected, listOf(selected, VoiceInfo("b", "B")), old)
        configs.saveConfig(provider.id, FishAudioConfig("key", selected.voiceId, "s2-pro", lazyOf(merged.voices)))
        val config = configs.getConfig(provider.id) as FishAudioConfig
        assertFalse(config.voiceSnapshot.isInitialized())
        assertEquals("s2-pro", config.modelId)
        assertEquals(selected.voiceId, config.voiceId)
        val catalog = FishAudioVoiceRepository(configs).catalogFor(provider)
        assertEquals(150, catalog.voices.size)
        assertEquals(selected, catalog.voices.first())
        assertEquals("b", catalog.voices[1].voiceId)
        configs.saveConfig(provider.id, config.copy(voiceSnapshot = decodeSnapshot("bad")))
        assertEquals(listOf(selected.voiceId), FishAudioVoiceRepository(configs).catalogFor(provider).ids)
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
        val repo = FishAudioVoiceRepository(configs, client)
        val result = repo.search(" draft ", "茶 & 书", true, 2)
        assertEquals("Sarah · en", result.voices.single().displayName)
        assertEquals("Bearer draft", requests.first().header("Authorization"))
        val url = requests.first().url
        assertEquals("api.fish.audio", url.host)
        assertEquals("茶 & 书", url.queryParameter("title"))
        assertEquals("true", url.queryParameter("self"))
        assertEquals("2", url.queryParameter("page_number"))
        assertEquals(result.voices, repo.search("draft", id, false, 1).voices)
        assertEquals("/model/$id", requests.last().url.encodedPath)
        val error = runCatching { repo.search("bad", "", false, 1) }.exceptionOrNull()
        assertEquals(401, (error as VoiceLookupException).status)
        assertFalse(configs.hasConfig(provider.id))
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
