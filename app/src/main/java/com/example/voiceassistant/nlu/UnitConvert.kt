package com.example.voiceassistant.nlu

/**
 * 单位换算：**纯函数，不碰任何 Android API**。
 *
 * ## 为什么不交给大模型
 * 「3 公里是多少米」这类问题，模型经常算得对、偶尔算错一位小数，而用户没有校验手段。
 * 换算本质是一次乘除，本地做 100% 准确、零延迟、不花钱——没有理由外发。
 *
 * ## 设计
 * 每个单位记成「换算到基准单位要乘多少」，同族的两个单位之间换算就是
 * `value × from.factor ÷ to.factor`。温度不服从这个规律（它是仿射变换），
 * 单独一支处理。
 *
 * 别名认中文和英文两套：用户可能说「3 英里」也可能说「3 miles」。
 */
object UnitConvert {

    /** 一个单位：属于哪一族、换算到基准要乘多少 */
    private data class Unit(val family: String, val factor: Double)

    /** 换算结果。单位名由调用方拼——它知道用户原话里用的是哪个写法 */
    data class Converted(val value: Double)

    /**
     * 换算。不认识单位、或者两个单位不是一族时返回 null——
     * 交给调用方去解释「公里不能换成公斤」，而不是猜一个数糊过去。
     */
    fun convert(value: Double, from: String, to: String): Converted? {
        val a = lookup(from) ?: return null
        val b = lookup(to) ?: return null

        if (a.family == FAMILY_TEMP) {
            if (b.family != FAMILY_TEMP) return null
            val celsius = toCelsius(value, from)
            return Converted(fromCelsius(celsius, to))
        }

        if (a.family != b.family) return null
        return Converted(value * a.factor / b.factor)
    }

    /** 两个单位能不能换：用来在失败时给一句准确的原因 */
    fun compatible(from: String, to: String): Boolean {
        val a = lookup(from) ?: return false
        val b = lookup(to) ?: return false
        return a.family == b.family
    }

    fun known(unit: String): Boolean = lookup(unit) != null

    // ------------------------------------------------------------------ 内部

    private fun lookup(raw: String): Unit? = UNITS[normalize(raw)]

    /** 去掉空格、统一小写、把「平方千米」这类写法收敛到表里的键 */
    private fun normalize(raw: String): String = raw.trim().lowercase()
        .replace(" ", "")
        .replace("每", "/")

    private fun toCelsius(value: Double, unit: String): Double = when (normalize(unit)) {
        "f", "华氏度", "华氏", "°f" -> (value - 32) * 5 / 9
        "k", "开尔文", "k开" -> value - 273.15
        else -> value
    }

    private fun fromCelsius(celsius: Double, unit: String): Double = when (normalize(unit)) {
        "f", "华氏度", "华氏", "°f" -> celsius * 9 / 5 + 32
        "k", "开尔文" -> celsius + 273.15
        else -> celsius
    }

    /** 数字格式：整数就不带小数点，否则最多留三位（1 英里 = 1.609 公里，够用且好念） */
    fun format(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "算不出来"
        val rounded = Math.round(value * 1000.0) / 1000.0
        return if (rounded == Math.floor(rounded) && Math.abs(rounded) < 1e15) {
            rounded.toLong().toString()
        } else {
            // 必须用 valueOf：BigDecimal(double) 会按二进制原样展开，
            // 1.609 会变成 1.6089999999999999…
            java.math.BigDecimal.valueOf(rounded).stripTrailingZeros().toPlainString()
        }
    }


    private const val FAMILY_TEMP = "temp"

    /**
     * 单位表。
     *
     * 基准单位：长度米、重量千克、面积平方米、体积升、存储字节、时间秒、速度米每秒、温度摄氏度。
     */
    private val UNITS: Map<String, Unit> = buildMap {
        fun add(family: String, factor: Double, vararg names: String) {
            names.forEach { name -> put(name, Unit(family, factor)) }
        }

        // 长度（基准：米）
        add("len", 0.001, "mm", "毫米", "公厘")
        add("len", 0.01, "cm", "厘米", "公分")
        add("len", 0.1, "dm", "分米")
        add("len", 1.0, "m", "米", "公尺")
        add("len", 1000.0, "km", "千米", "公里")
        add("len", 500.0, "里")
        add("len", 0.0254, "in", "英寸")
        add("len", 0.3048, "ft", "英尺", "foot", "feet")
        add("len", 0.9144, "yd", "码")
        add("len", 1609.344, "mi", "英里", "mile", "miles")

        // 重量（基准：千克）
        add("weight", 0.000001, "mg", "毫克")
        add("weight", 0.001, "g", "克")
        add("weight", 1.0, "kg", "千克", "公斤")
        add("weight", 0.5, "斤")
        add("weight", 0.05, "两")
        add("weight", 1000.0, "t", "吨")
        add("weight", 0.45359237, "lb", "磅", "pound", "pounds")
        add("weight", 0.028349523125, "oz", "盎司")

        // 面积（基准：平方米）
        add("area", 0.0001, "平方厘米", "cm2", "cm²")
        add("area", 1.0, "平方米", "平米", "m2", "m²")
        add("area", 1_000_000.0, "平方公里", "平方千米", "km2", "km²")
        add("area", 10_000.0, "公顷")
        add("area", 666.6666666667, "亩")

        // 体积（基准：升）
        add("volume", 0.001, "毫升", "ml")
        add("volume", 1.0, "升", "l")
        add("volume", 1000.0, "立方米", "m3", "m³")
        add("volume", 3.785411784, "加仑", "gallon")

        // 存储（基准：字节）
        add("data", 1.0, "b", "字节", "byte")
        add("data", 1024.0, "kb")
        add("data", 1024.0 * 1024, "mb")
        add("data", 1024.0 * 1024 * 1024, "gb")
        add("data", 1024.0 * 1024 * 1024 * 1024, "tb")

        // 时间（基准：秒）
        add("time", 1.0, "秒", "s", "second", "seconds")
        add("time", 60.0, "分钟", "分", "min", "minute", "minutes")
        add("time", 3600.0, "小时", "时", "h", "hour", "hours")
        add("time", 86400.0, "天", "日", "d", "day", "days")
        add("time", 604800.0, "周", "星期", "礼拜", "w", "week", "weeks")

        // 速度（基准：米每秒）
        add("speed", 1.0, "米/秒", "m/s")
        add("speed", 0.2777777778, "公里/小时", "千米/小时", "km/h", "kmh")
        add("speed", 0.44704, "英里/小时", "mph")

        // 温度（单独一支，因子不用）
        add(FAMILY_TEMP, 1.0, "c", "摄氏度", "度", "°c")
        add(FAMILY_TEMP, 1.0, "f", "华氏度", "华氏", "°f")
        add(FAMILY_TEMP, 1.0, "k", "开尔文")
    }
}
