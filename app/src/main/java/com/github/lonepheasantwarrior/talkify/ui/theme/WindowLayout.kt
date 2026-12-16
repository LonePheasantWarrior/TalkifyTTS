package com.github.lonepheasantwarrior.talkify.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 预览或窗口尚未完成首次测量时的紧凑宽度默认值（常见手机竖屏）。 */
private const val DEFAULT_COMPACT_WIDTH_DP = 360

/**
 * 当前窗口的自适应布局度量。
 *
 * 以 600dp 区分紧凑窗口与宽窗口（600dp 同时是 Material 3 WindowSizeClass 的 Medium
 * 宽度下限与 sw600dp 设备分界）。页面内容统一收束在居中的 [contentMaxWidth] 列内，
 * 避免平板竖屏、平板横屏与分屏窗口下卡片铺满整行导致的失衡；左右边缘的顶栏标题、
 * 底栏悬浮按钮通过 [contentEdgeInset] 与内容列对齐。宽度取自窗口实际像素尺寸减去
 * 横向系统安全区（侧边挖孔/导航栏），与各页 Scaffold 内容区使用同一坐标系，
 * 旋转、分屏、折叠屏尺寸变化时自动更新。
 */
@Immutable
data class WindowLayout(
    /** 窗口宽度（dp，向下取整，避免 599.x dp 被四舍五入误判为宽窗口）。 */
    val widthDp: Int,
) {
    /** 是否为紧凑宽度窗口（< 600dp，如手机竖屏、窄分屏）。 */
    val isCompactWidth: Boolean
        get() = widthDp < MEDIUM_WIDTH_BREAKPOINT_DP

    /** 页面内容列的最大宽度（含内容列自身的内边距）。 */
    val contentMaxWidth: Dp
        get() = CONTENT_MAX_WIDTH_DP.dp

    /** 内容区左右边缘到居中内容列边缘的距离；窄屏下为 0。 */
    val contentEdgeInset: Dp
        get() = ((widthDp - CONTENT_MAX_WIDTH_DP).coerceAtLeast(0) / 2f).dp

    companion object {
        /** 紧凑窗口上限：与 Material 3 WindowSizeClass 的 Medium 宽度下限（600dp）一致。 */
        const val MEDIUM_WIDTH_BREAKPOINT_DP = 600

        /** 内容列最大宽度：保持手机上的阅读行宽，宽屏居中留白。 */
        const val CONTENT_MAX_WIDTH_DP = 600
    }
}

/** 判定设备是否属于手机形态（系统最小宽度 < 600dp，即非 sw600dp 资源限定设备）。 */
fun isPhoneFormFactor(smallestScreenWidthDp: Int): Boolean =
    smallestScreenWidthDp < WindowLayout.MEDIUM_WIDTH_BREAKPOINT_DP

/**
 * 应用内自适应布局度量。默认值为常见手机竖屏尺寸，未包裹 [ProvideWindowLayout]
 * 的预览/测试也能得到合理的紧凑布局。
 */
val LocalWindowLayout = compositionLocalOf {
    WindowLayout(widthDp = DEFAULT_COMPACT_WIDTH_DP)
}

/**
 * 横向系统安全区：系统栏与屏幕缺口（刘海/挖孔），不含输入法。
 *
 * 与 Material 3 Scaffold / TopAppBar 内容避让的横向范围一致；有意不读取
 * `safeDrawing`（其并入了 IME insets），避免输入法动画期间布局随 IME 逐帧失效。
 */
val WindowInsets.Companion.horizontalSafeArea: WindowInsets
    @Composable get() = systemBars.union(displayCutout).only(WindowInsetsSides.Horizontal)

/**
 * 在 Activity 根部注入当前窗口的自适应布局度量，覆盖所有页面与抽屉/弹窗。
 * 放在 `TalkifyTheme` 内部调用；宽度为窗口宽度扣除横向系统安全区后的实际内容宽度
 * （与 Scaffold 的内容内边距一致）。窗口尚未完成首次测量时退化为手机竖屏默认值。
 */
@Composable
fun ProvideWindowLayout(content: @Composable () -> Unit) {
    val containerSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val horizontalSafeArea = WindowInsets.horizontalSafeArea
    val safeWidthPx = containerSize.width -
        horizontalSafeArea.getLeft(density, layoutDirection) -
        horizontalSafeArea.getRight(density, layoutDirection)
    val widthDp = with(density) { safeWidthPx.toDp().value.toInt() }
    val layout = remember(widthDp) {
        WindowLayout(widthDp = if (widthDp > 0) widthDp else DEFAULT_COMPACT_WIDTH_DP)
    }
    CompositionLocalProvider(LocalWindowLayout provides layout, content = content)
}

/**
 * 将元素约束在居中内容列的最大宽度内并撑满可用宽度。
 * 注意修饰符顺序：先 `widthIn` 再 `fillMaxWidth`，父级更窄时自动退化为铺满父级。
 */
fun Modifier.fillContentWidth(layout: WindowLayout): Modifier =
    widthIn(max = layout.contentMaxWidth).fillMaxWidth()
