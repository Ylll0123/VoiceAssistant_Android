package com.example.voiceassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/**
 * 本地意图识别测试：**每一句话应该去哪，都在这里钉死**。
 *
 * 这是「本地优先」的闸门，判错的代价是不对称的：
 * - 该本地却交给大模型 → 多花一次请求，慢一点，但结果仍然对；
 * - 不该本地却认领了 → 用户问天气却定了个闹钟，属于硬伤。
 *
 * 所以测试里两类都写：哪些该命中、哪些**必须**放行给大模型。
 */
class LocalNluTest {

    /** 2026-11-03 10:00 周二 */
    private val now: LocalDateTime = LocalDateTime.of(2026, 11, 3, 10, 0)

    private fun hit(text: String): LocalNlu.Hit? = LocalNlu.route(text, now)

    private fun service(text: String): String? = hit(text)?.service

    private fun args(text: String, key: String): String? = hit(text)?.args?.str(key)

    /** 假装本机装了这些应用，用来测「常用表之外也能打开」 */
    private fun hitWithApps(text: String, installed: Set<String>): LocalNlu.Hit? =
        LocalNlu.route(text, now, appMatcher = { it in installed })

    // ------------------------------------------------------------ 场景编排

    @Test
    fun `场景要整句才算 不能被闹钟抢`() {
        assertEquals("routine/run", service("睡觉模式"))
        assertEquals("睡觉", args("睡觉模式", "name"))
        assertEquals("睡觉", args("我要睡了", "name"))
        assertEquals("睡觉", args("晚安", "name"))
        assertEquals("找手机", args("手机在哪", "name"))
        assertEquals("起床", args("起床模式", "name"))

        // 只有六种场景：没有会议模式，也不认「开会」
        assertNull(service("会议模式"))
        assertNull(service("开会模式"))
        assertNull(service("开会"))

        // 「八点叫我起床」是闹钟，不是起床场景
        assertEquals("schedule/add_alarm", service("八点叫我起床"))
    }

    // ------------------------------------------------------------ 系统开关

    @Test
    fun `截个屏是截图 读屏幕是读屏`() {
        assertEquals("system/screenshot", service("截个屏"))
        assertEquals("system/read_screen", service("读一下屏幕上有什么"))
        assertEquals("system/read_screen", service("屏幕上写的什么"))
        assertEquals("system/read_screen", service("帮我看看这个页面上写了什么"))
        assertEquals("system/read_screen", service("把屏幕上这些字念出来"))
        assertEquals("system/read_screen", service("读屏"))

        // 带「怎么 / 权限 / 服务」是在问方法，不是让读
        assertNull(service("怎么打开读屏权限"))
        assertNull(service("读屏服务是什么"))
        // 含「屏幕」两个字的其它指令不能被读屏抢走
        assertEquals("device/brightness", service("屏幕亮度调到50"))
        // 两步工序本机直接做：先打开应用，再读那个页面
        assertEquals("system/open_and_read", service("打开设置再读一下屏幕上有什么"))
        assertEquals("设置", args("打开设置，再读一下屏幕上写什么", "name"))
        assertEquals("system/open_and_read", service("打开计算器然后读一下屏幕上有什么"))
        assertEquals("计算器", args("打开计算器然后读一下屏幕上有什么", "name"))
        // 严格模式下带「然后」也不丢：它本身就是一件两段式的事
        val strict = LocalNlu.route("打开设置，然后读一下屏幕上写了什么", now, strict = true)
        assertEquals("system/open_and_read", strict?.service)
    }

    @Test
    fun `锁屏和多久锁屏是两件事`() {
        assertEquals("system/lock_screen", service("锁屏"))
        assertEquals("system/lock_screen", service("把屏幕锁上"))
        // 问设置去的是息屏时间
        assertEquals("device/screen_timeout", service("多久锁屏"))
        assertEquals("query", args("多久锁屏", "action"))
    }

    @Test
    fun `自动亮度不会被亮度规则抢走`() {
        assertEquals("device/auto_brightness", service("打开自动亮度"))
        assertEquals("on", args("打开自动亮度", "action"))
        assertEquals("off", args("关掉自动亮度", "action"))
        // 普通亮度仍然走 device/brightness
        assertEquals("device/brightness", service("亮度调到60"))
    }

    @Test
    fun `屏幕旋转与息屏时间`() {
        assertEquals("device/rotation", service("锁定屏幕旋转"))
        assertEquals("off", args("锁定屏幕旋转", "action"))
        assertEquals("on", args("打开自动旋转", "action"))

        assertEquals("device/screen_timeout", service("三分钟后息屏"))
        assertEquals("180", args("三分钟后息屏", "seconds"))
        assertEquals("1800", args("屏幕常亮", "seconds"))
    }

    @Test
    fun `存储与设备信息`() {
        assertEquals("system/storage", service("还有多少存储空间"))
        assertEquals("system/device_info", service("内存多大"))
        assertEquals("memory", args("内存多大", "kind"))
        assertEquals("os", args("什么系统", "kind"))
    }

    @Test
    fun `系统动作`() {
        assertEquals("system/global_action", service("回到桌面"))
        assertEquals("home", args("回到桌面", "action"))
        assertEquals("notifications", args("打开通知栏", "action"))
        assertEquals("recents", args("看看最近任务", "action"))
    }

    @Test
    fun `单位换算要单位齐全才认领`() {
        assertEquals("tool/unit_convert", service("3公里是多少米"))
        assertEquals("公里", args("3公里是多少米", "from"))
        assertEquals("米", args("3公里是多少米", "to"))

        assertEquals("tool/unit_convert", service("1斤等于多少克"))
        assertEquals("tool/unit_convert", service("100华氏度是多少摄氏度"))

        // 单位对不上族，不认领，交给模型去解释
        assertNull(service("3公里是多少公斤"))
        // 纯算式仍然走计算
        assertEquals("tool/calc", service("帮我算12乘8"))
    }

    @Test
    fun `距离某天还有几天`() {
        assertEquals("tool/days_until", service("离元旦还有几天"))
        // now 钉在 2026-11-03，元旦已过 -> 明年
        assertEquals("2027-01-01", args("离元旦还有几天", "date"))
        assertEquals("2026-12-25", args("离12月25号还有几天", "date"))
        // 没有具体日期的不认领
        assertNull(service("还有几天放假"))
    }

    @Test
    fun `随机只认明确的说法`() {
        assertEquals("tool/random", service("掷骰子"))
        assertEquals("dice", args("掷骰子", "kind"))
        assertEquals("coin", args("抛硬币", "kind"))
        assertEquals("number", args("来个1到100的随机数", "kind"))
    }

    // ------------------------------------------------------------ 系统能力

    @Test
    fun `截屏和拍照`() {
        assertEquals("system/screenshot", service("截个屏"))
        assertEquals("system/screenshot", service("截图"))
        // 问怎么截屏不是让我们截
        assertNull(service("怎么截图"))
        assertEquals("system/camera", service("拍张照"))
        // 拍照翻译是要翻译，不是拍照
        assertNull(service("拍照翻译"))
    }

    @Test
    fun `复制刚才那段是复制上一条回答`() {
        assertEquals("system/clipboard", service("复制刚才那段"))
        assertEquals("write", args("复制刚才那段", "action"))
        assertEquals("last_answer", args("复制刚才那段", "source"))

        assertEquals("sessionid-abc", args("复制 sessionid-abc", "text"))
        // 问方法不算指令
        assertNull(service("怎么复制"))
    }

    @Test
    fun `读剪贴板`() {
        assertEquals("system/clipboard", service("我刚复制的是什么"))
        assertEquals("read", args("我刚复制的是什么", "action"))
        assertEquals("read", args("剪贴板里现在是什么", "action"))
    }

    @Test
    fun `勿扰和静音是两件事`() {
        // 勿扰走系统通知拦截
        assertEquals("system/dnd", service("打开勿扰"))
        assertEquals("on", args("打开勿扰", "action"))
        assertEquals("off", args("关掉免打扰", "action"))
        assertEquals("query", args("现在是不是勿扰", "action"))

        // 静音仍然只是把音量归零
        assertEquals("audio/volume_ctrl", service("静音"))
        assertEquals("mute", args("静音", "action"))
    }

    @Test
    fun `再说一遍只重念 再试一次才重做`() {
        assertEquals("audio/tts_speak", service("再说一遍"))
        assertEquals("true", args("再说一遍", "repeat"))
        assertEquals("context/retry", service("再试一次"))
        // 界面靠这个判断「别把重试句记成上一条指令」
        assertEquals(true, LocalNlu.isRetryPhrase("再试一次"))
        assertEquals(false, LocalNlu.isRetryPhrase("打开手电筒"))
    }

    // ------------------------------------------------------------ 设备

    @Test
    fun `手电筒开关`() {
        assertEquals("device/flashlight", service("打开手电筒"))
        assertEquals("on", args("打开手电筒", "action"))
        assertEquals("off", args("把手电筒关掉", "action"))
    }

    @Test
    fun `打开应用要认得出名字`() {
        assertEquals("device/open_app", service("打开微信"))
        assertEquals("微信", args("打开微信", "name"))
        // 「打开设置页面」要归一成「设置」，否则设备层找不到应用
        assertEquals("设置", args("打开设置页面", "name"))
        // 「打开这个思路」不是打开应用，必须放给大模型
        assertNull(service("打开这个思路"))
    }

    @Test
    fun `常用表以外的应用靠本机安装列表认领`() {
        // 没有安装列表时保守放弃：「原神」不在内置表里
        assertNull(service("打开原神"))

        val installed = setOf("原神", "学习通", "微信")
        val hit = hitWithApps("打开原神", installed)
        assertEquals("device/open_app", hit?.service)
        assertEquals("原神", hit?.args?.str("name"))

        // 「打开学习通」里的名字短，也要能认出来
        assertEquals("学习通", hitWithApps("打开学习通吧", installed)?.args?.str("name"))

        // 装了微信：内置表优先，走归一后的「微信」
        assertEquals("微信", hitWithApps("打开微信", installed)?.args?.str("name"))

        // 名字不像应用，就算有安装列表也不能认领
        assertNull(hitWithApps("打开这个思路", installed))
    }

    @Test
    fun `WiFi 和蓝牙开关`() {
        assertEquals("device/wifi_ctrl", service("打开wifi"))
        assertEquals("on", args("打开wifi", "action"))
        assertEquals("off", args("关闭wifi", "action"))
        assertEquals("device/bluetooth_ctrl", service("打开蓝牙耳机"))
        assertEquals("off", args("把蓝牙关了", "action"))
    }

    @Test
    fun `亮度调节`() {
        assertEquals("device/brightness", service("亮度调到60%"))
        assertEquals("60", args("亮度调到60%", "percent"))
        assertEquals("up", args("屏幕太暗了", "action"))
        assertEquals("down", args("屏幕太亮了", "action"))
    }

    // ------------------------------------------------------------ 音频

    @Test
    fun `音量与静音`() {
        assertEquals("audio/volume_ctrl", service("音量调到30%"))
        assertEquals("30", args("音量调到30%", "percent"))
        assertEquals("mute", args("静音", "action"))
        // 「取消静音」不能被「静音」抢走
        assertEquals("unmute", args("取消静音", "action"))
        assertEquals("up", args("大声点", "action"))
        assertEquals("down", args("小声一点", "action"))
    }

    @Test
    fun `别念了是停止播报，不是改音量`() {
        assertEquals("audio/tts_stop", service("别念了"))
        assertEquals("audio/tts_stop", service("闭嘴"))
    }

    @Test
    fun `音量数字不带百分号也要认`() {
        // 「调到 30」这种说法以前会掉给大模型，离线时等于没反应
        assertEquals("audio/volume_ctrl", service("音量调到30"))
        assertEquals("30", args("音量调到30", "percent"))
        assertEquals("50", args("声音调到五十", "percent"))
        assertEquals("80", args("把音量调到80", "percent"))
    }

    @Test
    fun `音量要分清媒体铃声闹钟`() {
        assertEquals("music", args("音量调到30", "stream"))
        assertEquals("ring", args("把铃声调小", "stream"))
        assertEquals("ring", args("铃声静音", "stream"))
        assertEquals("alarm", args("闹钟音量调到80", "stream"))
    }

    @Test
    fun `放歌和切歌`() {
        assertEquals("audio/music_ctrl", service("播放音乐"))
        assertEquals("play", args("播放音乐", "action"))
        assertEquals("play", args("放首歌来听", "action"))
        assertEquals("pause", args("暂停音乐", "action"))
        assertEquals("next", args("下一首", "action"))
        assertEquals("previous", args("上一首", "action"))
        // 单独一个「暂停」不算：更可能是在说计时器
        assertNull(hit("暂停"))
    }

    // ------------------------------------------------------------ 时间

    @Test
    fun `问时间问日期`() {
        assertEquals("tool/time", service("现在几点"))
        assertEquals("time", args("现在几点", "kind"))
        assertEquals("date", args("今天几号", "kind"))
        assertEquals("weekday", args("今天星期几", "kind"))
        // 「八点提醒我」是定闹钟，不是问时间
        assertEquals("schedule/add_alarm", service("八点提醒我"))
    }

    // ------------------------------------------------------------ 日程

    @Test
    fun `提醒要能算出绝对时间并从内容里剥掉时间`() {
        assertEquals("schedule/add_alarm", service("提醒我八点交作业"))
        // 上午十点说「八点」，落地是明早八点
        assertEquals("2026-11-04 08:00", args("提醒我八点交作业", "at"))
        assertEquals("交作业", args("提醒我八点交作业", "content"))
        // 时段词也要从内容里去掉，不然提醒会叫「早上」
        assertEquals("提醒", args("明天早上七点叫我", "content"))
        assertEquals("2026-11-04 07:00", args("明天早上七点叫我", "at"))
    }

    @Test
    fun `相对时长走 minutes，不算绝对时间`() {
        assertEquals("schedule/add_alarm", service("10分钟后叫我"))
        assertEquals("10", args("10分钟后叫我", "minutes"))
        assertEquals("30", args("计时半小时", "minutes"))
    }

    @Test
    fun `没说时间的提醒不认领，交给大模型追问`() {
        assertNull(service("记得提醒我买菜"))
    }

    // ------------------------------------------------------------ 计算

    @Test
    fun `纯算式本地算`() {
        assertEquals("tool/calc", service("帮我算12乘8"))
        // 参数原样带过去，由 tool/calc 自己剥壳（本地和模型两条路共用一份剥壳逻辑）
        assertEquals("帮我算12乘8", args("帮我算12乘8", "expression"))
        assertEquals("tool/calc", service("(3+5)/2是多少"))
    }

    // ------------------------------------------------------------ 消息

    @Test
    fun `发消息要同时有收件人和内容`() {
        assertEquals("msg/send_text", service("给妈妈发微信说我晚点到"))
        assertEquals("妈妈", args("给妈妈发微信说我晚点到", "to"))
        assertEquals("我晚点到", args("给妈妈发微信说我晚点到", "content"))
        assertEquals("wechat", args("给妈妈发微信说我晚点到", "platform"))
        // 没有内容 = 需要先让模型写一句，本地不认领
        assertNull(service("给妈妈发个微信"))
    }

    @Test
    fun `换语序也要认得出发消息`() {
        // 平台在前
        assertEquals("msg/send_text", service("微信发消息给妈妈说晚点到"))
        assertEquals("妈妈", args("微信发消息给妈妈说晚点到", "to"))
        // 平台+冒号
        assertEquals("msg/send_text", service("帮我发条消息给妈妈：我晚点到"))
        assertEquals("我晚点到", args("帮我发条消息给妈妈：我晚点到", "content"))
        // 没有平台词，但「说一声」是明确的托话
        assertEquals("msg/send_text", service("跟妈妈说一声晚点到"))
        assertEquals("妈妈", args("跟妈妈说一声晚点到", "to"))
        assertEquals("晚点到", args("跟妈妈说一声晚点到", "content"))
        // QQ 要说对平台
        assertEquals("qq", args("发QQ给老王说明天见", "platform"))
    }

    @Test
    fun `不是托话的跟他说说不能当发消息`() {
        assertNull(service("跟我说说天气"))
        assertNull(service("跟我说说这个字怎么读"))
    }

    @Test
    fun `发出去的内容可以是问句`() {
        // 「问」后面那句就是要发出去的原文，不能被当成要回答的问题
        assertEquals("msg/send_text", service("给妈妈发微信问她吃饭了吗"))
        assertEquals("吃饭了吗", args("给妈妈发微信问她吃饭了吗", "content"))
        assertEquals("你吃饭了吗", args("跟妈妈说一声你吃饭了吗", "content"))
        // 「问一下」也要剥掉
        assertEquals("明天几点到", args("发微信给老王问一下明天几点到", "content"))
    }

    @Test
    fun `没说平台时不硬填微信`() {
        // 留空，由服务沿用上一次用过的应用——常用 QQ 的人才不会被带到微信
        assertNull(args("发消息给老王说明天见", "platform"))
        assertEquals("wechat", args("发微信给老王说明天见", "platform"))
        assertEquals("qq", args("发QQ给老王说明天见", "platform"))
    }

    // ------------------------------------------------------------ 打电话与导航

    @Test
    fun `打电话要抽出人或者号码`() {
        assertEquals("phone/call", service("打电话给妈妈"))
        assertEquals("妈妈", args("打电话给妈妈", "to"))
        assertEquals("妈妈", args("给妈妈打个电话", "to"))
        assertEquals("妈妈", args("打给妈妈", "to"))
        assertEquals("13800000000", args("拨打13800000000", "to"))
        // 短号也要能拨：10086 / 110 / 119
        assertEquals("10086", args("拨打10086", "to"))
        assertEquals("110", args("打110", "to"))
        // 没说打给谁，本地不猜，交给大模型问一句
        assertNull(service("帮我打个电话"))
        // 「别打电话」不是要拨号
        assertNull(service("别打电话了"))
        // 打 100 分不是拨 100
        assertNull(service("打100分"))
    }

    @Test
    fun `导航要抽出目的地和方式`() {
        assertEquals("phone/navigate", service("导航到公司"))
        assertEquals("公司", args("导航到公司", "to"))
        assertEquals("首都机场", args("带我去首都机场", "to"))
        assertEquals("高铁站", args("怎么去高铁站", "to"))
        assertEquals("walk", args("步行导航到食堂", "mode"))
        assertEquals("drive", args("导航到公司", "mode"))
        // 问句不当成出发
        assertNull(service("导航怎么用"))
    }

    // ------------------------------------------------------------ 上下文

    @Test
    fun `清空上下文和云端开关`() {
        assertEquals("context/clear", service("清空对话"))
        assertEquals("context/clear", service("忘掉之前说的"))
        // 清闹钟不是清上下文
        assertNull(service("清空闹钟"))
        // 「重新开始计时」是计时器，不是清上下文
        assertEquals("schedule/add_alarm", service("重新开始计时十分钟"))

        assertEquals("llm/toggle", service("关掉云端"))
        assertEquals("false", args("关掉云端", "on"))
        assertEquals("true", args("打开云端AI", "on"))
        // 只是抱怨网络，不能把云端关了
        assertNull(service("网络不好"))
    }

    // ------------------------------------------------------------ 高频查询

    @Test
    fun `电量和亮度音量这类高频问题本地秒回`() {
        // 问电量不该每次都绕一趟大模型：它可能答「我无法查看电量」
        assertEquals("device/battery", service("还有多少电"))
        assertEquals("device/battery", service("电量够不够"))
        assertEquals("device/battery", service("手机还有几格电"))
        // 「电池健康」属于需要解释的问题，交回模型
        assertNull(service("电池健康度怎么样"))
        // 「充电」不是问电量
        assertNull(service("帮我充电提醒"))

        // 只查不改
        assertEquals("query", args("亮度多少", "action"))
        assertEquals("device/brightness", service("现在亮度多少"))
        assertEquals("current", args("现在音量多少", "action"))
        assertEquals("audio/volume_ctrl", service("音量现在多少"))

        // 带数字的仍然是「调」
        assertEquals("60", args("亮度调到60", "percent"))
        assertEquals("30", args("音量调到30", "percent"))
    }

    // ------------------------------------------------------------ 该放行的

    @Test
    fun `问答、解释、翻译这类一律交给大模型`() {
        assertNull(service("解释一下傅里叶变换"))
        assertNull(service("背单词的诀窍是什么"))
        assertNull(service("把这句话翻译成英文"))
        assertNull(service("今天天气怎么样"))
        assertNull(service("我有点累"))
    }

    @Test
    fun `空话和超长句都不猜`() {
        assertNull(service("   "))
        assertNull(service("我今天下午想去图书馆借一本关于信号与系统的书然后回宿舍慢慢看顺便把作业也写了这样明天就不用早起去教室"))
    }
}
