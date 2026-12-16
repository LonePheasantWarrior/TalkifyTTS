package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import android.app.NotificationManager
import androidx.annotation.StringRes
import com.github.lonepheasantwarrior.talkify.R

/**
 * Talkify 通知通道（唯一事实源）
 *
 * 通道是系统通知栏的用户可见分组：每个通道固定承载 ID、重要性、是否静默、
 * 用户可见的名称与描述。创建通道时不再要求调用方分别传入文案资源，
 * 避免同一通道在不同入口出现名称/描述不一致。
 *
 * @property channelId 系统通道 ID（与历史版本保持稳定，避免已有设置失效）
 * @property importance 通道重要性级别
 * @property silent 是否静默通道（无声音、无振动；进度类与播放状态类使用）
 * @property nameRes 通道显示名称
 * @property descriptionRes 通道描述（系统设置页面展示）
 */
enum class TalkifyNotificationChannel(
    val channelId: String,
    val importance: Int,
    val silent: Boolean,
    @StringRes val nameRes: Int,
    @StringRes val descriptionRes: Int,
) {
    /** 前台朗读服务常驻通知（低重要性，静默，避免打断正在播放的语音） */
    PLAYBACK(
        channelId = "talkify_playback",
        importance = NotificationManager.IMPORTANCE_LOW,
        silent = true,
        nameRes = R.string.channel_playback_name,
        descriptionRes = R.string.channel_playback_description,
    ),

    /** 错误与提醒（高重要性，支持悬浮提醒；运行时错误与崩溃通知） */
    ALERTS(
        channelId = "talkify_alerts",
        importance = NotificationManager.IMPORTANCE_HIGH,
        silent = false,
        nameRes = R.string.channel_alerts_name,
        descriptionRes = R.string.channel_alerts_description,
    ),

    /** 本地模型下载进度与结果（默认重要性、静默；只更新同一条通知） */
    DOWNLOADS(
        channelId = "talkify_downloads",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
        silent = true,
        nameRes = R.string.channel_downloads_name,
        descriptionRes = R.string.channel_downloads_description,
    );

    companion object {
        /** 旧版本通道 ID：启动时删除，避免系统设置页残留废弃通道 */
        val LEGACY_CHANNEL_IDS: List<String> = listOf(
            "talkify_tts_playback",
            "talkify_system_notification",
            "talkify_model_download",
        )
    }
}

/**
 * 通知 ID 规划
 *
 * 分段约定：`1xxx` 为常驻/进程槽位（同一时刻只存在一条、持续更新），
 * `2xxx` 为一次性提醒槽位（独立提醒、点击后消除）。
 * 所有调用方必须引用此处的常量，禁止临时生成 ID。
 */
object NotificationIds {
    /** 前台朗读服务常驻通知 */
    const val PLAYBACK = 1001

    /** 本地模型下载（进度 / 校验 / 完成 / 失败共用同一槽位） */
    const val DOWNLOAD = 1003

    /** 运行时错误与回退提醒（同类错误覆盖同一栏） */
    const val ALERT_RUNTIME = 2001

    /** 应用崩溃提醒（独立于运行时错误，避免相互覆盖） */
    const val ALERT_CRASH = 2002

    /** 历史版本使用过的通知 ID（旧运行时提醒 1002、旧崩溃 1004），应用启动时清理残留 */
    val LEGACY_IDS: IntArray = intArrayOf(1002, 1004)
}
