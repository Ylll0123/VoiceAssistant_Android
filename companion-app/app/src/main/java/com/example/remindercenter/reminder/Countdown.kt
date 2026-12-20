package com.example.remindercenter.reminder

/**
 * 「还有多久」的纯函数文案（列表里每秒刷新的那一行）。
 *
 * 只做一件事：把毫秒差写成中文倒计时。放进纯函数是为了能用单测把
 * 进位边界（59 秒 → 1 分、59 分 → 1 小时、跨天）全部钉住，界面只负责刷新。
 */
object Countdown {

    fun format(remainingMs: Long): String {
        if (remainingMs <= 0L) return "到点啦"
        // 向上取整到秒：还剩 0.3 秒也显示「还有 1 秒」，不会提前跳到「到点啦」
        val totalSec = (remainingMs + 999L) / 1000L
        val days = totalSec / 86_400L
        val hours = (totalSec % 86_400L) / 3_600L
        val minutes = (totalSec % 3_600L) / 60L
        val seconds = totalSec % 60L
        return when {
            days > 0L -> "还有 $days 天 $hours 小时"
            hours > 0L -> "还有 $hours 小时 $minutes 分"
            minutes > 0L -> "还有 $minutes 分 ${two(seconds)} 秒"
            else -> "还有 $seconds 秒"
        }
    }

    private fun two(v: Long): String = if (v < 10L) "0$v" else "$v"
}
