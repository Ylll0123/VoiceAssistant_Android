package com.example.remindercenter.reminder

import com.example.remindercenter.bus.Event

/**
 * 提醒到点了。
 *
 * 由 [ReminderReceiver]（系统广播里）发出，订阅者是谁它并不知道：
 * 界面活着就播报 + 闪一下状态，界面不在前台就没人接——
 * 这种「发完不管」正是解耦的好处，提醒中心不需要持有一堆 UI 引用。
 */
data class ReminderFired(
    val id: Int,
    val content: String,
    val repeat: Reminder.Repeat = Reminder.Repeat.NONE,
    val firedAt: Long = System.currentTimeMillis()
) : Event

/**
 * 通知上的按钮改动了某条提醒：稍后提醒 / 知道了。
 *
 * 通知栏盖在应用上面时，点按钮不会触发 Activity 的 onResume，
 * 界面自己不刷新就会「点完稍后提醒，列表里那条却没了」。所以后台改完
 * 数据库要主动发这条事件：界面收到就重画列表，并给出对应的提示。
 */
data class ReminderChanged(
    val id: Int,
    val content: String,
    val reason: Reason,
    val triggerAt: Long = 0L
) : Event {

    enum class Reason { SNOOZED, DONE }
}
