package com.github.lonepheasantwarrior.talkify.service

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.immersive.TtsRoutingPolicy
import com.github.lonepheasantwarrior.talkify.domain.immersive.TtsRoutingPolicy.Fallback
import com.github.lonepheasantwarrior.talkify.domain.immersive.TtsRoutingPolicy.FallbackReason
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingRepository
import com.github.lonepheasantwarrior.talkify.service.immersive.ImmersiveReadingRuntimeValidator
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.ProviderPool
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable

/** 一次解析持有同一份配置与对应实例；调用方负责关闭，不能跨请求缓存解析结果。 */
internal class RuntimeTarget(
    val providerId: String,
    private val lease: ProviderPool.Lease? = null,
    val config: BaseProviderConfig? = null,
    val profile: ReadingProfile? = null,
    val audioConfig: AudioConfig? = null,
    val fallback: Fallback? = null,
) : Closeable {
    val provider get() = lease?.provider
    override fun close() {
        lease?.close()
    }
}

/** 从静态选择到实际可用方案。系统探测、预热与合成只在后续行为（例如通知）上有差异。 */
internal class RuntimeTargetResolver(
    private val pool: ProviderPool,
    private val loadConfig: (String) -> BaseProviderConfig?,
) {
    fun acquire(mainId: String, state: ImmersiveReadingStorageState?): RuntimeTarget {
        val selection = TtsRoutingPolicy.resolve(mainId, state)
        val profile = selection.profile
        var fallback = selection.fallback
        if (profile != null) {
            val id = profile.providerId
            val lease = pool.acquire(id)
            if (lease == null) {
                fallback = Fallback(FallbackReason.PROVIDER_UNKNOWN)
            } else {
                val config = readConfig(id)
                val validation = try {
                    ImmersiveReadingRuntimeValidator.validateWithProvider(profile, lease.provider, config)
                } catch (e: Exception) {
                    TtsLogger.e("Profile validation failed", e)
                    null
                }
                if (validation?.ok == true) {
                    pool.retain(id)
                    return RuntimeTarget(id, lease, config, profile, validation.audioConfig)
                }
                val issue = validation?.issues?.firstOrNull()
                fallback = if (issue == null) Fallback(FallbackReason.PROFILE_INVALID)
                    else Fallback(TtsRoutingPolicy.fallbackReasonFor(issue), issue)
                // 同一供应商只降级朗读模式，不重建实例或重新读取配置。
                if (id == mainId) {
                    pool.retain(id)
                    return RuntimeTarget(id, lease, config, fallback = fallback)
                }
                lease.close()
            }
        }
        val lease = pool.acquire(mainId) ?: return RuntimeTarget(mainId, fallback = fallback)
        pool.retain(mainId)
        return RuntimeTarget(mainId, lease, readConfig(mainId), fallback = fallback)
    }

    private fun readConfig(id: String): BaseProviderConfig? = try {
        loadConfig(id)
    } catch (e: Exception) {
        TtsLogger.e("Provider config unavailable: $id", e)
        null
    }
}

/** 仅在工作线程调用。超时与读取失败均由静态选择器按设置不可读处理。 */
internal fun ImmersiveReadingRepository?.readRoutingSnapshot(): ImmersiveReadingStorageState? {
    val repository = this ?: return null
    return try {
        runBlocking { withTimeoutOrNull(400L) { repository.snapshot() } }
    } catch (_: Exception) {
        null
    }
}
