package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.annotation.SuppressLint
import android.provider.Settings
import com.alibaba.idst.nui.Constants
import com.alibaba.idst.nui.INativeStreamInputTtsCallback
import com.alibaba.idst.nui.NativeNui
import com.github.lonepheasantwarrior.talkify.TalkifyAppHolder
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * 流式语音合成 SDK 事件（与具体 SDK 解耦，便于 Provider 纯 JVM 单测）
 */
internal enum class AliyunStreamEvent {
    SYNTHESIS_STARTED,
    SENTENCE_BEGIN,
    SENTENCE_SYNTHESIS,
    SENTENCE_END,
    SYNTHESIS_COMPLETE,
    TASK_FAILED,
    UNKNOWN,
}

/** SDK 回调归一化边界（音频二进制 + 事件） */
internal interface AliyunStreamCallbacks {
    fun onEvent(
        event: AliyunStreamEvent,
        retCode: Int,
        errorMessage: String?,
        timestamp: String?,
        allResponse: String?,
    )

    fun onAudio(data: ByteArray)
}

/**
 * 单实例流式合成引擎抽象。
 *
 * 约束：
 * - 一个 Provider 实例独占一个引擎实例，同一时刻只承载一路合成任务；
 * - 所有 SDK API 调用必须串行执行（NUI SDK 实例非线程安全，且 Java 包装层方法为 synchronized）；
 * - [token] 为 Provider 分配的每轮任务唯一代际：过期任务的发送/停止/取消不得影响其他任务；
 * - [cancel]/[complete]/[release] 必须立即返回，不得阻塞调用线程（可能由主线程的 stop() 触发）。
 */
internal interface AliyunStreamTtsEngine {
    fun start(
        token: Long,
        ticket: String,
        parameters: String,
        sessionId: String,
        callbacks: AliyunStreamCallbacks,
    ): Int

    fun send(token: Long, text: String): Int

    fun asyncStop(token: Long): Int

    fun cancel(token: Long)

    fun complete(token: Long)

    fun release()
}

internal fun interface AliyunStreamTtsEngineFactory {
    fun create(): AliyunStreamTtsEngine
}

/**
 * NUI SDK 流式语音合成引擎适配器。
 *
 * 仅封装 `MODE_STREAM_INPUT_TTS` 能力（不初始化 ASR / 离线合成 / 唤醒等其他 NUI 模式）。
 * 通过单线程执行器串行化全部 SDK 调用：`startStreamInputTts` 会阻塞至 task-started
 * （最长 10 秒），期间其他线程的取消/释放请求排队等待，避免在 Java 包装层 synchronized
 * 锁上阻塞主线程；回调在 SDK 网络线程触发，只做事件分发与状态记录，不在回调内调用 SDK API。
 */
internal class NuiStreamTtsEngine(
    private val createNative: () -> NativeNui = { NativeNui(Constants.ModeType.MODE_STREAM_INPUT_TTS) },
    private val logLevel: Int = Constants.LogLevel.toInt(Constants.LogLevel.LOG_LEVEL_ERROR),
) : AliyunStreamTtsEngine {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "TalkifyAliyunNuiTts").apply { isDaemon = true }
    }

    @Volatile
    private var activeToken: Long = 0L

    /** 已收到终端事件（COMPLETE/TASK_FAILED）的会话 token：避免终态后误调 cancel */
    @Volatile
    private var terminalToken: Long = 0L

    @Volatile
    private var released: Boolean = false

    /** 仅在执行器线程访问 */
    private var native: NativeNui? = null

    override fun start(
        token: Long,
        ticket: String,
        parameters: String,
        sessionId: String,
        callbacks: AliyunStreamCallbacks,
    ): Int = submit(ERROR_UNKNOWN) {
        // release 与在途 submit 竞争时，已入队任务仍可能被执行器拉起：此处二次校验
        if (released) return@submit ERROR_UNKNOWN
        val nui = native ?: createNative().also { native = it }
        activeToken = token
        terminalToken = 0L
        val expectedSessionId = sessionId
        val callback = object : INativeStreamInputTtsCallback {
            override fun onStreamInputTtsEventCallback(
                event: INativeStreamInputTtsCallback.StreamInputTtsEvent?,
                taskId: String?,
                sessionId: String?,
                retCode: Int,
                errorMsg: String?,
                timestamp: String?,
                allResponse: String?,
            ) {
                // NativeNui 仅保存最近一次 start 的回调；旧事件也可能从新回调进入。
                if (released || activeToken != token) return
                if (!sessionId.isNullOrBlank() && sessionId != expectedSessionId) return
                val mapped = mapEvent(event)
                val terminal = mapped == AliyunStreamEvent.SYNTHESIS_COMPLETE ||
                    mapped == AliyunStreamEvent.TASK_FAILED
                // 仅当前任务可写引擎终态哨兵：迟到旧任务回调不得污染新任务状态
                if (terminal && activeToken == token) terminalToken = token
                callbacks.onEvent(mapped, retCode, errorMsg, timestamp, allResponse)
                if (terminal) complete(token)
            }

            override fun onStreamInputTtsDataCallback(data: ByteArray?) {
                if (!released && activeToken == token && terminalToken != token && data != null && data.isNotEmpty()) {
                    callbacks.onAudio(data)
                }
            }
        }
        val ret = try {
            nui.startStreamInputTts(callback, ticket, parameters, sessionId, logLevel, false)
        } catch (t: Throwable) {
            if (activeToken == token) {
                activeToken = 0L
                terminalToken = 0L
            }
            throw t
        }
        if (ret != 0 && activeToken == token) {
            // 建连失败/超时（如 144502）不代表 SDK 内部任务已收尾：显式 cancel 清理；
            // 若期间已收到终态事件则跳过 cancel，避免对已结束任务重复操作
            val wasTerminal = terminalToken == token
            activeToken = 0L
            terminalToken = 0L
            if (!wasTerminal) {
                try {
                    nui.cancelStreamInputTts()
                } catch (_: Exception) {
                    // 启动失败后的资源清理异常不覆盖原始错误码
                }
            }
        }
        ret
    }

    override fun send(token: Long, text: String): Int = submit(ERROR_INVALID_STATE) {
        if (released || activeToken != token) return@submit ERROR_INVALID_STATE
        native?.sendStreamInputTts(text) ?: ERROR_NOT_CONNECTED
    }

    override fun asyncStop(token: Long): Int = submit(ERROR_INVALID_STATE) {
        if (released || activeToken != token) return@submit ERROR_INVALID_STATE
        native?.asyncStopStreamInputTts() ?: ERROR_NOT_CONNECTED
    }

    override fun cancel(token: Long) {
        try {
            executor.execute {
                if (activeToken == token) {
                    val wasTerminal = terminalToken == token
                    activeToken = 0L
                    terminalToken = 0L
                    // 终态后 SDK 已自行结束连接，不再重复 cancel
                    if (!wasTerminal) {
                        try {
                            native?.cancelStreamInputTts()
                        } catch (_: Exception) {
                            // 取消用于失败/停止后的资源回收，SDK 侧异常不向业务传播
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            // 引擎正在释放：释放任务会兜底取消并回收
        }
    }

    override fun complete(token: Long) {
        try {
            executor.execute {
                if (activeToken == token) activeToken = 0L
            }
        } catch (_: RejectedExecutionException) {
            // 引擎已释放
        }
    }

    override fun release() {
        if (released) return
        released = true
        try {
            executor.execute {
                val nui = native
                val hadActiveTask = activeToken != 0L && terminalToken != activeToken
                native = null
                activeToken = 0L
                terminalToken = 0L
                if (nui != null) {
                    if (hadActiveTask) {
                        try {
                            nui.cancelStreamInputTts()
                        } catch (_: Exception) {
                            // 释放阶段的取消失败不阻断 native 实例释放
                        }
                    }
                    try {
                        nui.release()
                    } catch (_: Exception) {
                        // native 已释放或库未加载时忽略
                    }
                }
                executor.shutdown()
            }
        } catch (_: RejectedExecutionException) {
            // 已释放
        }
    }

    private fun <T> submit(fallback: T, block: () -> T): T {
        if (released) return fallback
        return try {
            executor.submit(Callable { block() }).get()
        } catch (_: RejectedExecutionException) {
            fallback
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            fallback
        } catch (e: ExecutionException) {
            TtsLogger.e("AliyunNuiTtsEngine: SDK call failed", e.cause ?: e)
            fallback
        } catch (e: Exception) {
            TtsLogger.e("AliyunNuiTtsEngine: unexpected SDK call failure", e)
            fallback
        }
    }

    private fun mapEvent(event: INativeStreamInputTtsCallback.StreamInputTtsEvent?): AliyunStreamEvent {
        return when (event) {
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SYNTHESIS_STARTED ->
                AliyunStreamEvent.SYNTHESIS_STARTED
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SENTENCE_BEGIN ->
                AliyunStreamEvent.SENTENCE_BEGIN
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SENTENCE_SYNTHESIS ->
                AliyunStreamEvent.SENTENCE_SYNTHESIS
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SENTENCE_END ->
                AliyunStreamEvent.SENTENCE_END
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_SYNTHESIS_COMPLETE ->
                AliyunStreamEvent.SYNTHESIS_COMPLETE
            INativeStreamInputTtsCallback.StreamInputTtsEvent.STREAM_INPUT_TTS_EVENT_TASK_FAILED ->
                AliyunStreamEvent.TASK_FAILED
            null -> AliyunStreamEvent.UNKNOWN
        }
    }

    private companion object {
        /** NUI SDK 通用未知错误码（含 native 库加载失败） */
        const val ERROR_UNKNOWN = 999999

        /** 当前不处于可发送/可结束状态（本地状态守卫，与 SDK 144500 语义一致） */
        const val ERROR_INVALID_STATE = 144500

        /** 未连接或连接已断开 */
        const val ERROR_NOT_CONNECTED = 144505
    }
}

/**
 * 生成百炼 ticket 所需的匿名设备标识。
 *
 * 使用 Android ID 做应用域哈希（不直接上传原始系统标识），仅用于服务端日志追踪，
 * 不参与鉴权；无法获取时回落固定占位值。
 */
internal object AliyunDeviceId {

    private const val FALLBACK = "talkify_android"

    /**
     * 读取 Android ID 仅用于生成应用域哈希后的链路追踪 ID（不上传原始标识、不参与鉴权），
     * 因此显式抑制设备标识类 Lint 提示。
     */
    @SuppressLint("HardwareIds")
    fun resolve(): String {
        val context = TalkifyAppHolder.getContext() ?: return FALLBACK
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Exception) {
            null
        }
        return derive(androidId)
    }

    internal fun derive(androidId: String?): String {
        val raw = androidId?.trim().orEmpty()
        if (raw.isEmpty()) return FALLBACK
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("talkify:$raw".toByteArray(Charsets.UTF_8))
            "talkify_" + digest.take(16).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            FALLBACK
        }
    }
}
