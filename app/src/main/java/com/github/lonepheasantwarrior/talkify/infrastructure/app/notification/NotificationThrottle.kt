package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import android.os.SystemClock

/**
 * 通知限频器：同一业务 key 在窗口期内只允许通过一次
 *
 * 例如朗读服务在反复切换/网络抖动时可能短时间内重复报同类错误，
 * 通过 key 维度的节流避免通知栏持续发声（通知风暴）。
 *
 * @param windowMs 同一 key 的最小提醒间隔
 * @param clock 当前时间源（毫秒），默认使用单调时钟；单测可注入
 */
class NotificationThrottle(
    private val windowMs: Long,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val lastAcquiredAt = HashMap<String, Long>()

    /**
     * 尝试获取一次发送许可
     *
     * @return true 表示窗口期内首次（或已过窗口）调用，允许发送；false 表示应抑制
     */
    @Synchronized
    fun tryAcquire(key: String): Boolean {
        val now = clock()
        val last = lastAcquiredAt[key]
        if (last != null && now - last < windowMs) return false
        lastAcquiredAt[key] = now
        return true
    }
}
