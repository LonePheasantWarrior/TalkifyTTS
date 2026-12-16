package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.infrastructure.app.permission.PermissionChecker
import com.github.lonepheasantwarrior.talkify.service.TtsLogger

/**
 * Talkify 系统通知统一门面
 *
 * 全工程所有通知栏通知（前台朗读、下载进度/结果、运行时错误、崩溃提醒）
 * 均由本对象构建与发送，调用方不再接触 NotificationCompat/通道 ID/通知 ID。
 *
 * 设计约定：
 * - 通道元数据（ID、重要性、静默、名称/描述）统一收敛于 [TalkifyNotificationChannel]，
 *   由 [initialize] 在应用启动时创建，并清理旧版本通道与通知残留；
 * - 场景方法表达业务语义（播放常驻、下载进度、下载结果、运行时提醒、崩溃提醒），
 *   通知 ID 与通道的对应关系只在此处维护；
 * - 除前台服务常驻通知（系统要求必须投递）外，所有发送都经 [post] 统一门控：
 *   POST_NOTIFICATIONS 运行时权限 + 系统通知总开关，未通过时记录日志并返回 false；
 * - 同类运行时提醒经 [NotificationThrottle] 限频，避免失败场景反复发声。
 */
object TalkifyNotifications {

    private const val TAG = "TalkifyNotifications"
    private const val CONTENT_INTENT_REQUEST_CODE = 0
    private const val CHANNEL_SETTINGS_REQUEST_CODE = 1
    private const val RUNTIME_ALERT_WINDOW_MS = 60_000L

    private val runtimeAlertThrottle = NotificationThrottle(RUNTIME_ALERT_WINDOW_MS)

    /**
     * 初始化通知环境（应用启动时调用，幂等）
     *
     * 创建当前版本的三个通道；删除已废弃的旧通道与旧通知，避免升级后系统设置页
     * 残留废弃分组、通知栏残留旧提醒。
     */
    fun initialize(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        TalkifyNotificationChannel.entries.forEach { channel ->
            manager.createNotificationChannel(
                android.app.NotificationChannel(
                    channel.channelId,
                    context.getString(channel.nameRes),
                    channel.importance,
                ).apply {
                    description = context.getString(channel.descriptionRes)
                    setShowBadge(false)
                    if (channel.silent) {
                        setSound(null, null)
                        enableVibration(false)
                    } else {
                        // 高重要性通道同时保留系统默认声音与振动：锁屏/静音或振动模式下
                        // 仍满足系统“可打扰”判定，保证错误提醒以悬浮通知呈现。
                        enableVibration(true)
                    }
                }
            )
        }
        TalkifyNotificationChannel.LEGACY_CHANNEL_IDS.forEach(manager::deleteNotificationChannel)
        NotificationIds.LEGACY_IDS.forEach(manager::cancel)
        TtsLogger.d("Notification channels initialized", tag = TAG)
    }

    /**
     * 前台朗读服务的常驻通知
     *
     * 用于 Service.startForeground：系统在进程处于前台服务状态时强制展示此通知，
     * 不经过 [post] 的权限门控。
     */
    fun playbackForeground(context: Context): Notification {
        return baseBuilder(context, TalkifyNotificationChannel.PLAYBACK)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(context.getString(R.string.notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(launchAppIntent(context))
            .build()
    }

    /**
     * 运行时提醒（合成失败、前台服务启动失败、回退等）
     *
     * 同一 [key] 60 秒内只提醒一次；不同 key 互不影响。提醒覆盖同一通知栏，
     * 每次通过限频的提醒都会重新发声并触发悬浮。
     *
     * @return true 表示本次实际提交给系统通知管理器
     */
    fun notifyRuntimeAlert(context: Context, key: String, message: String): Boolean {
        if (!runtimeAlertThrottle.tryAcquire(key)) {
            TtsLogger.d("Suppressed repeated runtime alert: $key", tag = TAG)
            return false
        }
        return postRuntimeAlert(
            context = context,
            notificationId = NotificationIds.ALERT_RUNTIME,
            message = message,
        )
    }

    /**
     * 崩溃提醒：独立通知 ID、不静默覆盖运行时提醒，每次崩溃都重新提醒
     */
    fun notifyCrash(context: Context): Boolean {
        return postRuntimeAlert(
            context = context,
            notificationId = NotificationIds.ALERT_CRASH,
            message = context.getString(R.string.crash_notification_message),
        )
    }

    // ---------- 下载通知（进度走前台服务槽位，结果走独立一次性槽位） ----------

    /**
     * 下载进度通知（也用于服务被重建时恢复上次进度；调用方交给 startForeground
     * 或经 [postDownloadProgressNotification] 更新）
     *
     * 仅用于 [NotificationIds.DOWNLOAD_PROGRESS]：由服务 stopForeground 统一移除，
     * 不能承载结果通知，否则会被系统按 FGS 通知一起取消。
     *
     * @param cancelIntent 通知栏"取消"动作，由下载服务自行构建
     */
    fun downloadProgressNotification(
        context: Context,
        displayName: String,
        progress: Int,
        cancelIntent: PendingIntent,
    ): Notification {
        val clamped = progress.coerceIn(0, 100)
        return baseBuilder(context, TalkifyNotificationChannel.DOWNLOADS)
            .setContentTitle(context.getString(R.string.model_downloading_title, displayName))
            .setContentText("$clamped%")
            .setProgress(100, clamped, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(launchAppIntent(context))
            .addAction(0, context.getString(android.R.string.cancel), cancelIntent)
            .build()
    }

    /**
     * 下载异常收尾时的前台合规占位通知
     *
     * 取消 PendingIntent 可直达 onStartCommand，系统要求该分支也先 startForeground；
     * 该通知仅作占位，随后由取消流程移除。
     */
    fun downloadIdleForegroundNotification(context: Context): Notification {
        return baseBuilder(context, TalkifyNotificationChannel.DOWNLOADS)
            .setContentTitle(context.getString(R.string.app_name))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(launchAppIntent(context))
            .build()
    }

    /** 下载后完整性校验中的不确定进度通知 */
    fun downloadVerifyingNotification(context: Context, displayName: String): Notification {
        return baseBuilder(context, TalkifyNotificationChannel.DOWNLOADS)
            .setContentTitle(context.getString(R.string.model_downloading_verifying_title, displayName))
            .setContentText(context.getString(R.string.model_downloading_verifying_hint))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setProgress(0, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(launchAppIntent(context))
            .build()
    }

    /** 下载完成结果通知（可点击消除） */
    fun downloadCompletedNotification(context: Context, displayName: String): Notification {
        return baseBuilder(context, TalkifyNotificationChannel.DOWNLOADS)
            .setContentTitle(context.getString(R.string.model_download_complete, displayName))
            .setContentText(context.getString(R.string.model_download_complete_hint))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(launchAppIntent(context))
            .build()
    }

    /** 下载失败结果通知（可点击消除；标题带模型名，正文为具体原因） */
    fun downloadFailedNotification(context: Context, displayName: String, reason: String): Notification {
        return baseBuilder(context, TalkifyNotificationChannel.DOWNLOADS)
            .setContentTitle(context.getString(R.string.model_download_failed_notification_title, displayName))
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(launchAppIntent(context))
            .build()
    }

    /**
     * 更新前台服务槽位上的下载进度/校验通知
     *
     * 仅用于 [NotificationIds.DOWNLOAD_PROGRESS]；未授权时静默跳过（不中断下载，
     * 前台服务本身仍由系统约束运行）。返回结果不用于决定通知去留——进度通知的
     * 生命周期只归 startForeground/stopForeground 管理。
     */
    fun postDownloadProgressNotification(context: Context, notification: Notification): Boolean {
        return post(context, NotificationIds.DOWNLOAD_PROGRESS, notification)
    }

    /**
     * 投递下载结果通知（完成/失败）
     *
     * 独立的 [NotificationIds.DOWNLOAD_RESULT] 一次性槽位，与前台服务进度槽位分离：
     * 先 stopForeground(REMOVE) 移除进度通知后再投递本通知，既不会被 FGS 取消连带
     * 删除，也能保留 AUTO_CANCEL（点击后自动消除）。无权限时返回 false 且不留痕。
     */
    fun postDownloadResultNotification(context: Context, notification: Notification): Boolean {
        return post(context, NotificationIds.DOWNLOAD_RESULT, notification)
    }

    /** 清理上一次下载遗留的结果通知（开始新下载时调用） */
    fun cancelDownloadResult(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
            ?.cancel(NotificationIds.DOWNLOAD_RESULT)
    }

    // ==================== 内部构建与门控 ====================

    private fun postRuntimeAlert(
        context: Context,
        notificationId: Int,
        message: String,
    ): Boolean {
        // 不使用 onlyAlertOnce：同 ID 的后续提醒（超过限频窗口或不同 key）仍需重新发声
        // 与悬浮；频率控制由 [runtimeAlertThrottle] 的 key 维度窗口承担。
        val builder = baseBuilder(context, TalkifyNotificationChannel.ALERTS)
            .setContentTitle(context.getString(R.string.alert_notification_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(launchAppIntent(context))
        // 通知通道设置页仅 API 26+ 存在；旧系统只有应用级通知开关，不展示该动作
        channelSettingsIntent(context)?.let { settingsIntent ->
            builder.addAction(
                0,
                context.getString(R.string.alert_channel_settings_action),
                settingsIntent,
            )
        }
        return post(context, notificationId, builder.build())
    }

    /**
     * 基础 Builder：小图标与通道归属统一在此确定；静默由通道声明决定
     *
     * @param channel 目标通道
     */
    private fun baseBuilder(
        context: Context,
        channel: TalkifyNotificationChannel,
    ): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, channel.channelId)
            .setSmallIcon(R.drawable.ic_tts_notification)
            .setSilent(channel.silent)
    }

    /**
     * 发送门控：权限 + 系统通知总开关（单点校验）
     *
     * @return 是否成功提交给系统通知管理器
     */
    private fun post(context: Context, notificationId: Int, notification: Notification): Boolean {
        if (!PermissionChecker.hasNotificationPermission(context)) {
            TtsLogger.w("Skip notification #$notificationId: POST_NOTIFICATIONS not granted", tag = TAG)
            return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            TtsLogger.w("Skip notification #$notificationId: notifications disabled", tag = TAG)
            return false
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (manager == null) {
            TtsLogger.w("Skip notification #$notificationId: NotificationManager unavailable", tag = TAG)
            return false
        }
        return try {
            manager.notify(notificationId, notification)
            true
        } catch (e: Exception) {
            // 通知属于旁路反馈，任何系统/ROM 限制都不能拖垮下载或朗读主流程
            TtsLogger.w("Failed to notify #$notificationId: ${e.message}", tag = TAG)
            false
        }
    }

    /**
     * 点击通知回到应用
     *
     * 经包管理器解析启动 Intent，避免通知基础设施反向依赖 UI 层 Activity 类。
     */
    private fun launchAppIntent(context: Context): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).apply {
                setPackage(context.packageName)
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
        intent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        return PendingIntent.getActivity(
            context,
            CONTENT_INTENT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * 跳转到当前提醒通道的系统设置页
     *
     * 部分 ROM（如小米 HyperOS）把「悬浮通知 / 振动」拆成通道级用户开关且默认关闭；
     * 应用无法静默开启，只能提供直达入口，让用户一次点击完成开启。
     * 使用系统公开的通道设置 Action 与 Extra，不反向依赖设置应用实现。
     */
    private fun channelSettingsIntent(context: Context): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, TalkifyNotificationChannel.ALERTS.channelId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            CHANNEL_SETTINGS_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
