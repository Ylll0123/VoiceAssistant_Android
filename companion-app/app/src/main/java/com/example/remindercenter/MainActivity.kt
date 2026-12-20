package com.example.remindercenter

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.remindercenter.bus.AssistantBus
import com.example.remindercenter.reminder.Countdown
import com.example.remindercenter.reminder.Reminder
import com.example.remindercenter.reminder.ReminderAlarm
import com.example.remindercenter.reminder.ReminderChanged
import com.example.remindercenter.reminder.ReminderFired
import com.example.remindercenter.reminder.Reminders
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 通知提醒中心（独立运行版）。
 *
 * 伴生模块脱离语音主程序也能单独演示：新建提醒、快捷选时间、改时间、编辑内容与重复规则、
 * 取消、查看最近完成；到点只震动并弹出通知，通知上可直接「10 分钟后再提醒」或「知道了」。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var headerView: LinearLayout
    private lateinit var contentView: LinearLayout

    private lateinit var etContent: EditText
    private lateinit var btnDate: Button
    private lateinit var btnTime: Button
    private lateinit var spRepeat: Spinner
    private lateinit var container: LinearLayout
    private lateinit var tvEmpty: TextView
    private lateinit var tvWarning: TextView
    private lateinit var tvPendingTitle: TextView
    private lateinit var historySection: LinearLayout
    private lateinit var tvHistoryTitle: TextView
    private lateinit var historyBox: LinearLayout

    /** 每一行「还有多久」：提醒 id → (那个 TextView, 触发时刻) */
    private val countdownViews = mutableMapOf<Int, Pair<TextView, Long>>()

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            tickCountdowns()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val selected: Calendar = Calendar.getInstance().apply {
        add(Calendar.MINUTE, 10)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private val notifyPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh() }

    private val timeFormat = SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA)
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.CHINA)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 内容铺到状态栏底下，再按系统栏高度给标题和内容留出内边距，
        // 这样不管哪个系统版本（含强制 edge-to-edge 的 Android 15+），
        // 「通知提醒中心」都不会压在状态栏时间上。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        Reminders.install(this)
        val root = buildUi()
        setContentView(root)
        applyInsets(root)
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        AssistantBus.on<ReminderFired>(owner = this) { event ->
            refresh()
            Toast.makeText(this, getString(R.string.fired_toast, event.content), Toast.LENGTH_SHORT).show()
        }
        AssistantBus.on<ReminderChanged>(owner = this) { event ->
            refresh()
            when (event.reason) {
                ReminderChanged.Reason.SNOOZED ->
                    toast(getString(R.string.toast_snoozed, clockFormat.format(Date(event.triggerAt))))
                ReminderChanged.Reason.DONE ->
                    toast(getString(R.string.toast_done, event.content))
            }
        }

        askNotificationPermissionIfNeeded()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::container.isInitialized) refresh()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 从通知栏收起、对话框关闭回到界面时重新对齐一次数据
        if (hasFocus && ::container.isInitialized) refresh()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        AssistantBus.off(this)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 界面

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.bg_app))
        }

        // 顶栏（上内边距由 applyInsets 按状态栏高度补）
        headerView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.surface))
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }
        headerView.addView(TextView(this).apply {
            text = getString(R.string.title)
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
        })
        headerView.addView(TextView(this).apply {
            text = getString(R.string.subtitle)
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, 0)
        })
        root.addView(headerView)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        contentView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }

        // 通知权限提示条
        tvWarning = TextView(this).apply {
            text = getString(R.string.notice_notify_permission)
            textSize = 13f
            setTextColor(0xFF8A5300.toInt())
            background = rounded(0xFFFFF4E5.toInt(), 10f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
            setOnClickListener { openNotificationSettings() }
        }
        contentView.addView(tvWarning, matchWrap(bottom = 12))

        // 新建提醒卡片
        val card = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.stroke)
            setCardBackgroundColor(ColorStateList.valueOf(color(R.color.surface)))
            cardElevation = 0f
            setContentPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(form)

        form.addView(sectionTitle(getString(R.string.section_add)))

        etContent = EditText(this).apply {
            hint = getString(R.string.hint_content)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(color(R.color.text_primary))
            setHintTextColor(color(R.color.text_secondary))
            background = rounded(color(R.color.input_bg), 10f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        form.addView(etContent, matchWrap(top = 10))

        // 快捷时间：点一下就把选中时间改成对应时刻
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val quicks = listOf(
            getString(R.string.quick_5) to { quickAt(5 * 60_000L) },
            getString(R.string.quick_30) to { quickAt(30 * 60_000L) },
            getString(R.string.quick_60) to { quickAt(60 * 60_000L) },
            getString(R.string.quick_morning) to { quickTomorrowMorning() }
        )
        quicks.forEachIndexed { index, (label, action) ->
            quickRow.addView(quickChip(label, action), LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                if (index < quicks.size - 1) rightMargin = dp(6)
            })
        }
        form.addView(quickRow, matchWrap(top = 8))

        val pickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnDate = pickButton()
        btnTime = pickButton()
        pickRow.addView(btnDate, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(8) })
        pickRow.addView(btnTime, LinearLayout.LayoutParams(0, dp(44), 1f))
        form.addView(pickRow, matchWrap(top = 10))
        btnDate.setOnClickListener { pickDate(selected) { updatePickLabels() } }
        btnTime.setOnClickListener { pickTime(selected) { updatePickLabels() } }

        spRepeat = Spinner(this).apply {
            background = rounded(color(R.color.input_bg), 10f)
            adapter = repeatAdapter()
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        form.addView(spRepeat, matchWrap(top = 10))

        val btnAdd = primaryButton(getString(R.string.add))
        btnAdd.setOnClickListener { addReminder() }
        form.addView(btnAdd, matchWrap(top = 12))

        val btnTest = outlineButton(getString(R.string.add_test))
        btnTest.setOnClickListener { addTestReminder() }
        form.addView(btnTest, matchWrap(top = 8))

        contentView.addView(card, matchWrap())

        // 待触发列表
        tvPendingTitle = sectionTitle("")
        contentView.addView(tvPendingTitle, matchWrap(top = 20, bottom = 8))
        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentView.addView(container, matchWrap())

        tvEmpty = TextView(this).apply {
            text = getString(R.string.empty) + "\n" + getString(R.string.empty_hint)
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(16), dp(28), dp(16), dp(28))
        }
        contentView.addView(tvEmpty, matchWrap())

        // 最近完成（已触发 / 已完成 / 已取消）
        historySection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val historyHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvHistoryTitle = sectionTitle("")
        historyHead.addView(tvHistoryTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        historyHead.addView(textButton(getString(R.string.history_clear)).apply {
            setOnClickListener { clearHistory() }
        })
        historySection.addView(historyHead, matchWrap(top = 4))
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        historySection.addView(historyBox, matchWrap(top = 2))
        contentView.addView(historySection, matchWrap())

        val footer = TextView(this).apply {
            text = getString(R.string.footer)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(color(R.color.text_secondary))
        }
        contentView.addView(footer, matchWrap(top = 18))

        scroll.addView(contentView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        updatePickLabels()
        return root
    }

    /** 状态栏 / 刘海 / 导航栏 / 软键盘都折成内边距，标题不再和系统时间叠在一起 */
    private fun applyInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            headerView.setPadding(dp(20), dp(18) + bars.top, dp(20), dp(14))
            contentView.setPadding(dp(16), dp(16), dp(16), dp(28) + maxOf(bars.bottom, ime))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun quickChip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(color(R.color.brand_primary))
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(color(R.color.chip_bg), 9f)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun repeatAdapter(): ArrayAdapter<String> = ArrayAdapter(
        this,
        android.R.layout.simple_spinner_dropdown_item,
        listOf(getString(R.string.repeat_one), getString(R.string.repeat_daily), getString(R.string.repeat_weekly))
    )

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(R.color.text_primary))
    }

    private fun pickButton(): Button = Button(this).apply {
        textSize = 14f
        isAllCaps = false
        setTextColor(color(R.color.text_primary))
        backgroundTintList = ColorStateList.valueOf(color(R.color.input_bg))
        stateListAnimator = null
        setPadding(0, 0, 0, 0)
    }

    private fun primaryButton(label: String): MaterialButton = MaterialButton(this).apply {
        text = label
        textSize = 16f
        isAllCaps = false
        setTextColor(color(R.color.white))
        backgroundTintList = ColorStateList.valueOf(color(R.color.brand_primary))
        cornerRadius = dp(12)
    }

    private fun outlineButton(label: String): MaterialButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        setTextColor(color(R.color.brand_primary))
        strokeColor = ColorStateList.valueOf(color(R.color.brand_primary))
        strokeWidth = dp(1)
        cornerRadius = dp(12)
    }

    // ------------------------------------------------------------------ 交互

    private fun updatePickLabels() {
        btnDate.text = formatDate(selected) + "  ▾"
        btnTime.text = clockFormat.format(Date(selected.timeInMillis)) + "  ▾"
    }

    private fun quickAt(deltaMs: Long) {
        selected.timeInMillis = System.currentTimeMillis() + deltaMs
        selected.set(Calendar.SECOND, 0)
        selected.set(Calendar.MILLISECOND, 0)
        updatePickLabels()
    }

    private fun quickTomorrowMorning() {
        selected.timeInMillis = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        updatePickLabels()
    }

    private fun formatDate(cal: Calendar): String {
        val now = Calendar.getInstance()
        val fmt = SimpleDateFormat("M月d日", Locale.CHINA)
        val sameYear = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR)
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR) - now.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayOfYear == 0 -> getString(R.string.now) + " " + fmt.format(cal.time)
            sameYear && dayOfYear == 1 -> getString(R.string.tomorrow) + " " + fmt.format(cal.time)
            sameYear -> fmt.format(cal.time)
            else -> SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(cal.time)
        }
    }

    private fun pickDate(cal: Calendar, onPicked: () -> Unit) {
        DatePickerDialog(
            this,
            { _, year, month, day -> cal.set(year, month, day); onPicked() },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun pickTime(cal: Calendar, onPicked: () -> Unit) {
        TimePickerDialog(
            this,
            { _, hour, minute -> cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0); onPicked() },
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true
        ).show()
    }

    private fun addReminder() {
        val text = etContent.text.toString().trim()
        if (text.isEmpty()) {
            toast(getString(R.string.toast_need_content)); return
        }
        val at = selected.timeInMillis
        if (at <= System.currentTimeMillis()) {
            toast(getString(R.string.toast_time_passed)); return
        }
        val repeat = when (spRepeat.selectedItemPosition) {
            1 -> Reminder.Repeat.DAILY
            2 -> Reminder.Repeat.WEEKLY
            else -> Reminder.Repeat.NONE
        }
        runCatching { Reminders.center(this).create(text, at, repeat) }
            .onSuccess {
                etContent.setText("")
                hideKeyboard()
                toast(getString(R.string.toast_added))
                refresh()
            }
            .onFailure { toast("添加失败：${it.message ?: "未知错误"}") }
    }

    private fun addTestReminder() {
        val at = System.currentTimeMillis() + 60_000L
        runCatching { Reminders.center(this).create("到点提醒测试", at, Reminder.Repeat.NONE) }
            .onSuccess { toast(getString(R.string.toast_test_added)); refresh() }
            .onFailure { toast("添加失败：${it.message ?: "未知错误"}") }
    }

    private fun refresh() {
        if (!::container.isInitialized) return
        tvWarning.visibility = if (ReminderAlarm.canNotify(this)) View.GONE else View.VISIBLE
        val center = runCatching { Reminders.center(this) }.getOrNull() ?: return
        val items = runCatching { center.list() }.getOrDefault(emptyList())
        val history = runCatching { center.history(5) }.getOrDefault(emptyList())

        tvPendingTitle.text = getString(R.string.section_pending, items.size)
        container.removeAllViews()
        countdownViews.clear()
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        for (item in items) container.addView(reminderRow(item), matchWrap(bottom = 10))

        historySection.visibility = if (history.isEmpty()) View.GONE else View.VISIBLE
        tvHistoryTitle.text = getString(R.string.section_history) + " · " + history.size + " 条"
        historyBox.removeAllViews()
        for (item in history) historyBox.addView(historyRow(item), matchWrap(bottom = 6))

        tickCountdowns()
    }

    private fun reminderRow(item: Reminder): View {
        val card = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.stroke)
            setCardBackgroundColor(ColorStateList.valueOf(color(R.color.surface)))
            cardElevation = 0f
            setContentPadding(dp(14), dp(12), dp(14), dp(10))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(box)

        box.addView(TextView(this).apply {
            text = item.content
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
        })

        box.addView(TextView(this).apply {
            text = timeFormat.format(Date(item.triggerAt)) + repeatSuffix(item.repeat) + " · " + getString(R.string.status_pending)
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, 0)
        })

        val countdown = TextView(this).apply {
            text = Countdown.format(item.triggerAt - System.currentTimeMillis())
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.brand_primary))
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(countdown)
        countdownViews[item.id] = countdown to item.triggerAt

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnEdit = textButton(getString(R.string.edit))
        val btnTime = textButton(getString(R.string.edit_time))
        val btnCancel = textButton(getString(R.string.cancel))
        actions.addView(btnEdit)
        actions.addView(btnTime)
        actions.addView(btnCancel)
        box.addView(actions, matchWrap(top = 2))

        btnEdit.setOnClickListener { editReminder(item) }
        btnTime.setOnClickListener { editTime(item) }
        btnCancel.setOnClickListener {
            runCatching { Reminders.center(this).cancel(item.id) }
            toast(getString(R.string.toast_canceled))
            refresh()
        }
        return card
    }

    private fun historyRow(item: Reminder): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(color(R.color.surface), 12f, color(R.color.stroke))
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(this).apply {
            text = item.content
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
        })
        left.addView(TextView(this).apply {
            text = timeFormat.format(Date(item.triggerAt)) + repeatSuffix(item.repeat)
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (labelRes, colorRes) = when (item.status) {
            Reminder.Status.DONE -> R.string.status_done to R.color.online_green
            Reminder.Status.TRIGGERED -> R.string.status_triggered to R.color.brand_primary
            else -> R.string.status_canceled to R.color.text_secondary
        }
        row.addView(TextView(this).apply {
            text = getString(labelRes)
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(colorRes))
        })
        return row
    }

    private fun repeatSuffix(repeat: Reminder.Repeat): String = when (repeat) {
        Reminder.Repeat.NONE -> ""
        Reminder.Repeat.DAILY -> " · 每天"
        Reminder.Repeat.WEEKLY -> " · 每周"
    }

    private fun tickCountdowns() {
        val now = System.currentTimeMillis()
        for ((_, pair) in countdownViews) {
            val (view, at) = pair
            view.text = Countdown.format(at - now)
        }
    }

    private fun textButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        setTextColor(color(R.color.brand_primary))
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        stateListAnimator = null
        minWidth = dp(56)
        minimumWidth = dp(56)
        setPadding(dp(8), 0, dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
    }

    private fun editReminder(item: Reminder) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val input = EditText(this).apply {
            setText(item.content)
            hint = getString(R.string.edit_hint)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(color(R.color.text_primary))
            setHintTextColor(color(R.color.text_secondary))
            background = rounded(color(R.color.input_bg), 10f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val repeatIndex = when (item.repeat) {
            Reminder.Repeat.DAILY -> 1
            Reminder.Repeat.WEEKLY -> 2
            else -> 0
        }
        val spinner = Spinner(this).apply {
            background = rounded(color(R.color.input_bg), 10f)
            adapter = repeatAdapter()
            setSelection(repeatIndex)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        box.addView(input, matchWrap(top = 4))
        box.addView(spinner, matchWrap(top = 10, bottom = 4))

        AlertDialog.Builder(this)
            .setTitle(R.string.edit_title)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    toast(getString(R.string.toast_need_content))
                    return@setPositiveButton
                }
                val repeat = when (spinner.selectedItemPosition) {
                    1 -> Reminder.Repeat.DAILY
                    2 -> Reminder.Repeat.WEEKLY
                    else -> Reminder.Repeat.NONE
                }
                runCatching { Reminders.center(this).updateContent(item.id, text, repeat) }
                    .onSuccess { updated ->
                        if (updated != null) {
                            toast(getString(R.string.toast_edited))
                            refresh()
                        } else {
                            toast("修改失败：这条提醒已经不在了")
                        }
                    }
                    .onFailure { toast("修改失败：${it.message ?: "未知错误"}") }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun clearHistory() {
        val count = runCatching { Reminders.center(this).clearHistory() }.getOrDefault(0)
        toast(getString(R.string.toast_history_cleared, count))
        refresh()
    }

    private fun editTime(item: Reminder) {
        val cal = Calendar.getInstance().apply { timeInMillis = item.triggerAt }
        pickDate(cal) {
            pickTime(cal) {
                if (cal.timeInMillis <= System.currentTimeMillis()) {
                    toast(getString(R.string.toast_time_passed)); return@pickTime
                }
                runCatching { Reminders.center(this).updateTime(item.id, cal.timeInMillis) }
                    .onSuccess { toast(getString(R.string.toast_updated)); refresh() }
                    .onFailure { toast("修改失败：${it.message ?: "未知错误"}") }
            }
        }
    }

    // ------------------------------------------------------------------ 权限与工具

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openNotificationSettings() {
        runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.parse("package:$packageName"))
            }
            startActivity(intent)
        }.onFailure {
            toast("请在系统设置中开启通知权限")
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(etContent.windowToken, 0)
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(bg: Int, radiusDp: Float, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(bg)
            if (strokeColor != null) {
                setStroke(dp(1), strokeColor)
            }
        }

    private fun matchWrap(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }
}
