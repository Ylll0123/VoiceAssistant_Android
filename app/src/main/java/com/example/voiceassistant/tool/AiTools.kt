package com.example.voiceassistant.tool

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.ServiceBus
import com.example.voiceassistant.data.JsonLite

/**
 * 大模型与本机之间的**唯一接口**：把 `tools` 里声明的函数名翻译成总线服务名。
 *
 * ```
 * 模型返回 "device_flashlight"  ──▶  device/flashlight  ──▶  ServiceBus  ──▶ 真实现
 * ```
 *
 * ## 为什么这层现在这么薄
 * v4.0 时这里是「工具清单 + 每个工具的实现」，本地 NLU 想用同一个能力就得再写一遍。
 * 改成总线之后，实现全在 `provider/…`，这层只剩**协议适配**：
 * - 名字转换：模型不认 `/`，只认 `_`；
 * - 参数转换：模型给的是 JSON 字符串，总线要的是扁平 Map；
 * - 结果转换：总线返回 [com.example.voiceassistant.bus.BusReply]，模型只要一句人话。
 *
 * 加一个新能力时，只需要写一个 [com.example.voiceassistant.bus.Supply] 并在
 * [SCHEMA] 里补一段描述——本地和模型两条路同时就有了。
 *
 * ## 声明为什么要手写
 * 描述写得准不准，直接决定模型会不会调错、参数填得对不对。
 * 自动从代码生成描述虽然省事，但会退化成「content: 内容」这种没有信息量的句子。
 * 这三十来行 JSON 换模型少犯一次错，很划算。
 */
class AiTools(private val bus: ServiceBus) {

    /** 一次工具调用（从模型响应里解析出来的） */
    data class Call(val id: String, val name: String, val arguments: String)

    /** 工具清单（OpenAI function calling 的 `tools` 字段） */
    val schema: String get() = SCHEMA

    /** 这个工具名认不认得（单测和调试用） */
    fun knows(toolName: String): Boolean = bus.has(serviceOf(toolName))

    /**
     * 执行一次调用，返回**给模型看的结果**（一句中文）。
     *
     * 不抛异常：任何失败都转成「失败了，原因是…」，让模型自己决定怎么向用户解释。
     */
    fun execute(call: Call, userText: String = ""): String {
        val service = serviceOf(call.name)
        if (!bus.has(service)) return "没有这个工具：${call.name}"

        // 先拿用户原话校对平台：模型漏填「说 QQ 却发微信」就是这里补回来的。
        // 原话走参数而不是成员变量——界面可能同时有两条请求在跑，共享字段会串。
        val raw = PlatformHint.fill(call.name, JsonArgs.flatMap(call.arguments), userText)
        val args = BusArgs.from(raw)
        val reply = bus.call(service, args)
        return reply.speech
    }

    /**
     * 工具名 → 服务名。
     *
     * 只换**第一个**下划线：`msg_query_can_send` → `msg/query_can_send`，
     * 保留动作名里的下划线，不然动作名会被切成好几段。
     * 具体实现统一放在 [ServiceBus.toServiceName]，两边不会各转一套。
     */
    private fun serviceOf(toolName: String): String = ServiceBus.toServiceName(toolName)

    companion object {

        /**
         * 暴露给模型的工具清单。
         *
         * 只放「模型自己做不到」的事：动手机、（真正）联网、算准数。
         * 翻译、解释概念这些它张嘴就来，不必包成工具——工具越多，
         * 每次请求的 token 越多，模型选错的概率也越大。
         *
         * 唯一的例外是 `gen_short_sentence`：它要的不是「一段解释」，
         * 而是「一句能原样粘进聊天框的话」。混在问答里时模型习惯给
         * 「你可以这样说：……」这种带壳的答案，粘过去还得再删一遍。
         */
        val SCHEMA: String = """
[
  {"type":"function","function":{
    "name":"schedule_add_alarm",
    "description":"新建提醒/闹钟。没说时间先问。",
    "parameters":{"type":"object","properties":{
      "content":{"type":"string","description":"提醒的内容，去掉时间词，例如「交作业」"},
      "at":{"type":"string","description":"触发时间，格式必须是 yyyy-MM-dd HH:mm（24 小时制，本地时间）"},
      "minutes":{"type":"number","description":"如果用户说的是「X 分钟后」，用这个字段代替 at"},
      "repeat":{"type":"string","enum":["none","daily","weekly"],"description":"重复规则，默认 none"}
    },"required":["content"]}}},
  {"type":"function","function":{
    "name":"schedule_add_todo",
    "description":"记一条没有具体时间的待办。",
    "parameters":{"type":"object","properties":{
      "content":{"type":"string","description":"待办内容"}
    },"required":["content"]}}},
  {"type":"function","function":{
    "name":"schedule_query",
    "description":"查待办和闹钟。",
    "parameters":{"type":"object","properties":{
      "scope":{"type":"string","enum":["all","today","timed"],"description":"范围，默认 all"}
    }}}},
  {"type":"function","function":{
    "name":"schedule_cancel",
    "description":"按关键词取消待办/闹钟；多条候选要问用户，不许自己挑。",
    "parameters":{"type":"object","properties":{
      "keyword":{"type":"string","description":"内容里的关键词，例如「交作业」"}
    },"required":["keyword"]}}},
  {"type":"function","function":{
    "name":"device_flashlight",
    "description":"开关手电筒。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off"],"description":"开还是关"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"device_brightness",
    "description":"调屏幕亮度：percent 1-100，或 action=up/down/max/min。",
    "parameters":{"type":"object","properties":{
      "percent":{"type":"number","description":"目标亮度 1-100"},
      "action":{"type":"string","enum":["up","down","max","min"],"description":"按档调时用"}
    }}}},
  {"type":"function","function":{
    "name":"device_open_app",
    "description":"打开已安装的应用，名字按原话传。",
    "parameters":{"type":"object","properties":{
      "name":{"type":"string","description":"应用名，例如「微信」「B站」「原神」「学习通」"}
    },"required":["name"]}}},
  {"type":"function","function":{
    "name":"device_battery",
    "description":"看手机电量。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"device_wifi_ctrl",
    "description":"开关 WiFi（新系统只能打开系统面板）。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off"],"description":"开还是关"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"device_bluetooth_ctrl",
    "description":"开关蓝牙，或去配对耳机。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off","connect"],"description":"开、关，或去配对"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"device_rotation",
    "description":"系统的自动旋转开关（不是锁死方向）。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off","query"],"description":"打开 / 关闭 / 查询"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"device_screen_timeout",
    "description":"自动息屏时间，seconds 15~1800。",
    "parameters":{"type":"object","properties":{
      "seconds":{"type":"number","description":"多少秒后息屏，例如 300 表示 5 分钟"},
      "action":{"type":"string","enum":["query"],"description":"只查当前值"}
    }}}},
  {"type":"function","function":{
    "name":"device_auto_brightness",
    "description":"自动亮度开关。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off","query"],"description":"打开 / 关闭 / 查询"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"phone_call",
    "description":"打电话。姓名查通讯录；重名要给候选问用户，绝不能自己挑。没权限照实说。",
    "parameters":{"type":"object","properties":{
      "to":{"type":"string","description":"联系人的名字，或要拨的号码"}
    },"required":["to"]}}},
  {"type":"function","function":{
    "name":"phone_navigate",
    "description":"地图导航去某地，mode 默认 drive。",
    "parameters":{"type":"object","properties":{
      "to":{"type":"string","description":"目的地，地名或地址，按用户原话传"},
      "mode":{"type":"string","enum":["drive","walk","bike","transit"],"description":"出行方式，默认 drive"}
    },"required":["to"]}}},
  {"type":"function","function":{
    "name":"audio_volume_ctrl",
    "description":"音量/静音。action=up/down/mute/unmute/current，percent 0-100，stream 默认 music。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["up","down","mute","unmute","current"],"description":"按档调或静音"},
      "percent":{"type":"number","description":"目标音量 0-100"},
      "stream":{"type":"string","enum":["music","ring","alarm"],"description":"music 媒体（默认）、ring 铃声、alarm 闹钟音量"}
    }}}},
  {"type":"function","function":{
    "name":"audio_music_ctrl",
    "description":"放歌/暂停/切歌。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["play","pause","next","previous"],"description":"默认 play"}
    }}}},
  {"type":"function","function":{
    "name":"audio_tts_stop",
    "description":"立刻停止朗读。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"audio_tts_speak",
    "description":"念一段文字；「再说一遍」用 repeat=true，不要填 text。",
    "parameters":{"type":"object","properties":{
      "text":{"type":"string","description":"要朗读的内容；只说「再说一遍」时留空"},
      "repeat":{"type":"boolean","description":"true 表示重念上一条回答"}
    }}}},
  {"type":"function","function":{
    "name":"context_clear",
    "description":"清空当前对话上下文（不删会话记录）。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"context_retry",
    "description":"重跑上一条指令；没有就如实说。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"tool_calc",
    "description":"算四则运算，必须调这个，不要心算。",
    "parameters":{"type":"object","properties":{
      "expression":{"type":"string","description":"算式，例如 12*8 或 (3+5)/2"}
    },"required":["expression"]}}},
  {"type":"function","function":{
    "name":"tool_time",
    "description":"查当前时间/日期/星期，不要自己编。",
    "parameters":{"type":"object","properties":{
      "kind":{"type":"string","enum":["time","date","weekday","datetime"],"description":"默认 time"}
    }}}},
  {"type":"function","function":{
    "name":"tool_translate",
    "description":"翻译单词或句子。",
    "parameters":{"type":"object","properties":{
      "text":{"type":"string","description":"要翻译的内容"},
      "to":{"type":"string","description":"目标语言，例如「英文」「中文」，不填就中英互译"}
    },"required":["text"]}}},
  {"type":"function","function":{
    "name":"tool_weather",
    "description":"查实时天气。",
    "parameters":{"type":"object","properties":{
      "city":{"type":"string","description":"城市名，例如「杭州」"}
    }}}},
  {"type":"function","function":{
    "name":"tool_unit_convert",
    "description":"单位换算（长度/重量/温度/面积/体积/存储/时间/速度），不要心算。",
    "parameters":{"type":"object","properties":{
      "value":{"type":"number","description":"数值"},
      "from":{"type":"string","description":"原单位，例如 公里 / 英里 / 斤 / 摄氏度"},
      "to":{"type":"string","description":"目标单位，例如 米 / 公里 / 千克 / 华氏度"}
    },"required":["value","from","to"]}}},
  {"type":"function","function":{
    "name":"tool_days_until",
    "description":"距离某天还有几天，date=yyyy-MM-dd。",
    "parameters":{"type":"object","properties":{
      "date":{"type":"string","description":"目标日期，格式 yyyy-MM-dd"}
    },"required":["date"]}}},
  {"type":"function","function":{
    "name":"tool_random",
    "description":"掷骰子/抛硬币/随机数，不要自己编。",
    "parameters":{"type":"object","properties":{
      "kind":{"type":"string","enum":["dice","coin","number"],"description":"默认 dice"},
      "times":{"type":"number","description":"掷几个骰子，默认 1"},
      "sides":{"type":"number","description":"骰子面数，默认 6"},
      "min":{"type":"number","description":"随机数下限"},
      "max":{"type":"number","description":"随机数上限"}
    }}}},
  {"type":"function","function":{
    "name":"study_word_query",
    "description":"查单词的意思、词性、例句。",
    "parameters":{"type":"object","properties":{
      "word":{"type":"string","description":"要查的词"}
    },"required":["word"]}}},
  {"type":"function","function":{
    "name":"study_word_review",
    "description":"抽查单词，给例句让用户回忆意思。",
    "parameters":{"type":"object","properties":{
      "word":{"type":"string","description":"指定要复习的词，不填就随机挑一个"}
    }}}},
  {"type":"function","function":{
    "name":"gen_short_sentence",
    "description":"生成一句能直接发出去的话，只输出成品；要发给谁时拿到成品再调 msg_send_text。",
    "parameters":{"type":"object","properties":{
      "scene":{"type":"string","description":"要说什么事，例如「今天晚点到家」"},
      "tone":{"type":"string","description":"语气，例如「随便」「客气」「正式」，默认自然"},
      "to":{"type":"string","description":"发给谁，能填就填"}
    },"required":["scene"]}}},
  {"type":"function","function":{
    "name":"msg_send_text",
    "description":"把消息填进微信/QQ 里某人的聊天框，发送键留给用户点。回话只能说「已填好」或「已复制到剪贴板」，绝不能说已发送。找不到人就说失败，别换人。",
    "parameters":{"type":"object","properties":{
      "platform":{"type":"string","enum":["wechat","qq"],"description":"用户提了 QQ/企鹅 就必须填 qq，提了微信才填 wechat；完全没提就别填，系统会沿用上次用过的应用"},
      "to":{"type":"string","description":"联系人的名字，要和通讯录里一致"},
      "content":{"type":"string","description":"要发出去的原文，原样照抄用户的话。哪怕是「你吃饭了吗」这种问句也照抄，不要回答它；不要带「说」「问」「告诉他」这类引导词，也不要加引号"}
    },"required":["to","content"]}}},
  {"type":"function","function":{
    "name":"msg_query_can_send",
    "description":"诊断发消息能力，把原因原样转述给用户。",
    "parameters":{"type":"object","properties":{
      "platform":{"type":"string","enum":["wechat","qq"],"description":"用户说 QQ/企鹅 就填 qq，否则 wechat"}
    }}}},
  {"type":"function","function":{
    "name":"system_read_screen",
    "description":"读当前屏幕上的文字并告诉用户（需要读屏在线）。用户问「屏幕上写了什么」「读一下这个页面」，或先打开某个应用再看页面内容时调用。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"system_screenshot",
    "description":"截屏存相册（需要读屏在线）；失败照实说。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"system_clipboard",
    "description":"剪贴板读写；复制上一条回答用 source=last_answer。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["write","read"],"description":"复制还是读取"},
      "text":{"type":"string","description":"要复制的文字"},
      "source":{"type":"string","enum":["last_answer"],"description":"要复制上一条回答时填这个，不用再填 text"}
    }}}},
  {"type":"function","function":{
    "name":"system_dnd",
    "description":"免打扰开关（不是静音）。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["on","off","query"],"description":"打开 / 关闭 / 查询"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"system_camera",
    "description":"打开相机拍照，快门要用户按，别声称拍好了。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"system_lock_screen",
    "description":"锁屏（需要读屏在线）。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"system_global_action",
    "description":"系统动作：home/recents/notifications/quick_settings/power_menu（没有返回）。",
    "parameters":{"type":"object","properties":{
      "action":{"type":"string","enum":["home","recents","notifications","quick_settings","power_menu"],"description":"要执行的动作"}
    },"required":["action"]}}},
  {"type":"function","function":{
    "name":"system_storage",
    "description":"看存储剩余。",
    "parameters":{"type":"object","properties":{}}}},
  {"type":"function","function":{
    "name":"system_device_info",
    "description":"设备信息：型号/系统/内存/开机时长。",
    "parameters":{"type":"object","properties":{
      "kind":{"type":"string","enum":["model","os","memory","uptime"],"description":"不给就全说"}
    }}}},
  {"type":"function","function":{
    "name":"system_vibrate",
    "description":"震动一下。",
    "parameters":{"type":"object","properties":{
      "ms":{"type":"number","description":"时长毫秒，默认 600"}
    }}}},
  {"type":"function","function":{
    "name":"msg_query_history",
    "description":"查本应用最近的对话（读不到微信/QQ 记录）。",
    "parameters":{"type":"object","properties":{
      "count":{"type":"number","description":"要几条，默认 5"}
    }}}},
  {"type":"function","function":{
    "name":"routine_run",
    "description":"执行场景（睡觉/起床/出门/专注/回家/找手机）。不要拆成单项工具。destination 只给「出门」用。",
    "parameters":{"type":"object","properties":{
      "name":{"type":"string","enum":["睡觉","起床","出门","专注","回家","找手机"],"description":"场景名"},
      "destination":{"type":"string","description":"出门模式导航到哪儿，默认「公司」"}
    },"required":["name"]}}},
  {"type":"function","function":{
    "name":"routine_list",
    "description":"列出可用场景。",
    "parameters":{"type":"object","properties":{}}}}
]
""".trimIndent()
    }
}

/**
 * 极简 JSON 参数读取。
 *
 * 模型返回的 `arguments` 是一个 JSON 字符串，字段很少，用 [JsonLite] 直接取，不引序列化库。
 * 取不到就返回 null，由调用方决定怎么兜。
 */
object JsonArgs {

    fun str(raw: String?, key: String): String? {
        val root = parse(raw) ?: return null
        return JsonLite.str(JsonLite.get(root, key))
    }

    fun num(raw: String?, key: String): Double? {
        val root = parse(raw) ?: return null
        return JsonLite.num(JsonLite.get(root, key))
    }

    /**
     * 把模型给的参数摊平成 `键 → 字符串`。
     *
     * 数值和布尔要按原样写成字符串，否则 `percent: 50` 会变成 `"50.0"`，
     * 总线里 `toIntOrNull()` 拿到的就是 50（能转），但 `on: true` 会变成 `"true"`——
     * 这正是 [BusArgs.bool] 认的写法。
     */
    fun flatMap(raw: String?): Map<String, String> {
        val root = parse(raw) ?: return emptyMap()
        val table = JsonLite.obj(root)
        if (table.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, String>(table.size)
        for ((key, value) in table) {
            if (key == null) continue
            val text = when (value) {
                null -> continue
                is String -> value
                is Double -> if (value == value.toLong().toDouble()) {
                    value.toLong().toString()
                } else {
                    value.toString()
                }
                is Map<*, *> -> null // 我们不用嵌套参数，丢掉比传个乱字符串好
                is List<*> -> null
                else -> value.toString()
            } ?: continue
            if (text.isNotBlank()) result[key] = text
        }
        return result
    }

    private fun parse(raw: String?): Any? {
        if (raw.isNullOrBlank()) return null
        return runCatching { JsonLite.parseOrNull(raw) }.getOrNull()
    }
}
