package com.example.voiceassistant.provider

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.core.LlmBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.Random

/**
 * 工具域里「不联网那几条」的测试。
 *
 * 换算、天数、随机都必须是**可复现**的：`now` 和 `random` 从外面注入，
 * 所以这里能钉住具体结果，而不是只能断言「在一个范围里」。
 */
class ToolSupplyTest {

    /** 2026-11-03 10:00 周二 */
    private val fixedNow: LocalDateTime = LocalDateTime.of(2026, 11, 3, 10, 0)

    private val noLlm = object : LlmBridge {
        override fun complete(prompt: String, systemHint: String, maxTokens: Int): String? = null
    }

    private fun supply(random: Random = Random(42)): ToolSupply =
        ToolSupply(llm = noLlm, now = { fixedNow }, random = random)

    private fun invoke(name: String, vararg args: Pair<String, String>) =
        supply().all.first { it.name == name }.invoke(BusArgs.of(*args))

    @Test
    fun `单位换算给的是准确值`() {
        val reply = invoke("tool/unit_convert", "value" to "3", "from" to "公里", "to" to "米")
        assertTrue(reply.speech, reply.ok)
        assertEquals("3 公里 = 3000 米。", reply.speech)
        assertEquals("3000", reply.data["value"])
    }

    @Test
    fun `换算不了一族就说清原因`() {
        val cross = invoke("tool/unit_convert", "value" to "1", "from" to "公里", "to" to "公斤")
        assertEquals(false, cross.ok)
        assertTrue(cross.speech, cross.speech.contains("不是一类"))

        val unknown = invoke("tool/unit_convert", "value" to "1", "from" to "光年", "to" to "米")
        assertEquals(false, unknown.ok)
        assertTrue(unknown.speech, unknown.speech.contains("不认识"))
    }

    @Test
    fun `距离元旦还有几天`() {
        val reply = invoke("tool/days_until", "date" to "2027-01-01")
        assertTrue(reply.speech, reply.ok)
        // 2026-11-03 → 2027-01-01 共 59 天
        assertEquals("59", reply.data["days"])
        assertTrue(reply.speech, reply.speech.contains("还有 59 天"))
    }

    @Test
    fun `今天和已经过去的日子`() {
        val today = invoke("tool/days_until", "date" to "2026-11-03")
        assertTrue(today.speech, today.speech.contains("就是今天"))

        val past = invoke("tool/days_until", "date" to "2026-11-01")
        assertTrue(past.speech, past.speech.contains("已经过去 2 天"))
    }

    @Test
    fun `掷骰子结果可复现且在范围内`() {
        val first = invoke("tool/random", "kind" to "dice", "times" to "5", "sides" to "6")
        val second = invoke("tool/random", "kind" to "dice", "times" to "5", "sides" to "6")
        assertTrue(first.speech, first.ok)
        // 同一个种子必须得到同一个结果，否则测试等于没测
        assertEquals(first.speech, second.speech)
        first.data["value"]!!.split(",").forEach { roll ->
            assertTrue("点数应在 1~6：$roll", roll.toInt() in 1..6)
        }
    }

    @Test
    fun `随机数范围反了要拒绝`() {
        val reply = invoke("tool/random", "kind" to "number", "min" to "100", "max" to "1")
        assertEquals(false, reply.ok)
        assertTrue(reply.speech, reply.speech.contains("范围不对"))
    }
}
