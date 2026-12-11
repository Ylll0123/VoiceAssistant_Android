package com.example.voiceassistant.nlu

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.ServiceBus

/**
 * 「接着上一句」：把**没带宾语的短命令**补全成一条明确指令。
 *
 * ```
 * 上一轮：打开手电筒        → 这一句：「关掉」
 *            ↓                        ↓
 * device/flashlight(on)      device/flashlight(off)
 * ```
 *
 * ## 为什么要单独一层
 * 用户说话不会重复宾语：「关掉」「再大点」「反过来」是最自然的说法。
 * 以前这类话在本地谁都不认，只能丢给大模型——先转一圈网络，模型再从历史里猜，
 * 慢不说，猜错时用户会觉得「它根本没听懂我在说什么」。
 *
 * 这里做的正是**先得出对话结论，再执行命令**：
 * 先用上一条真正执行过的动作定出唯一对象，产出一句「接着刚才那个：手电筒」，
 * 然后再去调服务。对象定不出来就返回 null，老老实实交给模型去问清楚。
 *
 * ## 为什么做得这么保守
 * 猜错的代价比不猜大得多：用户说「关闭」本意是关勿扰，结果把手电筒关了，
 * 这种错误一次就够让人不敢再用。所以：
 * - 只认**短句**（≤6 个字），长句里往往带着条件；
 * - 句子里出现任何对象名词（手电、音量、WiFi……）就不算省略句，交给正常流程；
 * - 只接**真正做成过**的调用，超过 [FRESH_MS] 就不算「刚才」；
 * - 只对**成对/可逆**的对象补全（开关、音量、亮度、播放），别的一律不猜。
 */
object FollowUp {

    /** 一次补全的结果 */
    data class Resolved(
        val service: String,
        val args: BusArgs,
        /** 「接着刚才那个：手电筒」——先说出来，再动手 */
        val note: String
    )

    /** 「刚才」的有效期：十分钟。再久用户自己都换话题了 */
    const val FRESH_MS = 10 * 60_000L

    /** 动作方向 */
    private enum class Direction { ON, OFF, UP, DOWN, MUTE, PAUSE, NEXT, TOGGLE }

    /**
     * 试一次补全。
     *
     * @param raw 用户这一句
     * @param last 上一条执行成功的调用；没有就返回 null
     */
    fun resolve(
        raw: String,
        last: ServiceBus.LastCall?,
        now: Long = System.currentTimeMillis()
    ): Resolved? {
        val call = last ?: return null
        if (now - call.at > FRESH_MS) return null

        val clean = normalize(raw)
        if (clean.isEmpty() || clean.length > 6) return null
        // 句子里已经带了对象，就不是省略句——让正常规则去处理（它们比这里更准）
        if (MENTIONS_OBJECT.any { clean.contains(it) }) return null

        val direction = direction(clean) ?: return null
        val target = target(call, direction) ?: return null
        val label = LABELS[call.service] ?: call.service
        return Resolved(target.first, target.second, "接着刚才的$label：$clean")
    }

    // ------------------------------------------------------------------ 归一

    /** 去掉标点、空格和语气词：「关掉吧。」→「关掉」 */
    private fun normalize(raw: String): String {
        var text = raw.trim().trim('。', '，', '！', '!', '？', '?', ' ', '~', '～', '、')
        text = text.replace(" ", "")
        PREFIXES.forEach { if (text.startsWith(it) && text.length > it.length) text = text.removePrefix(it) }
        SUFFIXES.forEach { if (text.endsWith(it) && text.length > it.length) text = text.removeSuffix(it) }
        return text
    }

    private val PREFIXES = listOf("帮我", "给我", "把它", "把它给", "麻烦", "再", "就", "你")
    private val SUFFIXES = listOf("一下", "一点", "一点点", "一些", "呗", "吧", "呀", "啊", "嘛", "了", "呢")

    /**
     * 出现这些词就说明用户其实说了对象，不该按「刚才那个」补全。
     *
     * 特别注意「屏幕」「音量」：它们是亮度/音量规则的关键词，
     * 在这里把它们当宾语排除掉，才不会被「屏幕关掉」这种句子抢走。
     */
    private val MENTIONS_OBJECT = listOf(
        "手电", "亮度", "屏幕", "背光", "音量", "声音", "铃声", "静音", "音乐", "歌",
        "wifi", "无线", "蓝牙", "勿扰", "免打扰", "旋转", "应用", "微信", "qq", "闹钟"
    )

    private fun direction(clean: String): Direction? {
        // 顺序有意义：「关闭」必须先于「开」判，否则会被当成打开
        if (OFF.any { clean == it || clean.startsWith(it) || clean.endsWith(it) }) return Direction.OFF
        if (MUTE.any { clean == it }) return Direction.MUTE
        if (PAUSE.any { clean == it }) return Direction.PAUSE
        if (NEXT.any { clean == it }) return Direction.NEXT
        if (TOGGLE.any { clean == it }) return Direction.TOGGLE
        if (UP.any { clean == it || clean.endsWith(it) }) return Direction.UP
        if (DOWN.any { clean == it || clean.endsWith(it) }) return Direction.DOWN
        if (ON.any { clean == it || clean.startsWith(it) }) return Direction.ON
        return null
    }

    private val OFF = listOf("关", "关闭", "关掉", "关上", "关一下", "别开", "取消", "停止", "停掉")
    private val ON = listOf("开", "打开", "开启", "启动", "继续")
    private val UP = listOf(
        "大", "大声", "大点", "大声点", "调大", "高", "调高", "亮", "亮一点", "调亮", "响", "响一点"
    )
    private val DOWN = listOf(
        "小", "小声", "小点", "小点声", "调小", "低", "调低", "暗", "暗一点", "调暗", "轻", "轻一点"
    )
    private val MUTE = listOf("静音", "别出声")
    private val PAUSE = listOf("停", "暂停", "停下", "停一下")
    private val NEXT = listOf("下一首", "换一个", "换首", "切歌")
    private val TOGGLE = listOf("反过来", "反着来", "反一下", "相反")

    // ------------------------------------------------------------------ 补全

    private fun target(call: ServiceBus.LastCall, direction: Direction): Pair<String, BusArgs>? {
        val current = call.args["action"]
        return when (call.service) {
            "device/flashlight" ->
                switch("device/flashlight", current, direction)

            "device/wifi_ctrl", "device/bluetooth_ctrl",
            "device/rotation", "device/auto_brightness" ->
                switch(call.service, current, direction)

            "system/dnd" -> switch("system/dnd", current, direction)

            // 刚打开的应用说「关掉」：回桌面，而不是把应用从后台杀掉
            "device/open_app" -> when (direction) {
                Direction.OFF, Direction.PAUSE ->
                    "system/global_action" to BusArgs.of("action" to "home")
                else -> null
            }

            "audio/volume_ctrl" -> when (direction) {
                Direction.UP -> volume("up", call)
                Direction.DOWN -> volume("down", call)
                Direction.MUTE -> volume("mute", call)
                // 「关掉」在音量上就是静音——用户不会指望把音量「关没了」以外的东西
                Direction.OFF -> volume("mute", call)
                else -> null
            }

            "device/brightness" -> when (direction) {
                Direction.UP -> "device/brightness" to BusArgs.of("action" to "up")
                Direction.DOWN -> "device/brightness" to BusArgs.of("action" to "down")
                else -> null
            }

            "audio/music_ctrl" -> when (direction) {
                Direction.OFF, Direction.PAUSE ->
                    "audio/music_ctrl" to BusArgs.of("action" to "pause")
                Direction.ON -> "audio/music_ctrl" to BusArgs.of("action" to "play")
                Direction.NEXT -> "audio/music_ctrl" to BusArgs.of("action" to "next")
                else -> null
            }

            else -> null
        }
    }

    /** 开关类：ON/OFF 直接给，TOGGLE 按上一次的动作反过来 */
    private fun switch(service: String, current: String?, direction: Direction): Pair<String, BusArgs>? {
        val action = when (direction) {
            Direction.ON -> "on"
            Direction.OFF -> "off"
            Direction.TOGGLE -> when (current) {
                "on" -> "off"
                "off" -> "on"
                else -> return null
            }
            else -> return null
        }
        return service to BusArgs.of("action" to action)
    }

    /** 音量：沿用上一次调的那一路，别把「铃声小一点」的下一次变成媒体音量 */
    private fun volume(action: String, call: ServiceBus.LastCall): Pair<String, BusArgs> {
        val stream = call.args["stream"] ?: "music"
        return "audio/volume_ctrl" to BusArgs.of("action" to action, "stream" to stream)
    }

    /** 说给用户听的对象名（「接着刚才的…」）；不认识的返回空串 */
    fun labelOf(service: String): String = LABELS[service].orEmpty()

    /** 服务名 → 人话对象名 */
    private val LABELS = mapOf(
        "device/flashlight" to "手电筒",
        "device/wifi_ctrl" to "WiFi",
        "device/bluetooth_ctrl" to "蓝牙",
        "device/rotation" to "屏幕旋转",
        "device/auto_brightness" to "自动亮度",
        "device/brightness" to "屏幕亮度",
        "device/open_app" to "刚打开的应用",
        "audio/volume_ctrl" to "音量",
        "audio/music_ctrl" to "音乐",
        "system/dnd" to "免打扰"
    )
}
