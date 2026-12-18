package com.example.voiceassistant.provider

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.BusReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「打开应用再读屏」两步工序测试：用假的总线调用，不碰手机。
 */
class OpenReadSupplyTest {

    private val own = "com.example.voiceassistant"

    private fun supply(call: (String, BusArgs) -> BusReply): OpenReadSupply =
        OpenReadSupply(ownPackage = own, call = call, sleep = {})

    @Test
    fun `先打开 再读 读到别的应用才算数`() {
        var reads = 0
        val r = supply { service, _ ->
            when (service) {
                "device/open_app" -> BusReply.ok("已经打开设置。")
                "system/read_screen" -> {
                    reads++
                    if (reads == 1) {
                        // 第一下还没切走，读到的还是我们自己
                        BusReply.ok("「HardlySeek」这个页面上写着：你好", "text" to "你好", "package" to own)
                    } else {
                        BusReply.ok("「设置」这个页面上写着：网络，蓝牙", "text" to "网络\n蓝牙", "package" to "com.android.settings")
                    }
                }
                else -> BusReply.fail("不应调用 $service")
            }
        }.all.first()

        val reply = r.invoke(BusArgs.of("name" to "设置"))
        assertTrue(reply.ok)
        assertEquals(2, reads)
        assertTrue(reply.speech.contains("已经打开设置"))
        assertTrue(reply.speech.contains("网络，蓝牙"))
        assertEquals("com.android.settings", reply.data["package"])
        assertEquals("网络\n蓝牙", reply.data["text"])
    }

    @Test
    fun `应用打不开就照实说 不去读屏`() {
        var readCalled = false
        val reply = supply { service, _ ->
            when (service) {
                "device/open_app" -> BusReply.fail("手机里没找到「不存在」，也许真没装，或者叫别的名字。")
                else -> { readCalled = true; BusReply.fail("不该走到这") }
            }
        }.all.first().invoke(BusArgs.of("name" to "不存在"))

        assertFalse(reply.ok)
        assertTrue(reply.speech.contains("没找到"))
        assertFalse(readCalled)
    }

    @Test
    fun `一直读到自己的页面时不乱念`() {
        val reply = supply { service, _ ->
            when (service) {
                "device/open_app" -> BusReply.ok("已经打开设置。")
                else -> BusReply.ok("「HardlySeek」这个页面上写着：你好", "text" to "你好", "package" to own)
            }
        }.all.first().invoke(BusArgs.of("name" to "设置"))

        assertFalse(reply.ok)
        assertTrue(reply.speech.contains("还没读到"))
        assertFalse(reply.speech.contains("你好"))
    }

    @Test
    fun `没说应用名就反问`() {
        val reply = supply { _, _ -> BusReply.fail("不该调") }
            .all.first().invoke(BusArgs.EMPTY)
        assertFalse(reply.ok)
        assertTrue(reply.speech.contains("哪个应用"))
    }
}
