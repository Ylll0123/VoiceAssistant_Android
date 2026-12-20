package com.example.remindercenter.reminder

import org.junit.Assert.assertEquals
import org.junit.Test

/** 「还有多久」文案：把进位边界（秒 → 分 → 小时 → 天）和到点都钉住 */
class CountdownTest {

    @Test
    fun `不足一分钟只显示秒`() {
        assertEquals("还有 45 秒", Countdown.format(45_000L))
        assertEquals("还有 1 秒", Countdown.format(1L))
    }

    @Test
    fun `不满整秒向上取整不会提前说到点`() {
        assertEquals("还有 1 秒", Countdown.format(300L))
    }

    @Test
    fun `分与秒补零`() {
        assertEquals("还有 2 分 05 秒", Countdown.format(125_000L))
        assertEquals("还有 59 分 59 秒", Countdown.format(3_599_000L))
    }

    @Test
    fun `满一小时按小时与分显示`() {
        assertEquals("还有 1 小时 0 分", Countdown.format(3_600_000L))
        assertEquals("还有 2 小时 5 分", Countdown.format(2L * 3_600_000L + 5 * 60_000L))
        assertEquals("还有 23 小时 59 分", Countdown.format(86_399_000L))
    }

    @Test
    fun `满一天按天与小时显示`() {
        assertEquals("还有 1 天 0 小时", Countdown.format(86_400_000L))
        assertEquals("还有 2 天 3 小时", Countdown.format(2L * 86_400_000L + 3 * 3_600_000L))
    }

    @Test
    fun `到点或已过期显示到点啦`() {
        assertEquals("到点啦", Countdown.format(0L))
        assertEquals("到点啦", Countdown.format(-5_000L))
    }
}
