package com.example.remindercenter.data

import android.content.Context

/**
 * 提醒数据的归属分区。
 *
 * 独立版不包含账号体系，只使用一个固定的本机分区；保留与原主工程相同的接口，
 * 以便 [com.example.remindercenter.reminder.ReminderDb] 直接复用。
 */
object UserScope {

    const val LOCAL = "local"

    fun of(context: Context): String = LOCAL

    fun key(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("""[\\/:*?"<>|\s]"""), "_")
            .ifEmpty { LOCAL }

    fun adoptLegacyDb(context: Context, legacyName: String, newName: String) {
        if (legacyName == newName) return
        runCatching {
            val dir = context.getDatabasePath(legacyName).parentFile ?: return
            val old = java.io.File(dir, legacyName)
            val target = java.io.File(dir, newName)
            if (!target.exists() && old.exists()) old.renameTo(target)
        }
    }
}
