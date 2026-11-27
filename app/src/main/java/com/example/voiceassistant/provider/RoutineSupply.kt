package com.example.voiceassistant.provider

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.BusReply
import com.example.voiceassistant.bus.Supply
import java.time.LocalDateTime

/**
 * 场景编排：`routine/…`
 *
 * ## 一句话把好几件事一次做完
 * 「睡觉模式」要开勿扰、把亮度压到最低、停掉音乐、设好明早的闹钟——
 * 四件事，四步操作。逐个说四遍是语音交互里最难受的体验，
 * 而让人去设一个"快捷指令"又太重。所以做成内置场景：一句话，一串工序。
 *
 * ## 为什么不用大模型去拆
 * 模型也会拆（它能连续调工具），但代价是：联网、几秒钟、可能拆错顺序。
 * 而这几个场景的顺序是**固定的业务常识**——先开勿扰再念总结，
 * 先调音量再震动。这种"有确定答案的编排"放在本地，快且每次都一样。
 *
 * ## 失败怎么办
 * 一步没成不影响后面几步继续做，但**必须在回话里点出来是哪一步没成**。
 * 最糟的做法是「睡觉模式好了」——用户放心躺下，闹钟其实没设上。
 *
 * ## 为什么用注入的 call 而不是持有 ServiceBus
 * 它要调别的服务，而总线又要把自己注册进来，直接持有会绕成一圈。
 * 传一个「按名字调用」的函数，依赖关系是单向的，单测里也能塞假实现。
 */
class RoutineSupply(
    /** 按服务名调用总线上的其它服务 */
    private val call: (String, BusArgs) -> BusReply,
    private val now: () -> LocalDateTime = { LocalDateTime.now() }
) {

    /**
     * 一步工序。
     *
     * [okText] 是**成功时**拼进总结的短句——不能直接用服务的回话，
     * 那些句子各自都完整（「勿扰打开了，通知都不会响。」），四句连起来没法听。
     */
    private data class Step(
        val service: String,
        val args: BusArgs,
        val okText: String,
        /** 失败时怎么称呼这一步，用来告诉用户"是哪一步没成" */
        val label: String
    )

    private data class Routine(
        val name: String,
        /** 用户可能怎么说；判断在 [com.example.voiceassistant.nlu.LocalNlu] 里做 */
        val aliases: List<String>,
        val description: String,
        val steps: (BusArgs) -> List<Step>
    )

    val all: List<Supply> = listOf(run(), list())

    // ------------------------------------------------------------------ 执行

    private fun run(): Supply = object : Supply {
        override val name = "routine/run"
        override val summary =
            "执行一个场景，一次做完一串操作。参数 name 取：睡觉 / 起床 / 出门 / 专注 / 回家 / 找手机 / 会议。" +
                "destination 可选，给出门模式导航到哪儿（默认「公司」）。"

        override fun invoke(args: BusArgs): BusReply {
            val key = args.str("name")?.trim()
                ?: return BusReply.fail("要做哪个场景？睡觉、起床、出门、专注、回家、找手机、会议。")

            val routine = routines(args).firstOrNull { it.name == key || it.aliases.contains(key) }
                ?: return BusReply.fail("没有「$key」这个场景。现在有：${routines(args).joinToString("、") { it.name }}。")

            val done = mutableListOf<String>()
            val failed = mutableListOf<String>()

            routine.steps(args).forEach { step ->
                val reply = runCatching { call(step.service, step.args) }
                    .getOrElse { BusReply.fail("调用出错：${it.javaClass.simpleName}") }
                if (reply.ok) {
                    done.add(step.okText)
                } else {
                    failed.add("${step.label}没成（${reply.speech}）")
                }
            }

            val speech = buildString {
                append(routine.name).append("模式：")
                append(if (done.isEmpty()) "什么都没做成" else done.joinToString("，"))
                append("。")
                if (failed.isNotEmpty()) {
                    append("不过，")
                    append(failed.joinToString("；"))
                    append("。")
                }
            }
            return BusReply(
                ok = failed.isEmpty(),
                speech = speech,
                data = mapOf("failed" to failed.size.toString())
            )
        }
    }

    private fun list(): Supply = object : Supply {
        override val name = "routine/list"
        override val summary = "看有哪些场景可以用。"

        override fun invoke(args: BusArgs): BusReply {
            val text = routines(args).joinToString("；") { "${it.name}（${it.description}）" }
            return BusReply.ok("现在有这些场景：$text。")
        }
    }

    // ------------------------------------------------------------------ 场景定义

    private fun routines(args: BusArgs): List<Routine> = listOf(
        Routine(
            name = "睡觉",
            aliases = listOf("睡觉", "晚安", "我要睡了", "睡了"),
            description = "开勿扰、调暗、停音乐、设明早七点闹钟",
            steps = { _ ->
                listOf(
                    Step("system/dnd", BusArgs.of("action" to "on"), "勿扰打开了", "勿扰"),
                    Step("device/brightness", BusArgs.of("percent" to "1"), "亮度调到最低", "亮度"),
                    Step("audio/music_ctrl", BusArgs.of("action" to "pause"), "音乐停了", "音乐"),
                    Step(
                        "schedule/add_alarm",
                        BusArgs.of("at" to tomorrowAt(7, 0), "content" to "起床", "repeat" to "daily"),
                        "明早七点的闹钟设好了",
                        "闹钟"
                    )
                )
            }
        ),
        Routine(
            name = "起床",
            aliases = listOf("起床", "早上好", "我醒了"),
            description = "关勿扰、把亮度提上来、报时间",
            steps = { _ ->
                listOf(
                    Step("system/dnd", BusArgs.of("action" to "off"), "勿扰关了", "勿扰"),
                    Step("device/brightness", BusArgs.of("percent" to "70"), "亮度调到 70%", "亮度"),
                    Step("tool/time", BusArgs.of("kind" to "datetime"), "时间也报给你了", "时间")
                )
            }
        ),
        Routine(
            name = "出门",
            aliases = listOf("出门", "上班", "我走了", "去公司"),
            description = "提亮、导航到目的地、放歌",
            steps = { a ->
                val destination = a.str("destination")?.takeIf { it.isNotBlank() } ?: "公司"
                listOf(
                    Step("device/brightness", BusArgs.of("percent" to "80"), "亮度调到 80%", "亮度"),
                    Step(
                        "phone/navigate",
                        BusArgs.of("destination" to destination),
                        "导航到$destination 打开了",
                        "导航"
                    ),
                    Step("audio/music_ctrl", BusArgs.of("action" to "play"), "音乐开始放了", "音乐")
                )
            }
        ),
        Routine(
            name = "专注",
            aliases = listOf("专注", "番茄钟", "番茄"),
            description = "开勿扰、设 25 分钟提醒",
            steps = { _ ->
                listOf(
                    Step("system/dnd", BusArgs.of("action" to "on"), "勿扰打开了", "勿扰"),
                    Step(
                        "schedule/add_alarm",
                        BusArgs.of("minutes" to "25", "content" to "专注时间到"),
                        "25 分钟后叫你",
                        "计时"
                    )
                )
            }
        ),
        Routine(
            name = "回家",
            aliases = listOf("回家", "到家了"),
            description = "关勿扰、放歌、亮度一半",
            steps = { _ ->
                listOf(
                    Step("system/dnd", BusArgs.of("action" to "off"), "勿扰关了", "勿扰"),
                    Step("device/brightness", BusArgs.of("percent" to "50"), "亮度调到一半", "亮度"),
                    Step("audio/music_ctrl", BusArgs.of("action" to "play"), "音乐开始放了", "音乐")
                )
            }
        ),
        Routine(
            name = "找手机",
            aliases = listOf("找手机", "手机在哪", "我的手机在哪", "手机放哪了"),
            description = "音量拉满、震动、喊一声",
            steps = { _ ->
                listOf(
                    Step(
                        "audio/volume_ctrl",
                        BusArgs.of("percent" to "100", "stream" to "music"),
                        "媒体音量拉满了",
                        "音量"
                    ),
                    Step("system/vibrate", BusArgs.of("ms" to "1500"), "震了一下", "震动"),
                    Step("audio/tts_speak", BusArgs.of("text" to "我在这儿，我在这儿。"), "也出声了", "出声")
                )
            }
        ),
        Routine(
            name = "会议",
            aliases = listOf("会议", "开会", "开会模式"),
            description = "开勿扰、静音、调暗",
            steps = { _ ->
                listOf(
                    Step("system/dnd", BusArgs.of("action" to "on"), "勿扰打开了", "勿扰"),
                    Step(
                        "audio/volume_ctrl",
                        BusArgs.of("percent" to "0", "stream" to "ring"),
                        "铃声静了",
                        "铃声"
                    ),
                    Step("device/brightness", BusArgs.of("percent" to "30"), "亮度调到 30%", "亮度")
                )
            }
        )
    )

    /**
     * 明天某个时刻，格式化成服务要的 `yyyy-MM-dd HH:mm`。
     *
     * 用 [now] 而不是直接 System.currentTimeMillis：单测里要能钉住某一天。
     */
    private fun tomorrowAt(hour: Int, minute: Int): String {
        val date = now().toLocalDate().plusDays(1)
        return String.format(java.util.Locale.US, "%04d-%02d-%02d %02d:%02d",
            date.year, date.monthValue, date.dayOfMonth, hour, minute)
    }
}
