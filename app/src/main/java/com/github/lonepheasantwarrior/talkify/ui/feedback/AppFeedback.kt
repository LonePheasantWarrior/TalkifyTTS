package com.github.lonepheasantwarrior.talkify.ui.feedback

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 应用内轻提示的语气
 */
enum class FeedbackTone {
    /** 普通反馈（保存成功、复制成功、下载完成） */
    NEUTRAL,

    /** 错误/受阻反馈（合成失败、校验未通过、资源不可用） */
    ERROR,
}

/**
 * 一条应用内提示消息（视图模型到界面的事件值）
 */
data class FeedbackMessage(
    val text: String,
    val tone: FeedbackTone = FeedbackTone.NEUTRAL,
)

/**
 * Snackbar 展示配置：通过 [SnackbarVisuals] 携带语气，供宿主导航着色
 */
data class FeedbackVisuals(
    override val message: String,
    val tone: FeedbackTone,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = tone == FeedbackTone.ERROR,
    override val duration: SnackbarDuration =
        if (tone == FeedbackTone.ERROR) SnackbarDuration.Long else SnackbarDuration.Short,
) : SnackbarVisuals

/**
 * Activity 级应用内提示分发器
 *
 * 全应用只保留一个 Snackbar 宿主状态，由 MainActivity 提供并经
 * [LocalAppMessenger] 注入；各页面 Scaffold 只负责在自身合适位置渲染
 * [AppSnackbarHost]，不再各自维护 SnackbarHostState 或直接调用 Toast。
 *
 * 采用单消费者 + 仅保留最新一条的策略：新提示会立即取消正在展示的旧提示
 * （collectLatest 取消旧 showSnackbar 时由框架清理当前展示项），连续操作时
 * 不会因为多条提示堆积而反馈滞后。
 */
class AppMessenger internal constructor(
    val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    // 单消费者常驻订阅（UNDISPATCHED）；额外容量 1 + DROP_OLDEST 保证切换瞬间只保留最新一条
    private val incoming = MutableSharedFlow<FeedbackVisuals>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        // UNDISPATCHED：在构造期即完成订阅，避免重建后首个 LaunchedEffect 提示未被接收
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            incoming.collectLatest { visuals ->
                hostState.showSnackbar(visuals)
            }
        }
    }

    fun show(message: String, tone: FeedbackTone = FeedbackTone.NEUTRAL) {
        incoming.tryEmit(FeedbackVisuals(message = message, tone = tone))
    }

    fun show(message: FeedbackMessage) = show(message.text, message.tone)
}

/**
 * 在 Activity 根组合中创建唯一的提示分发器
 */
@Composable
fun rememberAppMessenger(): AppMessenger {
    val scope = rememberCoroutineScope()
    val hostState = remember { SnackbarHostState() }
    return remember(scope, hostState) { AppMessenger(hostState, scope) }
}

val LocalAppMessenger = staticCompositionLocalOf<AppMessenger> {
    error("AppMessenger not provided: wrap the UI with LocalAppMessenger")
}

/**
 * 统一 Snackbar 外观：错误态使用 errorContainer 配色，普通态使用默认反色
 */
@Composable
fun AppSnackbarHost(
    messenger: AppMessenger,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(messenger.hostState, modifier) { data ->
        val isError = (data.visuals as? FeedbackVisuals)?.tone == FeedbackTone.ERROR
        Snackbar(
            snackbarData = data,
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                SnackbarDefaults.color
            },
            contentColor = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                SnackbarDefaults.contentColor
            },
            // 错误态承载在 errorContainer 上：操作/关闭按钮配色跟随正文，避免默认反色对比不足
            actionContentColor = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                SnackbarDefaults.actionContentColor
            },
            dismissActionContentColor = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                SnackbarDefaults.dismissActionContentColor
            },
        )
    }
}
