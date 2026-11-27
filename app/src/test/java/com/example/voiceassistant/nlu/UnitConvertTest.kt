package com.example.voiceassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 单位换算测试。
 *
 * 这类功能最怕「差不多对」：4 公里换成 4000 米是常识，写成 400 也没人立刻发现，
 * 但用户拿去算药量、算里程就会出事。所以每个族都钉一个已知值。
 */
class UnitConvertTest {

    private fun value(v: Double, from: String, to: String): Double? =
        UnitConvert.convert(v, from, to)?.value

    @Test
    fun `长度`() {
        assertEquals(3000.0, value(3.0, "公里", "米")!!, 1e-9)
        assertEquals(1000.0, value(1.0, "km", "m")!!, 1e-9)
        // 1 英里 = 1.609344 公里
        assertEquals(1.609344, value(1.0, "英里", "公里")!!, 1e-6)
        assertEquals(12.0, value(1.0, "英尺", "英寸")!!, 1e-6)
        // 1 里 = 500 米
        assertEquals(500.0, value(1.0, "里", "米")!!, 1e-9)
        assertEquals(100.0, value(1.0, "米", "厘米")!!, 1e-9)
    }

    @Test
    fun `重量`() {
        assertEquals(0.5, value(1.0, "斤", "千克")!!, 1e-9)
        assertEquals(10.0, value(1.0, "斤", "两")!!, 1e-9)
        assertEquals(1000.0, value(1.0, "千克", "克")!!, 1e-9)
        assertEquals(1000.0, value(1.0, "公斤", "克")!!, 1e-9)
        assertEquals(0.45359237, value(1.0, "磅", "千克")!!, 1e-9)
    }

    @Test
    fun `温度是仿射变换 不能按比例`() {
        assertEquals(37.7778, value(100.0, "华氏度", "摄氏度")!!, 1e-3)
        assertEquals(32.0, value(0.0, "摄氏度", "华氏度")!!, 1e-9)
        assertEquals(212.0, value(100.0, "摄氏度", "华氏度")!!, 1e-9)
        assertEquals(273.15, value(0.0, "摄氏度", "开尔文")!!, 1e-9)
        assertEquals(-40.0, value(-40.0, "摄氏度", "华氏度")!!, 1e-9)
    }

    @Test
    fun `面积体积存储时间速度`() {
        // 1 公顷 = 15 亩
        assertEquals(15.0, value(1.0, "公顷", "亩")!!, 1e-6)
        assertEquals(1000.0, value(1.0, "升", "毫升")!!, 1e-9)
        assertEquals(1024.0, value(1.0, "gb", "mb")!!, 1e-9)
        assertEquals(60.0, value(1.0, "小时", "分钟")!!, 1e-9)
        assertEquals(7.0, value(1.0, "周", "天")!!, 1e-9)
        // 60 km/h ≈ 16.667 m/s
        assertEquals(16.6667, value(60.0, "公里/小时", "米/秒")!!, 1e-3)
    }

    @Test
    fun `不同族不能换 也不瞎猜`() {
        assertNull(value(1.0, "公里", "公斤"))
        assertNull(value(1.0, "摄氏度", "米"))
        assertNull(value(1.0, "光年", "米"))
        assertEquals(false, UnitConvert.compatible("公里", "公斤"))
        assertEquals(true, UnitConvert.compatible("公里", "英里"))
    }

    @Test
    fun `数字格式好念`() {
        assertEquals("3000", UnitConvert.format(3000.0))
        assertEquals("1.5", UnitConvert.format(1.5))
        assertEquals("1.609", UnitConvert.format(1.609344))
        assertEquals("-40", UnitConvert.format(-40.0))
    }
}
