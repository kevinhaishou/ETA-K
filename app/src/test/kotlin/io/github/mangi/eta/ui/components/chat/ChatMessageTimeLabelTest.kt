package io.github.mangi.eta.ui.components.chat

import java.util.Calendar
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 气泡时间文案：只用固定 Calendar 造样例，避免跨天/跨年边界下测试随机器时区漂移。
 */
class ChatMessageTimeLabelTest {

    private val locale = Locale.CHINA

    private fun at(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, day, hour, minute, 0)
    }.timeInMillis

    @Test
    fun `unknown timestamp renders nothing`() {
        assertNull(formatChatMessageTime(createdAt = 0L, now = at(2026, 12, 23, 20, 0), locale = locale))
    }

    @Test
    fun `same day shows only hour and minute`() {
        assertEquals(
            "09:05",
            formatChatMessageTime(createdAt = at(2026, 12, 23, 9, 5), now = at(2026, 12, 23, 23, 59), locale = locale),
        )
    }

    @Test
    fun `previous day is prefixed with yesterday`() {
        assertEquals(
            "昨天 23:58",
            formatChatMessageTime(createdAt = at(2026, 12, 22, 23, 58), now = at(2026, 12, 23, 0, 3), locale = locale),
        )
    }

    @Test
    fun `same year older day shows month and day`() {
        assertEquals(
            "12-01 08:30",
            formatChatMessageTime(createdAt = at(2026, 12, 1, 8, 30), now = at(2026, 12, 23, 12, 0), locale = locale),
        )
    }

    @Test
    fun `previous year outside yesterday window includes full date`() {
        // 跨年但不在「昨天」窗口内（相隔两天以上）才需要带年份，否则按昨天显示更直观。
        assertEquals(
            "2025-12-30 23:59",
            formatChatMessageTime(createdAt = at(2025, 12, 30, 23, 59), now = at(2026, 1, 1, 0, 30), locale = locale),
        )
    }

    @Test
    fun `new year yesterday still prefixed`() {
        assertEquals(
            "昨天 22:00",
            formatChatMessageTime(createdAt = at(2025, 12, 31, 22, 0), now = at(2026, 1, 1, 9, 0), locale = locale),
        )
    }
}
