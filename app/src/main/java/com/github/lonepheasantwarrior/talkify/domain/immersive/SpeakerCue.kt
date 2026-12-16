package com.github.lonepheasantwarrior.talkify.domain.immersive

/** 仅补全词典缺失的简单署名。匹配限于调用方给出的相邻窗口，不在台词内搜索。 */
internal object SpeakerCue {
    data class Match(val nameStart: Int, val nameEnd: Int, val end: Int)

    private val chineseVerb = SpeechVerbs.chinese.joinToString("|") { Regex.escape(it) }
    private val englishVerb = SpeechVerbs.english.joinToString("|")
    private const val name = """[\u3400-\u9fff]{1,4}?|[A-Za-z]{1,20}"""
    private val forward = Regex(
        """($name)\h*(?:[对向]\h*(?:$name)\h*)?(?:$chineseVerb)(?!\p{L})""",
    )
    private val english = Regex(
        """(?:([A-Za-z]{1,20})\h+(?:$englishVerb)|(?:$englishVerb)\h+([A-Za-z]{1,20}))(?!\w)""",
        RegexOption.IGNORE_CASE,
    )
    private val ignored = setOf("我", "他", "她", "它", "你", "他们", "她们", "我们", "你们", "大家",
        "有人", "众人", "两人", "旁白", "默认角色", "i", "you", "he", "she", "they", "we", "it")

    fun read(text: String, start: Int, end: Int): Match? {
        if (!text[start].isLetter()) return null
        val window = text.substring(start, end)
        val label = forward.matchAt(window, 0) ?: english.matchAt(window, 0) ?: return null
        val speaker = label.groups[1] ?: label.groups[2] ?: return null
        if (speaker.value.lowercase() in ignored || speaker.value.any { it in "对向和与、" }) return null
        return Match(start + speaker.range.first, start + speaker.range.last + 1, start + label.value.length)
    }
}
