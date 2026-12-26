package com.lifemanager.app

import com.lifemanager.app.ui.theme.WindowWidthClass
import com.lifemanager.app.ui.theme.windowWidthClassFor
import org.junit.Assert.assertEquals
import org.junit.Test

/** 窗口宽度档位纯函数：compact <600dp、medium 600–839dp、expanded ≥840dp */
class WindowWidthClassTest {

    @Test
    fun widthDp_mapsToExpectedWindowClass() {
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(320))
        assertEquals(WindowWidthClass.Compact, windowWidthClassFor(599))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(600))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(700))
        assertEquals(WindowWidthClass.Medium, windowWidthClassFor(839))
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(840))
        assertEquals(WindowWidthClass.Expanded, windowWidthClassFor(1280))
    }
}