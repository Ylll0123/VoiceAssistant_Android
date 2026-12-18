package com.example.voiceassistant.provider

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.BusReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 场景编排测试：只验证流程与回话，不碰手机。
 *
 * 这里钉住三件事：场景一共六个（没有会议）、某一步缺权限时把
 * `need_permission` 带出去（否则用户只看到「勿扰没成」却没地方开权限）、
 * 失败时仍把做成的步骤说清楚。
 */
class RoutineSupplyTest {

    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 18, 22, 0)

    private fun run(
        name: String,
        call: (String, BusArgs) -> BusReply = { _, _ -> BusReply.ok("好了") }
    ): BusReply {
        val supply = RoutineSupply(call) { now }.all.first { it.name == "routine/run" }
        return supply.invoke(BusArgs.of("name" to name))
    }

    @Test
    fun `一共六个场景 没有会议`() {
        val list = RoutineSupply({ _, _ -> BusReply.ok("好了") }) { now }
            .all.first { it.name == "routine/list" }.invoke(BusArgs.EMPTY)
        assertTrue(list.ok)
        for (name in listOf("睡觉", "起床", "出门", "专注", "回家", "找手机")) {
            assertTrue("缺场景：$name", list.speech.contains("$name（"))
        }
        assertFalse("不应该再有会议", list.speech.contains("会议"))
        // 六个场景之间五个分号
        assertEquals(5, list.speech.count { it == '；' })

        val absent = run("会议")
        assertFalse(absent.ok)
        assertTrue(absent.speech.contains("没有「会议」这个场景"))
    }

    @Test
    fun `某一步缺权限时把 need_permission 带出去`() {
        val reply = run("睡觉") { service, _ ->
            if (service == "system/dnd") {
                BusReply.fail("改勿扰需要「勿扰权限」，现在还没给。", "need_permission" to "dnd")
            } else {
                BusReply.ok("好了")
            }
        }
        assertFalse(reply.ok)
        assertEquals("dnd", reply.data["need_permission"])
        // 其余步骤照做、结果照说
        assertTrue(reply.speech.contains("亮度调到最低"))
        assertTrue(reply.speech.contains("勿扰没成"))
    }

    @Test
    fun `全部成功时不带 need_permission`() {
        val reply = run("专注")
        assertTrue(reply.ok)
        assertNull(reply.data["need_permission"])
        assertEquals("0", reply.data["failed"])
        assertTrue(reply.speech.contains("25 分钟后叫你"))
    }
}
