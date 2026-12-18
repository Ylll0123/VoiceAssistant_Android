package com.example.voiceassistant.provider

import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.BusReply
import com.example.voiceassistant.bus.Supply

/**
 * 两步工序：**打开某个应用，再把那个页面上的字读出来**。
 *
 * 「打开设置，再读一下屏幕上写了什么」用大模型拆过，模型有时只回一句
 * 「好的，我马上打开设置」而不真调工具；就算拆对，也要联网、等两轮。
 * 这两步是固定的，放在本机更稳：先调 `device/open_app`（它已经等到界面切过去），
 * 再让 `system/read_screen` 读当前前台窗口。
 *
 * ## 怎么确认读的是「那个应用」而不是我们自己
 * `system/read_screen` 会在 `data["package"]` 里回报读到的窗口包名。
 * 刚切过去的那一下可能还读到我们自己的页面（包名等于 [ownPackage]），
 * 隔 250ms 再读，最多试几次；始终读不到别的应用就如实说没切过去，
 * 不把我们自己的聊天界面当成对方页面念出来。
 */
class OpenReadSupply(
    private val ownPackage: String,
    /** 按服务名调总线（与 RoutineSupply 一样注入，避免循环依赖） */
    private val call: (String, BusArgs) -> BusReply,
    /** 等待用；单测传空实现，不真睡 */
    private val sleep: (Long) -> Unit = { Thread.sleep(it) }
) {

    val all: List<Supply> = listOf(openAndRead())

    private fun openAndRead(): Supply = object : Supply {
        override val name = "system/open_and_read"
        override val summary =
            "打开某个应用，再读出那个页面上能看到的文字。参数 name 是要打开的应用名。" +
                "用户说「打开设置再读一下屏幕上写了什么」这种两步话时用。"

        override fun invoke(args: BusArgs): BusReply {
            val name = args.str("name")?.trim().orEmpty()
            if (name.isEmpty()) return BusReply.fail("要打开哪个应用？")

            val opened = call("device/open_app", BusArgs.of("name" to name))
            if (!opened.ok) return BusReply.fail(opened.speech)

            // 等窗口切换稳定一点再读；第一次可能还停在我们自己页面
            sleep(300)
            var last: BusReply? = null
            repeat(4) { attempt ->
                val read = call("system/read_screen", BusArgs.EMPTY)
                last = read
                val pkg = read.data["package"]
                if (read.ok && !pkg.isNullOrBlank() && pkg != ownPackage) {
                    return BusReply.ok(
                        "${opened.speech}${read.speech}",
                        "text" to (read.data["text"] ?: ""),
                        "package" to pkg
                    )
                }
                // 还没切走就再等一下；在读屏失败（页面没字）时也重试，页面可能刚画出来
                if (attempt < 3) sleep(250)
            }
            return last?.takeIf { !it.ok && it.speech.isNotBlank() }
                ?: BusReply.fail("已经打开了${name}，但还没读到它的页面文字，稍等一下再来一次。")
        }
    }
}
