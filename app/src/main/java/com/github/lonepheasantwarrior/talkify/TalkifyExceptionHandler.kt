package com.github.lonepheasantwarrior.talkify

import android.os.Process
import com.github.lonepheasantwarrior.talkify.infrastructure.app.notification.TalkifyNotifications
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.CrashReporter
import com.github.lonepheasantwarrior.talkify.service.TtsLogger

/**
 * 全局未捕获异常处理器
 *
 * 捕获崩溃后发送系统通知提示用户，随后交还系统默认处理器终止进程。
 *
 * 不实现崩溃对话框：应用上下文无法挂载 Dialog（BadTokenException）；
 * 崩溃发生在主线程时主 looper 已阻塞、发生在后台线程时进程随默认处理器
 * 立即终止——对话框在两种场景下均不可达。崩溃告知经由系统通知完成。
 */
object TalkifyExceptionHandler : Thread.UncaughtExceptionHandler {

    private const val TAG = "TalkifyException"

    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    private var installed = false

    fun initialize() {
        if (installed) return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(this)
        installed = true
        TtsLogger.i("Global exception handler initialized", tag = TAG)
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            TtsLogger.e("Uncaught exception caught", throwable = throwable, tag = TAG)
            // 崩溃现场只写本地受限摘要（不联网、不等待），下次启动且许可有效时补报
            CrashReporter.record(thread, throwable)

            val context = TalkifyAppHolder.getContext()
            if (context != null) {
                // 崩溃提醒：独立通知槽位，不覆盖运行时错误提醒，每次崩溃都会提醒
                TalkifyNotifications.notifyCrash(context)
            }
        } finally {
            // 交还必须无条件执行：通知/遥测链路任何一环抛出都不能让崩溃线程悬挂
            previousHandler?.uncaughtException(thread, throwable)
                ?: Process.killProcess(Process.myPid())
        }
    }

    /** 仅供单元测试复位进程级处理器状态（安装标志/前代处理器），业务代码勿调 */
    internal fun resetForTest() {
        installed = false
        previousHandler = null
    }
}
