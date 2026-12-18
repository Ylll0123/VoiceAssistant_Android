package com.example.voiceassistant.im

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 读屏：把**当前前台窗口**上能看到的文字收集成一段可朗读的话。
 *
 * ## 数据从哪来
 * 走的是读屏服务（[ImAccessibilityService]）的 `rootInActiveWindow`，不需要截图，
 * 也不需要联网。所以这个能力离线也能用——前提是读屏服务在线。
 *
 * ## 只有叶子节点算数
 * 许多容器会把子节点的文字聚合成自己的 `contentDescription`；
 * 容器和子节点都取一遍，同一句话就会被念两遍。所以这里：
 * - 有 `text` 用 `text`；
 * - `text` 为空、且是**没有子节点**的节点，才用 `contentDescription`（图标按钮常挂在这）；
 * - 输入框的提示语（`text == hintText`）不算内容。
 *
 * ## 密码不念
 * `isPassword` 的输入框只计数、不取字，回复末尾说明有几处没念。
 *
 * ## 给单测留的纯函数
 * 真正碰 Android 节点的只有 [collect]；排序、去重、截断、组织句子都在
 * [merge] / [speech] 里，都是纯函数，单测直接喂数据。
 */
object ScreenReader {

    /** 收集阶段的一条原始文字及其在屏幕上的位置 */
    data class Entry(
        val text: String,
        val top: Int = 0,
        val left: Int = 0,
        val password: Boolean = false
    )

    /** 读到的结果：念出来的句子 + 完整文字（按行）+ 读的是哪个应用的窗口 */
    data class Result(val speech: String, val text: String, val packageName: String? = null)

    /** 朗读上限：再长就截断，末尾提示后面还有 */
    const val MAX_SPEECH = 480

    /** 收集上限：长列表页面只读当前露出来的这一屏 */
    private const val MAX_LINES = 50

    private const val MAX_NODES = 3_000

    /** 同一行里的两个节点 top 相差几像素以内算一行 */
    private const val ROW = 48

    private const val TAG = "ScreenReader"

    /**
     * 读当前窗口。
     *
     * @return 读屏没连上返回 null；连上了但页面没字返回空 [Result]（speech 为空串）
     */
    fun read(service: AccessibilityService, app: Context): Result? {
        val root = runCatching { service.rootInActiveWindow }.getOrNull()
        if (root == null) {
            android.util.Log.d(TAG, "read: rootInActiveWindow=null")
            return Result("", "")
        }
        val entries = collect(root)
        val pkg = runCatching { root.packageName?.toString() }.getOrNull()
        val (lines, hidden) = merge(entries)
        android.util.Log.d(TAG, "read: pkg=$pkg children=${root.childCount} entries=${entries.size} lines=${lines.size}")
        if (lines.isEmpty()) return Result("", "", pkg)
        return Result(
            speech = speech(appLabel(app, pkg), lines, hidden),
            text = lines.joinToString("\n"),
            packageName = pkg
        )
    }

    /**
     * 排序、去重、截断，返回（要念的行，隐藏的密码处数）。
     *
     * 先按「行号 = top / ROW」再按 left 排：一屏内容通常自上而下、自左而右读最自然；
     * 纯按遍历顺序在列表 / 网格里经常跳。同一句只留第一次出现。
     */
    fun merge(entries: List<Entry>): Pair<List<String>, Int> {
        val hidden = entries.count { it.password && it.text.isNotBlank() }
        val sorted = entries
            .filter { it.text.isNotBlank() && !it.password }
            .sortedWith(compareBy<Entry>({ it.top / ROW }, { it.left }, { it.top }))

        val lines = ArrayList<String>()
        val seen = HashSet<String>()
        for (entry in sorted) {
            val line = entry.text.replace(Regex("\\s+"), " ").trim()
            if (line.isEmpty()) continue
            // 同一句只念一次：「头像」「更多」这类重复的节点描述不刷屏
            if (!seen.add(line)) continue
            lines += line
            if (lines.size >= MAX_LINES) break
        }
        return lines to hidden
    }

    /**
     * 组织成一句能直接念的话。
     *
     * @param appLabel 前台应用的显示名（拿不到就笼统说「屏幕上」）
     */
    fun speech(appLabel: String?, lines: List<String>, hidden: Int, limit: Int = MAX_SPEECH): String {
        if (lines.isEmpty()) return ""
        val where = if (appLabel.isNullOrBlank()) "屏幕上" else "「$appLabel」这个页面上"
        val raw = lines.joinToString("，")
        val body = if (raw.length <= limit) raw else raw.take(limit) + "……后面还有"
        val tail = if (hidden > 0) "（有 $hidden 处密码没念）" else ""
        return "${where}写着：$body$tail"
    }

    /**
     * 从根节点遍历收集文字。
     *
     * 广度优先一层层走，节点数封顶；任何一次系统调用失败都只是少一条，不抛出去。
     */
    private fun collect(root: AccessibilityNodeInfo): List<Entry> {
        val out = ArrayList<Entry>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var guard = 0
        val rect = Rect()
        while (queue.isNotEmpty() && guard < MAX_NODES) {
            guard++
            val node = queue.removeFirst()
            val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
            val children = runCatching { node.childCount }.getOrDefault(0)

            if (visible) {
                val text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault("")
                val desc = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }.getOrDefault("")
                val hint = runCatching { node.hintText?.toString()?.trim().orEmpty() }.getOrDefault("")
                val editable = runCatching { node.isEditable }.getOrDefault(false)
                val password = runCatching { node.isPassword }.getOrDefault(false)

                val chosen = when {
                    // 密码框：只占个位让 merge 计数，字不取
                    password -> text.ifEmpty { desc }
                    // 输入框里的提示语不是用户填的内容
                    editable && text == hint -> ""
                    text.isNotEmpty() -> text
                    // 只有没有子节点的节点才用 contentDescription：容器会重复聚合子节点
                    desc.isNotEmpty() && children == 0 -> desc
                    else -> ""
                }
                if (chosen.isNotEmpty()) {
                    val ok = runCatching { node.getBoundsInScreen(rect) }.isSuccess
                    out += Entry(
                        text = chosen,
                        top = if (ok) rect.top else 0,
                        left = if (ok) rect.left else out.size,
                        password = password
                    )
                }
            }

            for (i in 0 until children) {
                runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
            }
        }
        return out
    }

    /** 前台应用的显示名；拿不到就是 null，回复里退回「屏幕上」 */
    private fun appLabel(app: Context, pkg: String?): String? {
        if (pkg.isNullOrBlank()) return null
        return runCatching {
            val pm = app.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
            pm.getApplicationLabel(info).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
