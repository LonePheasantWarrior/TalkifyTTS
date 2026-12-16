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
 * @property channelId 系统通道持久化标识。应用创建通道后无法修改既有通道的声音/振动等行为，
 *   需要改变通道行为时必须使用新 ID 迁移，并把旧 ID 登记到 [LEGACY_CHANNEL_IDS] 删除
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

    /**
     * 错误与提醒（高重要性 + 声音/振动，支持悬浮提醒；运行时错误与崩溃通知）
     *
     * 系统创建通道后不再允许应用更新既有通道的振动/声音配置，因此启用振动需使用新 ID；
     * 旧 `talkify_alerts` 在启动时删除。
     */
    ALERTS(
        channelId = "talkify_alerts_v2",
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
            "talkify_alerts",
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

    /**
     * 本地模型下载前台进度通知（仅服务存活期间存在）
     *
     * 前台服务槽位由系统管理：stopForeground 会按该 ID 取消通知；若把一次性结果
     * 通知发在同一槽位，会随 FGS 取消一起被系统移除，且 DETACH 会丢失 AUTO_CANCEL。
     * 因此进度与结果必须分槽位。
     */
    const val DOWNLOAD_PROGRESS = 1003

    /** 运行时错误与回退提醒（同类错误覆盖同一栏） */
    const val ALERT_RUNTIME = 2001

    /** 应用崩溃提醒（独立于运行时错误，避免相互覆盖） */
    const val ALERT_CRASH = 2002

    /** 本地模型下载完成/失败结果（一次性通知，点击后自动消除） */
    const val DOWNLOAD_RESULT = 2003

    /** 历史版本使用过的通知 ID（旧运行时提醒 1002、旧崩溃 1004），应用启动时清理残留 */
    val LEGACY_IDS: IntArray = intArrayOf(1002, 1004)
}
