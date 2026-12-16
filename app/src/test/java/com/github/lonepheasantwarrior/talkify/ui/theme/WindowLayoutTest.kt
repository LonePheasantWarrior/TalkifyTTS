package com.github.lonepheasantwarrior.talkify.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowLayoutTest {

    @Test
    fun phonePortraitUsesFullWidth() {
        val layout = WindowLayout(widthDp = 393)
        assertTrue(layout.isCompactWidth)
        assertEquals(0f, layout.contentEdgeInset.value)
        assertEquals(WindowLayout.CONTENT_MAX_WIDTH_DP.dp.value, layout.contentMaxWidth.value)
    }

    @Test
    fun wideWindowsCenterContentColumn() {
        val tabletPortrait = WindowLayout(widthDp = 800)
        assertFalse(tabletPortrait.isCompactWidth)
        assertEquals(100f, tabletPortrait.contentEdgeInset.value)

        val tabletLandscape = WindowLayout(widthDp = 1280)
        assertFalse(tabletLandscape.isCompactWidth)
        assertEquals(340f, tabletLandscape.contentEdgeInset.value)

        val foldableInner = WindowLayout(widthDp = 673)
        assertEquals(36.5f, foldableInner.contentEdgeInset.value)
    }

    @Test
    fun compactBreakpointMatchesMaterialMediumBoundary() {
        assertTrue(WindowLayout(599).isCompactWidth)
        assertFalse(WindowLayout(600).isCompactWidth)
        assertFalse(WindowLayout(839).isCompactWidth)
        assertFalse(WindowLayout(840).isCompactWidth)
        // 600dp 起内容列开始居中；不足 600dp 时不产生边缘内缩
        assertEquals(0f, WindowLayout(599).contentEdgeInset.value)
        assertEquals(0f, WindowLayout(600).contentEdgeInset.value)
        assertEquals(0.5f, WindowLayout(601).contentEdgeInset.value)
    }

    @Test
    fun phoneFormFactorSeparatesPhonesFromSw600Devices() {
        assertTrue(isPhoneFormFactor(599))
        assertFalse(isPhoneFormFactor(600))
        assertFalse(isPhoneFormFactor(800))
    }
}
