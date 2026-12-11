package com.example.voiceassistant.nlu

import com.example.voiceassistant.bus.ServiceBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「接着上一句」的测试。
 *
 * 这一层最重要的不是「能补全」，而是**不该补全的时候一次都别补**——
 * 猜错对象比不猜更伤用户信任。
 */
class FollowUpTest {

    private val now = 1_800_000_000_000L

    private fun last(service: String, vararg args: Pair<String, String>, at: Long = now) =
        ServiceBus.LastCall(service, args.toMap(), "办好了", at)

    // ------------------------------------------------------------ 正常补全

    @Test
    fun `刚开了手电筒，说关掉就关手电筒`() {
        val hit = FollowUp.resolve("关掉", last("device/flashlight", "action" to "on"), now)
        assertEquals("device/flashlight", hit?.service)
        assertEquals("off", hit?.args?.str("action"))
        assertTrue("要先说清接的是哪个对象", hit?.note.orEmpty().contains("手电筒"))
    }

    @Test
    fun `刚关了手电筒，说打开就再打开`() {
        val hit = FollowUp.resolve("打开", last("device/flashlight", "action" to "off"), now)
        assertEquals("on", hit?.args?.str("action"))
    }

    @Test
    fun `反过来就是按上一条的动作取反`() {
        val hit = FollowUp.resolve("反过来", last("device/flashlight", "action" to "on"), now)
        assertEquals("off", hit?.args?.str("action"))

        val again = FollowUp.resolve("反过来", last("device/flashlight", "action" to "off"), now)
        assertEquals("on", again?.args?.str("action"))
    }

    @Test
    fun `音量沿用上一次调的那一路`() {
        val hit = FollowUp.resolve(
            "小一点",
            last("audio/volume_ctrl", "action" to "up", "stream" to "ring"),
            now
        )
        assertEquals("audio/volume_ctrl", hit?.service)
        assertEquals("down", hit?.args?.str("action"))
        // 「把铃声调小」的下一次不能被悄悄换成媒体音量
        assertEquals("ring", hit?.args?.str("stream"))
    }

    @Test
    fun `放着的音乐说停一下就是暂停`() {
        val hit = FollowUp.resolve("停一下", last("audio/music_ctrl", "action" to "play"), now)
        assertEquals("audio/music_ctrl", hit?.service)
        assertEquals("pause", hit?.args?.str("action"))
    }

    @Test
    fun `刚打开的应用说关掉就是回桌面`() {
        val hit = FollowUp.resolve("关掉", last("device/open_app", "name" to "微信"), now)
        assertEquals("system/global_action", hit?.service)
        assertEquals("home", hit?.args?.str("action"))
    }

    @Test
    fun `勿扰也能接住`() {
        val hit = FollowUp.resolve("关了", last("system/dnd", "action" to "on"), now)
        assertEquals("system/dnd", hit?.service)
        assertEquals("off", hit?.args?.str("action"))
    }

    // ------------------------------------------------------------ 不该补全

    @Test
    fun `说了对象就不算省略句`() {
        val previous = last("device/flashlight", "action" to "on")
        assertNull(FollowUp.resolve("关掉蓝牙", previous, now))
        assertNull(FollowUp.resolve("音量小一点", previous, now))
        assertNull(FollowUp.resolve("关闭勿扰", previous, now))
    }

    @Test
    fun `没有上一条就什么都不猜`() {
        assertNull(FollowUp.resolve("关掉", null, now))
    }

    @Test
    fun `过了十分钟就不算刚才`() {
        val old = last("device/flashlight", "action" to "on", at = now - FollowUp.FRESH_MS - 1)
        assertNull(FollowUp.resolve("关掉", old, now))
    }

    @Test
    fun `上一条不是可接的对象就不补`() {
        // 查天气之后说「关掉」，正确做法是问一句，而不是随便关个东西
        assertNull(FollowUp.resolve("关掉", last("tool/weather", "city" to "杭州"), now))
    }

    @Test
    fun `长句子不补`() {
        val previous = last("device/flashlight", "action" to "on")
        assertNull(FollowUp.resolve("关掉然后把亮度调到百分之三十", previous, now))
    }

    @Test
    fun `问句不补`() {
        val previous = last("device/flashlight", "action" to "on")
        assertNull(FollowUp.resolve("你觉得今天怎么样", previous, now))
    }

    @Test
    fun `不知道当前状态时反过来也不猜`() {
        // 只有 action=query 的记录，没有「开/关」可言
        assertNull(FollowUp.resolve("反过来", last("device/flashlight", "action" to "query"), now))
    }
}
