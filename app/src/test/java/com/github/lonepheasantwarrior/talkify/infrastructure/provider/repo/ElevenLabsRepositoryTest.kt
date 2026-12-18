package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.ElevenLabsConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.toTtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ElevenLabsRepositoryTest {
    private val provider = ProviderIds.ElevenLabs.toTtsProvider()
    private val store = object : KeyValueStore, KeyValueStore.Editor {
        override val all = mutableMapOf<String, Any>()
        override fun getString(key: String) = all[key] as? String
        override fun getBoolean(key: String, defaultValue: Boolean) = all[key] as? Boolean ?: defaultValue
        override fun edit(transform: (KeyValueStore.Editor) -> Unit) = transform(this)
        override fun putString(key: String, value: String) { all[key] = value }
        override fun putBoolean(key: String, value: Boolean) { all[key] = value }
        override fun remove(key: String) { all.remove(key) }
    }
    private val configs = ElevenLabsConfigRepository(store)

    private val id = "21m00Tcm4TlvDq8ikWAM"
    private val voice = """{"voice_id":"$id","name":"Rachel","labels":{"language":"en"},
        "verified_languages":[{"language":"zh"},{"language":"en"},{}]}"""
    private val requests = mutableListOf<Request>()

    private fun repository(vararg bodies: String): ElevenLabsVoiceRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = bodies[requests.size]
            requests.add(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
                .code(if (body == "denied") 403 else 200).body(body.toResponseBody()).build()
        }.build()
        return ElevenLabsVoiceRepository(configs, client)
    }

    @Test
    fun searchUsesOpaqueTokensAndDoesNotPersistBrowsing() = runBlocking {
        val repo = repository(
            """{"voices":[$voice,$voice,{}],"has_more":true,"next_page_token":"a+/=","total_count":1}""",
            """{"voices":[],"has_more":false,"next_page_token":"unused"}""",
        )
        val page = repo.search(" draft ", " 茶 & 书 ", VoiceSource.WORKSPACE, language = VoiceLanguage.CHINESE)
        val request = requests.single()
        assertEquals("draft", request.header("xi-api-key"))
        assertEquals("api.elevenlabs.io", request.url.host)
        assertEquals("/v2/voices", request.url.encodedPath)
        assertEquals("workspace", request.url.queryParameter("voice_type"))
        assertEquals("茶 & 书", request.url.queryParameter("search"))
        assertEquals("zh", request.url.queryParameter("language"))
        assertEquals("false", request.url.queryParameter("include_total_count"))
        assertNull(request.url.queryParameter("next_page_token"))
        assertEquals("a+/=", page.nextCursor)
        assertEquals(listOf("en", "zh"), page.voices.single().languageTags)
        val next = repo.search("draft", "茶 & 书", VoiceSource.WORKSPACE, page.nextCursor, language = VoiceLanguage.CHINESE)
        assertEquals("a+/=", requests.last().url.queryParameter("next_page_token"))
        assertFalse(next.hasNext)
        assertFalse(configs.hasConfig(provider.id))
    }

    @Test
    fun personalResultsWithMissingLabelsKeepSearchLanguageAndStopOnRepeatedCursor() = runBlocking {
        val repo = repository("""{"voices":[{"voice_id":"a","name":null}],"has_more":true,"next_page_token":"same"}""")
        val page = repo.search("key", "", VoiceSource.PERSONAL, "same", language = VoiceLanguage.JAPANESE)
        assertEquals("personal", requests.single().url.queryParameter("voice_type"))
        assertFalse(page.hasNext)
        assertEquals("a", page.voices.single().displayName)
        assertTrue(VoiceLanguage.JAPANESE.matches(page.voices.single()))
    }

    @Test
    fun exactIdPreservesCaseAndBypassesFilters() = runBlocking {
        val repo = repository(voice, "denied")
        val result = repo.search("key", id, VoiceSource.PERSONAL, language = VoiceLanguage.JAPANESE)
        assertEquals("https://api.elevenlabs.io/v1/voices/$id", requests.single().url.toString())
        assertEquals(id, result.voices.single().voiceId)
        assertFalse(result.hasNext)
        val failure = runCatching { repo.search("key", "", VoiceSource.AVAILABLE) }.exceptionOrNull()
        assertEquals(403, (failure as VoiceLookupException).status)
        assertNull(requests.last().url.queryParameter("voice_type"))
    }

    @Test
    fun snapshotIsLocalLazyAndIndependentOfFishAndProxySettings() = runBlocking {
        val voices = listOf(VoiceInfo(id, "Rachel", languageTags = listOf("en")), VoiceInfo("b", "B"))
        configs.saveConfig(provider.id, ElevenLabsConfig("key", id, "eleven_v3", lazyOf(voices), VoiceLanguage.ENGLISH))
        val config = configs.getConfig(provider.id) as ElevenLabsConfig
        assertFalse(config.voiceSnapshot.isInitialized())
        assertEquals("eleven_v3", config.modelId)
        assertEquals("key", config.apiKey)
        val all = repository().catalogFor(provider).voices
        assertEquals(voices, all)
        assertEquals(listOf(voices.first()), config.previewVoices(all))
        assertTrue(requests.isEmpty())
        assertFalse(store.all.keys.any { it.contains("proxy") })
        assertFalse(FishAudioConfigRepository(store).hasConfig(ProviderIds.FishAudio.providerId))
    }
}
