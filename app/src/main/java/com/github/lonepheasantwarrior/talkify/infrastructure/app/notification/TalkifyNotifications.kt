package com.github.lonepheasantwarrior.talkify.infrastructure.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
     * 同一 [key] 60 秒内只提醒一次；不同 key 互不影响。同类提醒覆盖同一通知栏，
     * 仅首次发声（onlyAlertOnce）。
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
            alertOnce = true,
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
            alertOnce = false,
        )
    }

    // ---------- 下载槽位（固定通知 ID，同一时刻仅一条；由下载服务驱动生命周期） ----------

    /**
     * 下载进度通知（也用于服务被重建时恢复上次进度；调用方交给 startForeground
     * 或经 [postDownloadNotification] 更新）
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
     * 向下载槽位投递/更新通知
     *
     * @return true 表示已提交给系统通知管理器；无通知权限时为 false，
     * 调用方需据此选择 stopForeground 的 DETACH/REMOVE，避免残留旧进度
     */
    fun postDownloadNotification(context: Context, notification: Notification): Boolean {
        return post(context, NotificationIds.DOWNLOAD, notification)
    }

    /** 移除下载槽位通知（取消下载时调用） */
    fun cancelDownloadNotification(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
            ?.cancel(NotificationIds.DOWNLOAD)
    }

    // ==================== 内部构建与门控 ====================

    private fun postRuntimeAlert(
        context: Context,
        notificationId: Int,
        message: String,
        alertOnce: Boolean,
    ): Boolean {
        val notification = baseBuilder(context, TalkifyNotificationChannel.ALERTS)
            .setContentTitle(context.getString(R.string.alert_notification_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setOnlyAlertOnce(alertOnce)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(launchAppIntent(context))
            .build()
        return post(context, notificationId, notification)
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
        manager.notify(notificationId, notification)
        return true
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
}
