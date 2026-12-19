package com.example.remindercenter

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
import com.example.remindercenter.bus.AssistantBus
import com.example.remindercenter.reminder.Reminder
import com.example.remindercenter.reminder.ReminderAlarm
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
 * 伴生模块脱离语音主程序也能单独演示：新建提醒、按天/周重复、
 * 到点弹系统通知，通知上可直接「10 分钟后再提醒」或「知道了」。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var etContent: EditText
    private lateinit var btnDate: Button
    private lateinit var btnTime: Button
    private lateinit var spRepeat: Spinner
    private lateinit var container: LinearLayout
    private lateinit var tvEmpty: TextView
    private lateinit var tvWarning: TextView
    private lateinit var tvFooter: TextView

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
        Reminders.install(this)
        setContentView(buildUi())

        AssistantBus.on<ReminderFired>(owner = this) { event ->
            refresh()
            Toast.makeText(this, getString(R.string.fired_toast, event.content), Toast.LENGTH_SHORT).show()
        }

        askNotificationPermissionIfNeeded()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::container.isInitialized) refresh()
    }

    override fun onDestroy() {
        AssistantBus.off(this)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 界面

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.bg_app))
        }

        // 顶栏
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.surface))
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }
        header.addView(TextView(this).apply {
            text = getString(R.string.title)
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
        })
        header.addView(TextView(this).apply {
            text = getString(R.string.subtitle)
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, 0)
        })
        root.addView(header)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val content = LinearLayout(this).apply {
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
        content.addView(tvWarning, matchWrap(bottom = 12))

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
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(getString(R.string.repeat_one), getString(R.string.repeat_daily), getString(R.string.repeat_weekly))
            )
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        form.addView(spRepeat, matchWrap(top = 10))

        val btnAdd = primaryButton(getString(R.string.add))
        btnAdd.setOnClickListener { addReminder() }
        form.addView(btnAdd, matchWrap(top = 12))

        val btnTest = outlineButton(getString(R.string.add_test))
        btnTest.setOnClickListener { addTestReminder() }
        form.addView(btnTest, matchWrap(top = 8))

        content.addView(card, matchWrap())

        // 待触发列表
        content.addView(sectionTitle(getString(R.string.section_pending)), matchWrap(top = 20, bottom = 8))
        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(container, matchWrap())

        tvEmpty = TextView(this).apply {
            text = getString(R.string.empty) + "\n" + getString(R.string.empty_hint)
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(16), dp(28), dp(16), dp(28))
        }
        content.addView(tvEmpty, matchWrap())

        tvFooter = TextView(this).apply {
            text = getString(R.string.footer)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(color(R.color.text_secondary))
        }
        content.addView(tvFooter, matchWrap(top = 18))

        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        updatePickLabels()
        return root
    }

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
        val items = runCatching { Reminders.center(this).list() }.getOrDefault(emptyList())
        container.removeAllViews()
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        for (item in items) container.addView(reminderRow(item), matchWrap(bottom = 10))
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

        val repeatLabel = when (item.repeat) {
            Reminder.Repeat.NONE -> ""
            Reminder.Repeat.DAILY -> " · 每天"
            Reminder.Repeat.WEEKLY -> " · 每周"
        }
        box.addView(TextView(this).apply {
            text = timeFormat.format(Date(item.triggerAt)) + repeatLabel + " · 待触发"
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, 0)
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnEdit = textButton(getString(R.string.edit_time))
        val btnCancel = textButton(getString(R.string.cancel))
        actions.addView(btnEdit)
        actions.addView(btnCancel)
        box.addView(actions, matchWrap(top = 2))

        btnEdit.setOnClickListener { editTime(item) }
        btnCancel.setOnClickListener {
            runCatching { Reminders.center(this).cancel(item.id) }
            toast(getString(R.string.toast_canceled))
            refresh()
        }
        return card
    }

    private fun textButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        setTextColor(color(R.color.brand_primary))
        backgroundTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        stateListAnimator = null
        minWidth = dp(64)
        minimumWidth = dp(64)
        setPadding(dp(10), 0, dp(10), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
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

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(bg: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * resources.displayMetrics.density
        setColor(bg)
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
