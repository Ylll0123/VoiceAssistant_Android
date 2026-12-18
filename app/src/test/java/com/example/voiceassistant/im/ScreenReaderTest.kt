package com.example.voiceassistant.im

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 读屏结果整理的纯函数测试：不碰 Android 节点，只喂条目。
 *
 * 守住四件事：先上后下先左后右的阅读顺序、相邻重复不念两遍、
 * 密码只计数不取字、长页面截断并提示后面还有。
 */
class ScreenReaderTest {

    @Test
    fun `按从上到下从左到右排 重复的只留一条`() {
        val entries = listOf(
            ScreenReader.Entry("网络", top = 300, left = 120),
            ScreenReader.Entry("通知", top = 302, left = 40),
            ScreenReader.Entry("通知", top = 305, left = 40),
            ScreenReader.Entry("设置", top = 20, left = 40),
            ScreenReader.Entry("   ", top = 10, left = 0),
            ScreenReader.Entry(" 飞行模式 ", top = 600, left = 40)
        )
        val (lines, hidden) = ScreenReader.merge(entries)
        assertEquals(listOf("设置", "通知", "网络", "飞行模式"), lines)
        assertEquals(0, hidden)
    }

    @Test
    fun `密码框只计数不取字`() {
        val entries = listOf(
            ScreenReader.Entry("登录", top = 10, left = 40),
            ScreenReader.Entry("••••••", top = 200, left = 40, password = true),
            ScreenReader.Entry("", top = 260, left = 40, password = true),
            ScreenReader.Entry("确定", top = 400, left = 40)
        )
        val (lines, hidden) = ScreenReader.merge(entries)
        assertEquals(listOf("登录", "确定"), lines)
        assertEquals(1, hidden)

        val said = ScreenReader.speech("设置", lines, hidden)
        assertEquals("「设置」这个页面上写着：登录，确定（有 1 处密码没念）", said)
    }

    @Test
    fun `拿不到应用名时说屏幕上`() {
        assertEquals(
            "屏幕上写着：欢迎回来",
            ScreenReader.speech(null, listOf("欢迎回来"), 0)
        )
        assertEquals(
            "「微信」这个页面上写着：妈妈，晚点到",
            ScreenReader.speech("微信", listOf("妈妈", "晚点到"), 0)
        )
    }

    @Test
    fun `长页面截断并说明后面还有`() {
        val long = "这是一段很长的页面文字".repeat(40)
        val said = ScreenReader.speech(null, listOf(long), 0, limit = 30)
        assertTrue(said.endsWith("……后面还有"))
        assertTrue(said.length < 60)
        assertTrue(said.startsWith("屏幕上写着："))
    }

    @Test
    fun `没有文字就没有话`() {
        assertEquals("", ScreenReader.speech("相机", emptyList(), 0))
        val (lines, hidden) = ScreenReader.merge(
            listOf(ScreenReader.Entry("  ", top = 1, left = 1))
        )
        assertTrue(lines.isEmpty())
        assertEquals(0, hidden)
    }
}
