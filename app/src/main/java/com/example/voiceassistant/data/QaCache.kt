package com.example.voiceassistant.data

import android.content.Context

/**
 * 问答缓存：联网时模型答过的普通问题，存一份在本机，断网时还能再答一次。
 *
 * ## 为什么是「再答一次」而不是「离线模型」
 * 端上跑不了通用模型。能诚实做到的离线问答只有三块：
 * 本机规则（算数、换算、查时间）、[com.example.voiceassistant.nlu.OfflineQa] 的固定常识，
 * 以及这里存下的**以前真答过的问题**。缓存命中时会明说「之前联网时回答过的，可能不是最新」，
 * 不装成本地用模型算出来的。
 *
 * ## 存哪、怎么配对
 * SharedPreferences 一条一条存：键是「时间戳_哈希」，值是「归一化问题 + 分隔符 + 回答」。
 * 配对按[normalize]后的整句相等——去掉标点和空格再比，不搞模糊匹配：
 * 「明天会下雨吗」和「明天天气」差一个字也不能乱答。
 * 天气、汇率、新闻这类时效性内容永不吃缓存；条数封顶 [MAX_ENTRIES]。
 */
class QaCache(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 记住一次问答（只收普通回答，工具调用类问题不放进来） */
    fun remember(question: String, answer: String) {
        val q = normalize(question)
        val a = answer.trim()
        if (q.length !in 2..MAX_QUESTION || a.isEmpty() || a.length > MAX_ANSWER) return
        if (isTimeSensitive(q)) return

        val entries = prefs.all
        val existingKey = entries.entries.firstOrNull { (_, v) ->
            v is String && v.substringBefore(SEP) == q
        }?.key
        val key = existingKey
            ?: (System.currentTimeMillis().toString().padStart(13, '0') + "_" + q.hashCode())
        prefs.edit().putString(key, q + SEP + a).apply()
        prune()
    }

    /** 找之前答过的同一句；没有返回 null */
    fun recall(question: String): String? {
        val q = normalize(question)
        if (q.length !in 2..MAX_QUESTION) return null
        if (isTimeSensitive(q)) return null
        val value = prefs.all.entries.firstOrNull { (_, v) ->
            v is String && v.substringBefore(SEP) == q
        }?.value as? String ?: return null
        return value.substringAfter(SEP).takeIf { it.isNotBlank() }
    }

    /** 超出上限时按时间戳删最旧的几条 */
    private fun prune() {
        val all = prefs.all
        if (all.size <= MAX_ENTRIES) return
        val editor = prefs.edit()
        all.keys.sorted().take(all.size - MAX_ENTRIES).forEach { editor.remove(it) }
        editor.apply()
    }

    companion object {
        private const val PREF = "qa_cache"
        private const val SEP = "\u0001"
        private const val MAX_ENTRIES = 120
        private const val MAX_ANSWER = 1500
        private const val MAX_QUESTION = 80

        /** 时效性内容：答过也不复用，旧的天气比没有还糟 */
        private val TIME_SENSITIVE = listOf(
            "天气", "气温", "下雨", "下雪", "汇率", "股价", "新闻", "热搜", "比分", "现在几点"
        )

        /**
         * 归一化：转小写、只留字母数字（含汉字），去掉空格与标点。
         * 这样「介绍一下你自己。」和「介绍一下你自己」能配上。
         */
        fun normalize(raw: String): String =
            raw.lowercase().filter { it.isLetterOrDigit() }

        fun isTimeSensitive(normalizedQuestion: String): Boolean =
            TIME_SENSITIVE.any { normalizedQuestion.contains(it) }

        /** 缓存命中时的前缀：不装成本轮新算出来的 */
        const val RECALL_PREFIX = "这是之前联网时回答过的，可能不是最新："
    }
}
