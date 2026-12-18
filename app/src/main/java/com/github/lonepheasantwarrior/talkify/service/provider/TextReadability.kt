package com.github.lonepheasantwarrior.talkify.service.provider

/**
 * 检查文本是否包含可朗读的文字内容（字母或数字 Unicode 码点）。
 *
 * 按码点而非 UTF-16 单元识别：纯数字台词（如“123。”）和补充平面文字（如 U+20000）
 * 都是可朗读内容。供应商据此跳过纯标点/空白文本，预览链路也用同一口径区分
 * “无内容静音完成”与“有内容却零音频”的异常。
 */
internal fun hasReadableText(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (Character.isLetter(cp) || Character.isDigit(cp)) return true
        i += Character.charCount(cp)
    }
    return false
}
