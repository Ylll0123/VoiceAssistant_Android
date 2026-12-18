package com.example.voiceassistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缓存里两个纯逻辑的测试：问题怎么归一化、哪些问题永不复用。
 * SharedPreferences 的存取本身要 Android 环境，由模拟器实测覆盖。
 */
class QaCacheTest {

    @Test
    fun `归一化去掉标点空格并转小写`() {
        assertEquals("介绍一下你自己", QaCache.normalize(" 介绍一下你自己。 "))
        assertEquals("你是谁", QaCache.normalize("你是谁？"))
        assertEquals("helloworld", QaCache.normalize("Hello, World!"))
        assertEquals(QaCache.normalize("讲个笑话"), QaCache.normalize("讲个笑话！"))
        // 差一个字就是另一个问题，不能配到一块
        assertTrue(QaCache.normalize("讲个笑话") != QaCache.normalize("讲个冷笑话"))
    }

    @Test
    fun `时效性问题不吃缓存`() {
        assertTrue(QaCache.isTimeSensitive(QaCache.normalize("明天会下雨吗")))
        assertTrue(QaCache.isTimeSensitive(QaCache.normalize("今天天气怎么样？")))
        assertTrue(QaCache.isTimeSensitive(QaCache.normalize("今天汇率多少")))
        assertFalse(QaCache.isTimeSensitive(QaCache.normalize("介绍一下你自己")))
        assertFalse(QaCache.isTimeSensitive(QaCache.normalize("彩虹有哪些颜色")))
    }
}
