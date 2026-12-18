package com.example.voiceassistant.provider

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import com.example.voiceassistant.bus.BusArgs
import com.example.voiceassistant.bus.BusReply
import com.example.voiceassistant.bus.Supply
import com.example.voiceassistant.service.ScreenCapture
import com.example.voiceassistant.im.ImAccessibilityService
import com.example.voiceassistant.im.ScreenReader
import com.example.voiceassistant.service.UiLaunch

/**
 * 系统能力域：`system/…`
 *
 * 四件「一句话就能办」的事：截屏、剪贴板、勿扰、拍照。
 *
 * ## 放进单独一域的理由
 * 它们都要么依赖一个**系统级授权**（截屏要读屏、勿扰要「勿扰权限」），
 * 要么**只能半自动**（拍照只能开相机，快门得人来按）。
 * 跟 `device/` 那些「调一下就生效」的开关不是一类东西，
 * 混在一起会让「哪里会失败」变得不可预测。
 *
 * ## 一条贯穿全文件的规矩
 * 做不到就说做不到，并且说清**卡在哪一步**。
 * 截屏没连读屏、勿扰没授权、相机被拦——三种原因不能都糊成一句「失败了」。
 */
class SystemSupply(
    context: Context,
    /**
     * 上一条回答的原文。
     *
     * 「复制刚才那段」是语音里最省事的说法。文本不在服务手里——它属于对话，
     * 交给界面注入；没有可复制的就如实说没有。
     */
    private val lastAnswer: () -> String? = { null }
) {

    private val app: Context = context.applicationContext

    private val clipboard: ClipboardManager?
        get() = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    val all: List<Supply> = listOf(
        readScreen(), screenshot(), clipboardSupply(), dnd(), camera(),
        lockScreen(), globalAction(), storage(), deviceInfo(), vibrate()
    )

    // ------------------------------------------------------------------ 读屏

    /**
     * 读当前屏幕上的文字。
     *
     * 走读屏服务拿前台窗口的节点文字（[ScreenReader]），不截图、不联网。
     * 组合用法是「打开 XX，读一下屏幕上写了什么」：模型先调打开应用，
     * 这时我们已经在后台，读到的就是那个应用的页面。
     * 没连读屏服务时回执带 `need_permission=accessibility`，界面会弹说明再跳设置页。
     */
    private fun readScreen(): Supply = object : Supply {
        override val name = "system/read_screen"
        override val summary = "读当前屏幕上的文字并念出来。需要读屏能力在线；读不到会如实说。"

        override fun invoke(args: BusArgs): BusReply {
            val service = ImAccessibilityService.instance
                ?: return BusReply.fail(
                    "读屏要用读屏能力，现在还没连上，读不了。",
                    "need_permission" to "accessibility"
                )

            val result = ScreenReader.read(service, app)
            if (result == null || result.speech.isBlank()) {
                return BusReply.fail("这个页面上没读到文字，可能是图片或视频。")
            }
            return BusReply.ok(
                result.speech,
                "text" to result.text,
                "package" to (result.packageName ?: "")
            )
        }
    }

    // ------------------------------------------------------------------ 截屏

    private fun screenshot(): Supply = object : Supply {
        override val name = "system/screenshot"
        override val summary = "截一张当前屏幕，存进相册。不需要任何额外授权。"

        override fun invoke(args: BusArgs): BusReply = when (val result = ScreenCapture.capture(app)) {
            is ScreenCapture.Result.Saved ->
                // 只报「在哪个相册」，不念那串带时间戳的文件名——念出来既长又没法听
                BusReply.ok("截好了，在相册的 HardlySeek 相册里。", "file" to result.path)

            ScreenCapture.Result.NoService -> BusReply.fail(
                "截屏用的是读屏能力，现在没连上，所以截不了。"
            )

            ScreenCapture.Result.Unsupported ->
                BusReply.fail("这台手机的系统版本太老，不支持直接截屏。")

            is ScreenCapture.Result.Failed -> BusReply.fail("没截成：${result.reason}。")
        }
    }

    // ------------------------------------------------------------------ 剪贴板

    private fun clipboardSupply(): Supply = object : Supply {
        override val name = "system/clipboard"
        override val summary =
            "剪贴板。参数 action=write 时把 text 复制进去；action=read 时读出当前剪贴板里的文字。"

        override fun invoke(args: BusArgs): BusReply {
            val manager = clipboard ?: return BusReply.fail("这台设备用不了剪贴板。")

            return when (args.str("action")) {
                "read", "get", "读", "读一下" -> read(manager)
                else -> {
                    // source=last_answer：要的是上一条回答，不是用户念出来的字
                    val text = if (args.str("source") == "last_answer") lastAnswer() else args.str("text")
                    write(manager, text)
                }
            }
        }

        private fun write(manager: ClipboardManager, text: String?): BusReply {
            val body = text?.trim().orEmpty()
            if (body.isEmpty()) return BusReply.fail("要复制什么？上一条我还没说过话。")
            if (body.length > MAX_CLIP) return BusReply.fail("太长了，剪贴板装不下。")

            val ok = runCatching {
                manager.setPrimaryClip(ClipData.newPlainText("HardlySeek", body))
            }.isSuccess
            if (!ok) return BusReply.fail("剪贴板写不进去，系统可能拦了。")

            return BusReply.ok("复制好了，去别处长按粘贴就行。", "text" to body)
        }

        /**
         * 读剪贴板。
         *
         * Android 10 起只有**当前有焦点的应用**能读，所以界面在后台时拿到的可能是空。
         * 这时不说「剪贴板是空的」（那是错话），而是把两种情况一起说清。
         */
        private fun read(manager: ClipboardManager): BusReply {
            val clip = runCatching { manager.primaryClip }.getOrNull()
                ?: return BusReply.fail(
                    "读不到剪贴板——可能在后台被系统挡住了，回到应用里再问一次试试。"
                )
            if (clip.itemCount == 0) return BusReply.fail("剪贴板里现在是空的。")

            val text = runCatching { clip.getItemAt(0)?.coerceToText(app)?.toString() }
                .getOrNull()?.trim().orEmpty()
            if (text.isEmpty()) return BusReply.fail("剪贴板里没有文字。")

            val short = if (text.length > MAX_READ) text.take(MAX_READ) + "……" else text
            return BusReply.ok("剪贴板里是：$short", "text" to text)
        }
    }

    // ------------------------------------------------------------------ 勿扰

    private fun dnd(): Supply = object : Supply {
        override val name = "system/dnd"
        override val summary =
            "免打扰（勿扰模式）。参数 action：on 打开、off 关闭、query 查当前状态。"

        override fun invoke(args: BusArgs): BusReply {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return BusReply.fail("这台设备用不了勿扰模式。")

            when (args.str("action")) {
                "query", "status", "查", "查一下" -> return describe(manager)
                "on", "开", "打开" -> return switchTo(manager, true)
                "off", "关", "关闭" -> return switchTo(manager, false)
                else -> return BusReply.fail("勿扰要打开还是关掉？")
            }
        }

        /**
         * 开 / 关勿扰。
         *
         * 改这个要「勿扰权限」（用户手动授予的特殊权限），
         * 没给就去授权页，并且**明说没开成**——绝不回一句「已开启」。
         */
        private fun switchTo(manager: NotificationManager, on: Boolean): BusReply {
            if (!manager.isNotificationPolicyAccessGranted) {
                /*
                 * 不在这里自己跳页：把「缺哪个权限」交回去，界面统一弹一次说明，
                 * 用户点了「去开启」才跳。这样「拒绝过」的情况下，他下次再要这个功能，
                 * 还是会再被问一次——而不是得到一个看不懂的失败。
                 */
                return BusReply.fail(
                    "改勿扰需要「勿扰权限」，现在还没给。",
                    "need_permission" to "dnd"
                )
            }

            val target = if (on) {
                NotificationManager.INTERRUPTION_FILTER_NONE
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }

            val ok = runCatching { manager.setInterruptionFilter(target) }.isSuccess
            if (!ok) return BusReply.fail("系统没让改勿扰，可能被别的设置锁住了。")

            // 写完读回：这个接口同样不返回结果，只能自己看
            return if (manager.currentInterruptionFilter == target) {
                BusReply.ok(if (on) "勿扰打开了，通知都不会响。" else "勿扰关了，通知正常提醒。")
            } else {
                BusReply.fail("试着改了，但系统没切过去，你到控制中心看一眼现在的状态。")
            }
        }

        private fun describe(manager: NotificationManager): BusReply {
            if (!manager.isNotificationPolicyAccessGranted) {
                return BusReply.fail(
                    "还查不了：改勿扰需要「勿扰权限」，现在没给。",
                    "need_permission" to "dnd"
                )
            }
            val label = when (manager.currentInterruptionFilter) {
                NotificationManager.INTERRUPTION_FILTER_NONE -> "勿扰开着，所有通知都不响"
                NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "只允许优先联系人打扰"
                NotificationManager.INTERRUPTION_FILTER_ALARMS -> "只允许闹钟"
                else -> "勿扰没开，通知正常提醒"
            }
            return BusReply.ok("现在$label。")
        }
    }

    // ------------------------------------------------------------------ 拍照

    private fun camera(): Supply = object : Supply {
        override val name = "system/camera"
        override val summary = "打开相机拍照。快门要人按，应用不代替你拍。"

        override fun invoke(args: BusArgs): BusReply {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            // Android 11+ 不声明 queries 就查不到相机应用，会误报「没装相机」
            if (intent.resolveActivity(app.packageManager) == null) {
                return BusReply.fail("没找到相机应用，可能真没装。")
            }

            return if (UiLaunch.open(app, intent)) {
                BusReply.ok("相机开好了，对准按一下快门。")
            } else {
                BusReply.fail("相机没打开，系统拦了这次跳转，你从桌面点一下吧。")
            }
        }
    }

    // ------------------------------------------------------------------ 锁屏

    /**
     * 锁屏。
     *
     * 走无障碍的 `GLOBAL_ACTION_LOCK_SCREEN`（API 28+）：这是普通应用**唯一**能锁屏的
     * 合规途径，不需要设备管理员、不需要 root。代价是要读屏能力在线。
     *
     * 锁完用 `KeyguardManager.isKeyguardLocked` 复核——`performGlobalAction` 返回 true
     * 只代表「动作发出去了」，不代表屏幕真的锁上了。
     */
    private fun lockScreen(): Supply = object : Supply {
        override val name = "system/lock_screen"
        override val summary = "立刻锁屏。需要读屏能力在线。"

        override fun invoke(args: BusArgs): BusReply {
            val service = ImAccessibilityService.instance
                ?: return BusReply.fail("锁屏要用读屏能力，现在没连上，锁不了。")

            val sent = runCatching {
                service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            }.getOrDefault(false)
            if (!sent) return BusReply.fail("系统没接受锁屏动作。")

            // 给它一点时间真的锁上
            val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            repeat(6) {
                if (keyguard?.isKeyguardLocked == true) return BusReply.ok("锁上了。")
                Thread.sleep(150)
            }
            return BusReply.fail("动作发出去了，但屏幕好像没锁上，你按一下电源键试试。")
        }
    }

    // ------------------------------------------------------------------ 全局动作

    /**
     * 系统级导航动作：回桌面、返回、最近任务、下拉通知栏、快捷设置、电源菜单。
     *
     * 「工序」里很好用：比如「看完这个回到桌面」= 一次 HOME。
     * 但注意「返回」是**发给当前前台应用**的，我们自己不在前台时才有效。
     */
    private fun globalAction(): Supply = object : Supply {
        override val name = "system/global_action"
        override val summary =
            "系统级动作。参数 action：home（回桌面）/ back（返回）/ recents（最近任务）/" +
                "notifications（下拉通知栏）/ quick_settings（快捷设置）/ power_menu（关机菜单）。" +
                "需要读屏能力在线。"

        override fun invoke(args: BusArgs): BusReply {
            val service = ImAccessibilityService.instance
                ?: return BusReply.fail("这个动作要用读屏能力，现在没连上。")

            val (code, label) = when (args.str("action")) {
                "home", "桌面", "回桌面" -> GLOBAL_HOME to "回桌面"
                "back", "返回" -> GLOBAL_BACK to "返回"
                "recents", "最近任务", "多任务" -> GLOBAL_RECENTS to "最近任务"
                "notifications", "通知栏", "下拉通知" -> GLOBAL_NOTIFICATIONS to "通知栏"
                "quick_settings", "快捷设置", "控制中心" -> GLOBAL_QUICK to "快捷设置"
                "power_menu", "关机菜单", "关机" -> GLOBAL_POWER to "电源菜单"
                else -> return BusReply.fail("要执行哪个动作？回桌面、返回、最近任务，还是通知栏？")
            }

            val sent = runCatching { service.performGlobalAction(code) }.getOrDefault(false)
            if (!sent) return BusReply.fail("系统没接受「$label」这个动作。")

            return BusReply.ok("已经$label。")
        }
    }

    private val GLOBAL_HOME = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
    private val GLOBAL_BACK = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
    private val GLOBAL_RECENTS = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
    private val GLOBAL_NOTIFICATIONS = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
    private val GLOBAL_QUICK = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
    private val GLOBAL_POWER = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG

    // ------------------------------------------------------------------ 存储

    private fun storage(): Supply = object : Supply {
        override val name = "system/storage"
        override val summary = "看手机存储还剩多少。"

        override fun invoke(args: BusArgs): BusReply {
            val info = runCatching {
                val stat = android.os.StatFs(android.os.Environment.getDataDirectory().absolutePath)
                Triple(stat.availableBytes, stat.totalBytes, stat.blockSizeLong)
            }.getOrNull() ?: return BusReply.fail("读不到存储信息。")

            val (free, total, block) = info
            if (block <= 0 || total <= 0) return BusReply.fail("读不到存储信息。")

            val freeGb = free.toDouble() / GB
            val totalGb = total.toDouble() / GB
            val percent = (free * 100.0 / total).toInt()

            val tail = when {
                percent < 10 -> "空间不多了，该清一清了。"
                percent < 20 -> "还有点紧，注意别塞满。"
                else -> ""
            }
            return BusReply.ok(
                "还剩 ${oneDecimal(freeGb)} GB，总共 ${oneDecimal(totalGb)} GB，大约 $percent%。$tail",
                "free_gb" to oneDecimal(freeGb)
            )
        }
    }

    // ------------------------------------------------------------------ 设备信息

    /**
     * 设备信息。
     *
     * 这些是排障时最常被问的（「我用的是什么系统」「内存还剩多少」），
     * 以前只能让用户自己去设置里翻。全部只读，不需要任何权限。
     */
    private fun deviceInfo(): Supply = object : Supply {
        override val name = "system/device_info"
        override val summary =
            "看设备信息：型号、系统版本、运行内存、开机多久。参数 kind 可选 model / os / memory / uptime，默认全说。"

        override fun invoke(args: BusArgs): BusReply {
            val model = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
            val os = "Android ${android.os.Build.VERSION.RELEASE}（SDK ${android.os.Build.VERSION.SDK_INT}）"
            val memory = runCatching {
                val am = app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val mi = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                "${oneDecimal(mi.availMem.toDouble() / GB)} GB 可用 / " +
                    "${oneDecimal(mi.totalMem.toDouble() / GB)} GB 总共"
            }.getOrNull()
            val uptime = runCatching {
                val minutes = android.os.SystemClock.elapsedRealtime() / 60_000
                when {
                    minutes < 60 -> "$minutes 分钟"
                    minutes < 60 * 24 -> "${minutes / 60} 小时"
                    else -> "${minutes / (60 * 24)} 天"
                }
            }.getOrNull()

            val text = when (args.str("kind")) {
                "model" -> "这台手机是 $model。"
                "os" -> "系统是 $os。"
                "memory" -> memory ?: return BusReply.fail("读不到内存信息。")
                "uptime" -> uptime?.let { "已经开机 $it。" } ?: return BusReply.fail("读不到开机时间。")
                else -> buildString {
                    append("这台是 $model，$os")
                    memory?.let { append("，内存 $it") }
                    uptime?.let { append("，已开机 $it") }
                    append("。")
                }
            }
            return BusReply.ok(text)
        }
    }

    // ------------------------------------------------------------------ 震动

    /**
     * 震动一下。
     *
     * 主要用途是「确认」：在不方便看屏幕、又不想出声的场合，
     * 震一下比念一句更合适（比如开会时让它记个待办）。
     */
    private fun vibrate(): Supply = object : Supply {
        override val name = "system/vibrate"
        override val summary = "震动一下。参数 ms 是时长（默认 600 毫秒）。"

        override fun invoke(args: BusArgs): BusReply {
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val manager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                    as? android.os.VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            } ?: return BusReply.fail("这台设备没有震动马达。")

            if (!vibrator.hasVibrator()) return BusReply.fail("这台设备没有震动马达。")

            val ms = (args.int("ms") ?: 600).coerceIn(50, 3000).toLong()
            val ok = runCatching {
                vibrator.vibrate(
                    android.os.VibrationEffect.createOneShot(
                        ms,
                        android.os.VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }.isSuccess
            return if (ok) BusReply.ok("震了一下。") else BusReply.fail("震动没生效。")
        }
    }

    /** 1 GB 对应的字节数，存储和内存都用它 */
    private val GB = 1024.0 * 1024 * 1024

    private fun oneDecimal(value: Double): String =
        String.format(java.util.Locale.US, "%.1f", value)

    private companion object {
        /** 剪贴板别塞超大文本：超过这个量，粘贴进聊天框常常会卡 */
        const val MAX_CLIP = 20_000

        /** 「剪贴板里是：…」念出来的上限；完整内容在 data["text"] 里 */
        const val MAX_READ = 120
    }
}
