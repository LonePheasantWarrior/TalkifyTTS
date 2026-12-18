package com.github.lonepheasantwarrior.talkify.domain.repository

/** 不可变目录。仅缓存内置模型的视图，未知模型、复刻音色交由服务端判定。 */
class VoiceCatalog(
    entries: List<VoiceInfo>,
    private val retired: (String) -> Boolean = { false },
    private val defaultModel: String = "",
) {
    val voices = entries.filterNot { retired(it.voiceId) }
    private val byId = voices.associateBy { it.voiceId }
    val ids by lazy { voices.map { it.voiceId } }
    private val views = voices.flatMapTo(linkedSetOf()) { it.supportedModelIds }.associateWith { model ->
        lazy {
            if (voices.all { it.supportsModel(model) }) voices
            else voices.filter { it.supportsModel(model) }
        }
    }
    val models: Set<String> get() = views.keys

    operator fun get(id: String): VoiceInfo? = byId[id]
    fun isRetired(id: String): Boolean = retired(id)

    private fun modelKey(modelId: String) = modelId.trim().ifEmpty { defaultModel }
    fun voicesFor(modelId: String): List<VoiceInfo> = views[modelKey(modelId)]?.value ?: voices

    fun allows(id: String, modelId: String): Boolean {
        val model = modelKey(modelId)
        return !retired(id) && (model !in models || byId[id]?.supportsModel(model) != false)
    }

    /** 编辑时只替换已知且不兼容的预置音色，不覆盖用户自定义 ID；目录为空时不篡改原值。 */
    fun compatibleSelection(id: String, modelId: String): String {
        if (allows(id, modelId)) return id
        return voicesFor(modelId).firstOrNull()?.voiceId ?: id
    }
}
