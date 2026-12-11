package com.example.voiceassistant.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.voiceassistant.R

/**
 * 装好之后**逐个**申请系统权限。
 *
 * ```
 * 装完 → 登录 → 主界面
 *          └─ 第一次进来：麦克风 → 通知 → 通讯录 → 电话 → 蓝牙
 *               每个都只弹系统自己的「是否允许」，不额外加说明页
 * ```
 *
 * ## 为什么这么简单
 * 用户要的是「直接一个一个问系统同不同意」，不要一层层自绘的说明弹窗。
 * 所以这里只排队调用系统的运行时权限弹窗：给就记下，不给就跳过并继续问下一个；
 * 拒绝过的**不会**被记成「永远别问」——之后真的用到那一项，
 * 执行链路会带着 `need_permission` 再问一次（见 [VoiceAssistantActivity.promptPermission]）。
 *
 * ## 为什么不问特殊权限
 * 勿扰、修改系统设置、读屏这三项系统没有「允许 / 拒绝」弹框，只能跳到设置页让用户手动开。
 * 启动时连着跳三次设置页非常粗暴，所以它们一律**留到用到的那一刻**再引导。
 */
class PermissionGuide(private val host: VoiceAssistantActivity) {

    /** 还等着问的权限（一个个来，系统弹窗才不会挤在一起） */
    private val queue = ArrayDeque<String>()

    private var active = false

    /**
     * 开始逐个申请。
     *
     * 已经给过的、被系统永久拒绝（再问也不会弹）的都直接跳过，
     * 所以重装回来点一次「补齐权限」时不会白跑一趟。
     */
    fun start() {
        if (active) return
        queue.clear()
        queue.addAll(missing())
        if (queue.isEmpty()) {
            host.toast(host.getString(R.string.perm_guide_done))
            host.onPermissionGuideFinished()
            return
        }
        active = true
        requestNext()
    }

    fun isRunning(): Boolean = active

    /** 一项的结果回来了：接着问下一项 */
    fun onRuntimeResult(@Suppress("UNUSED_PARAMETER") granted: Boolean) {
        if (!active) return
        requestNext()
    }

    private fun requestNext() {
        val next = queue.removeFirstOrNull()
        if (next == null) {
            active = false
            host.onPermissionGuideFinished()
            return
        }
        host.requestGuidePermissions(arrayOf(next))
    }

    // ------------------------------------------------------------------ 清单

    /**
     * 需要问的权限，按「用得多 → 用得少」排。
     *
     * 刻意不放的：
     * - 精确闹钟：`USE_EXACT_ALARM` 装上就生效，问了也是白问；
     * - 相机：拍照走系统相机应用，本应用不需要 CAMERA；
     * - 存储/媒体：截屏走 MediaStore、发消息走无障碍，都不需要读写权限；
     * - 勿扰 / 修改系统设置 / 读屏：系统不给弹窗，只能跳设置页，留到用到时再引导。
     */
    private fun missing(): List<String> = buildList {
        addIfMissing(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addIfMissing(Manifest.permission.POST_NOTIFICATIONS)
        }
        addIfMissing(Manifest.permission.READ_CONTACTS)
        addIfMissing(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            addIfMissing(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    private fun MutableList<String>.addIfMissing(permission: String) {
        if (ContextCompat.checkSelfPermission(host, permission) == PackageManager.PERMISSION_GRANTED) return
        if (!contains(permission)) add(permission)
    }
}
