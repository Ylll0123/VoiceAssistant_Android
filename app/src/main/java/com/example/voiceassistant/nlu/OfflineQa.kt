package com.example.voiceassistant.nlu

/**
 * 离线问答：没联网、模型够不着时，本机能直接答的那部分。
 *
 * ## 能答什么
 * 只放**有确定答案、不依赖实时信息**的内容：
 * - 自我介绍与用法（「你是谁」「你能做什么」「怎么用」）；
 * - 离线能力边界（「没网能用吗」，以及天气 / 翻译 / 查词这类必须联网的说明）；
 * - 常见寒暄（你好、谢谢、讲个笑话、安慰一下）；
 * - 十来条基础常识（首都、节气之外的地理历史常识）。
 *
 * ## 不做什么
 * 不假装知道任何没写在这里的东西——返回 null 交给上层：
 * 先查之前联网答过的缓存（[com.example.voiceassistant.data.QaCache]），
 * 都没有就如实说「现在没联网，这个答不了」。
 *
 * 纯函数，不碰 Android，单测直接喂句子。
 */
object OfflineQa {

    /** 一句话的离线回答；不认识返回 null */
    fun answer(raw: String): String? {
        val text = raw.trim().trim('。', '！', '!', '？', '?', '，', ',', '、', ' ', '~', '～')
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        // 1) 明确要联网的东西：不用兜圈子，直接说清楚
        if (anyOf(text, "天气", "气温", "下雨", "下雪", "空气质量", "刮风吗")) {
            return "现在没联网，天气查不了。联网后再问我一句就行。"
        }
        if (anyOf(text, "翻译", "英文怎么说", "英语怎么说", "日语怎么说", "韩语怎么说", "用英文", "用英语")) {
            return "翻译要联网，现在没联网做不了。"
        }
        if (anyOf(text, "新闻", "热搜", "股价", "汇率", "比分", "发生了什么")) {
            return "查最新消息要联网，现在没联网查不了。"
        }
        if (lower.contains("什么意思") || lower.contains("怎么读") || lower.contains("的音标")) {
            return "查单词要联网，现在没联网查不了。"
        }

        // 2) 身份与用法
        if (anyOf(text, "你是谁", "你叫什么", "你是什么", "介绍一下你", "介绍你自己", "自我介绍")) {
            return "我是 HardlySeek，本机的语音助手。离线也能设闹钟、开手电、调音量、算数换算、打开应用；联网后还能问答、翻译、查天气。"
        }
        if (anyOf(text, "你能做什么", "你会什么", "你有什么功能", "能干什么", "能帮我做什么", "有什么功能")) {
            return "离线也能做：设闹钟和提醒、记待办、开手电、调亮度和音量、放歌、打开应用、看电量、截屏锁屏、算数、单位换算、算还有几天、掷骰子，还有六种场景：睡觉、起床、出门、专注、回家、找手机。联网后还能问答、翻译、查天气和单词。"
        }
        if (anyOf(text, "怎么用", "使用说明", "帮助", "怎么用你")) {
            return "按住输入框说话，松手就发，也可以直接打字。说「打开手电筒」「设个七点闹钟」「算一下 128 乘 36」这类指令我直接办；问问题需要联网。"
        }
        if (anyOf(text, "没网能用吗", "没网还能用吗", "离线能用吗", "离线可以用吗", "断网能用吗", "能离线吗")) {
            return "能。闹钟提醒、手电、亮度音量、音乐、打开应用、电量、截屏锁屏、算数、单位换算、倒计时和六种场景，离线都能用；问答、翻译、天气要联网。"
        }
        if (anyOf(text, "你是机器人吗", "你是人工智能吗", "你是真人吗")) {
            return "我是应用里的语音助手，不是真人。"
        }
        if (anyOf(text, "你几岁", "你多大了")) {
            return "刚上线不久，还在学。"
        }
        if (anyOf(text, "你是男的", "你是女的", "你是男生", "你是女生")) {
            return "我没有性别，是个语音助手。"
        }

        // 3) 寒暄
        if (text in GREETING || anyOf(text, "你好", "您好", "嗨", "哈喽", "在吗", "在不在") ) {
            return "你好，我在。想做什么直接说。"
        }
        if (text.contains("早上好") || text.contains("早安")) return "早上好。"
        if (text.contains("晚上好")) return "晚上好。"
        if (anyOf(text, "谢谢", "感谢", "多谢", "辛苦了")) return "不客气。"
        if (anyOf(text, "对不起", "抱歉", "不好意思")) return "没事。"
        if (anyOf(text, "再见", "拜拜", "回头见", "我走了")) return "好，回头见。"
        if (anyOf(text, "吃饭了吗", "吃了吗")) return "我不吃饭，靠电就行。"
        if (anyOf(text, "讲个笑话", "说个笑话", "来个笑话")) {
            return "为什么程序员总分不清万圣节和圣诞节？因为 Oct 31 等于 Dec 25。"
        }
        if (anyOf(text, "夸夸我", "表扬我", "夸我")) {
            return "你已经把这么多事交给一句话去办了，这本身就挺厉害。"
        }
        if (anyOf(text, "我很难过", "心情不好", "不开心", "好烦", "烦死了", "好累", "太累了", "累死了", "有点累", "压力好大")) {
            return "先歇一会儿。想让我放首歌、把亮度调暗一点，或者设个提醒早点休息，说一声就行。"
        }
        if (anyOf(text, "你真棒", "你真聪明", "你真厉害")) {
            return "谢谢，能离线办的我都尽量自己办。"
        }

        // 4) 基础常识（有确定答案、不随时间变）
        // 「谁写的红楼梦」这种倒装说法单独兜一下
        if (anyOf(text, "谁写", "作者")) {
            AUTHOR_BOOKS.forEach { (book, author) ->
                if (text.contains(book)) return "《$book》的作者是$author。"
            }
        }
        FACT_ANSWERS.forEach { (needles, answer) ->
            if (needles.all { text.contains(it) || lower.contains(it) }) return answer
        }
        return null
    }

    private fun anyOf(text: String, vararg words: String): Boolean = words.any { text.contains(it) }

    private val GREETING = setOf(
        "你好", "您好", "嗨", "哈喽", "在吗", "在不在", "hello", "hi", "hey", "morning"
    )

    /**
     * 常识问答：每个条目的条件都要同时命中，避免「山」「河」这类单字误伤。
     * 只收答案稳定、没有争议的。
     */
    private val FACT_ANSWERS: List<Pair<List<String>, String>> = listOf(
        listOf("中国", "首都") to "中国的首都是北京。",
        listOf("一年", "多少天") to "平年 365 天，闰年 366 天。",
        listOf("一小时", "多少分钟") to "一小时 60 分钟，一天 24 小时。",
        listOf("一分钟", "多少秒") to "一分钟 60 秒。",
        listOf("水的沸点") to "标准大气压下，水的沸点是 100 摄氏度。",
        listOf("圆周率") to "圆周率约等于 3.14159。",
        listOf("光速") to "真空中的光速约每秒 30 万公里。",
        listOf("地球", "月球", "距离") to "地球到月球的平均距离约 38.4 万公里。",
        listOf("太阳系", "行星") to "太阳系有八颗行星。",
        listOf("最大", "海洋") to "最大的海洋是太平洋。",
        listOf("最高", "山峰") to "世界最高峰是珠穆朗玛峰，海拔 8848.86 米。",
        listOf("中国", "多少", "民族") to "中国有 56 个民族。",
        listOf("中国", "国土面积") to "中国陆地面积约 960 万平方公里。",
        listOf("彩虹", "颜色") to "彩虹有七种颜色：红、橙、黄、绿、蓝、靛、紫。",
        listOf("红楼梦", "作者") to "《红楼梦》的作者是曹雪芹。",
        listOf("三国演义", "作者") to "《三国演义》的作者是罗贯中。",
        listOf("西游记", "作者") to "《西游记》的作者是吴承恩。",
        listOf("水浒传", "作者") to "《水浒传》的作者是施耐庵。"
    )

    /** 四大名著作者；「谁写的红楼梦」「红楼梦的作者是谁」都走这里 */
    private val AUTHOR_BOOKS = listOf(
        "红楼梦" to "曹雪芹", "三国演义" to "罗贯中",
        "西游记" to "吴承恩", "水浒传" to "施耐庵"
    )
}
