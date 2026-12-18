package com.example.voiceassistant.nlu

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线问答测试：只有写死的常识与身份问题能答，别的都要返回 null
 * （交给缓存或如实说没联网），不能为了「显得能答」去编。
 */
class OfflineQaTest {

    @Test
    fun `身份和用法能答 且只提六种场景`() {
        assertTrue(OfflineQa.answer("你是谁")!!.contains("HardlySeek"))
        val can = OfflineQa.answer("你能做什么")!!
        assertTrue(can.contains("算数"))
        assertTrue(can.contains("六种场景"))
        assertTrue(can.contains("找手机"))
        assertFalse("没有会议模式", can.contains("会议"))
        assertTrue(OfflineQa.answer("怎么用")!!.contains("按住输入框"))
        assertTrue(OfflineQa.answer("没网能用吗")!!.contains("离线都能用"))
    }

    @Test
    fun `要联网的直说做不了`() {
        assertTrue(OfflineQa.answer("明天天气怎么样")!!.contains("没联网"))
        assertTrue(OfflineQa.answer("把这句话翻译成英文")!!.contains("翻译要联网"))
        assertTrue(OfflineQa.answer("apple 是什么意思")!!.contains("查单词要联网"))
        assertTrue(OfflineQa.answer("今天有什么新闻")!!.contains("没联网"))
    }

    @Test
    fun `常见寒暄与常识`() {
        assertTrue(OfflineQa.answer("你好")!!.contains("我在"))
        assertTrue(OfflineQa.answer("谢谢你")!!.contains("不客气"))
        assertTrue(OfflineQa.answer("讲个笑话")!!.contains("程序员"))
        assertTrue(OfflineQa.answer("我有点累")!!.contains("歇一会儿"))

        assertTrue(OfflineQa.answer("中国的首都是哪里")!!.contains("北京"))
        assertTrue(OfflineQa.answer("红楼梦的作者是谁")!!.contains("曹雪芹"))
        assertTrue(OfflineQa.answer("谁写的三国演义")!!.contains("罗贯中"))
        assertTrue(OfflineQa.answer("一年有多少天")!!.contains("365"))
    }

    @Test
    fun `不知道的和指令类都不乱答`() {
        assertNull(OfflineQa.answer("解释一下傅里叶变换"))
        assertNull(OfflineQa.answer("帮我定个七点的闹钟"))
        assertNull(OfflineQa.answer("打开手电筒"))
        assertNull(OfflineQa.answer("   "))
    }
}
