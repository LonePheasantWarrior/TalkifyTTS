package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.SearchableVoiceConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

internal abstract class BaseSearchableVoiceRepository(
    private val configs: ProviderConfigRepository,
    private val recent: RecentVoiceRepository,
) : SearchableVoiceRepository {

    final override suspend fun catalogFor(provider: TtsProvider): VoiceCatalog = withContext(Dispatchers.IO) {
        val config = configs.getConfig(provider.id) as SearchableVoiceConfig
        VoiceCatalog(RecentVoiceCatalog.withCurrent(recent.recent(provider), config.voiceId))
    }

    final override fun saveRecentCatalog(provider: TtsProvider, voices: List<VoiceInfo>) {
        recent.replace(provider, voices)
    }

    protected suspend fun fetch(
        client: OkHttpClient,
        request: Request,
        parse: (JSONObject) -> VoicePage,
    ): VoicePage {
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw VoiceLookupException(it.code)
                            val json = JSONObject(it.body?.string().orEmpty())
                            parse(json)
                        }
                    })
                }
            })
        }
    }
}
