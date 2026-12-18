package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import androidx.annotation.XmlRes
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.XmlVoiceCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * XML 音色仓储基类
 *
 * 统一实现「lazy 解析 XML 资源 + 供应商身份校验 + 条目映射」骨架，
 * 子类仅声明 XML 资源，映射由 XmlVoiceCatalog 统一处理。
 *
 * @param xmlResId 音色定义 XML 资源
 * @param expectedProviderId 仅当请求的供应商 ID 与此一致时返回音色列表
 */
abstract class BaseXmlVoiceRepository(
    private val context: Context,
    @XmlRes private val xmlResId: Int,
    private val expectedProviderId: String
) : VoiceRepository {

    final override suspend fun catalogFor(provider: TtsProvider): VoiceCatalog {
        if (provider.id != expectedProviderId) return VoiceCatalog(emptyList())
        // 首次访问触发 XML 解析（资源 IO），切到 IO 调度器：
        // UI 层的调用方（音色列表/配置面板）多在主线程组合期发起
        return withContext(Dispatchers.IO) {
            XmlVoiceCatalog.load(context, xmlResId)
        }
    }
}
