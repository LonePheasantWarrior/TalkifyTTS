package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 横向滚动列表边缘渐隐。
 *
 * 仅当对应方向仍有可滚动内容时才淡出该侧边缘（DstIn 渐变遮罩），让被裁切的条目
 * 自然消隐而不是在边界处被硬切，同时提示横向可滚动；内容未溢出时不施加任何图层，
 * 不增加额外离屏合成开销。
 */
@Composable
internal fun Modifier.horizontalEdgeFade(
    state: LazyListState,
    fadeWidth: Dp = 20.dp,
): Modifier {
    val canScrollBackward by remember(state) { derivedStateOf { state.canScrollBackward } }
    val canScrollForward by remember(state) { derivedStateOf { state.canScrollForward } }
    if (!canScrollBackward && !canScrollForward) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (size.width <= 0f) return@drawWithContent
            val fadePx = fadeWidth.toPx().coerceAtMost(size.width / 4f)
            val fadeFraction = fadePx / size.width
            val brush = Brush.horizontalGradient(
                0f to if (canScrollBackward) Color.Transparent else Color.Black,
                fadeFraction to Color.Black,
                1f - fadeFraction to Color.Black,
                1f to if (canScrollForward) Color.Transparent else Color.Black,
            )
            drawRect(brush = brush, blendMode = BlendMode.DstIn)
        }
}
