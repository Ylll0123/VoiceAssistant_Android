# 通知提醒中心（伴生模块 P3 · 独立运行版）

Android 课程设计主课题「C3 本地智能语音助手 HardlySeek」的伴生模块。把一条提醒保存在本机 SQLite，通过 AlarmManager 精确调度，到点**只震动**并弹出通知，并在通知上提供「10 分钟后再提醒」「知道了」两个操作。可独立安装运行，也可与主 App 的 reminder 包保持同一套核心实现。

版本 1.1（versionCode 2），启动图标为橙色铃铛，与主程序 HardlySeek 区分。

## 功能
- **新建提醒**：内容、日期、时间、重复规则（一次 / 每天 / 每周）
- **快捷时间**：一键选「5 分钟后 / 30 分钟后 / 1 小时后 / 明早 8:00」
- **待触发列表**：每条显示内容、时间、重复规则，以及**每秒刷新的倒计时**（还有 X 分 YY 秒）
- **编辑 / 改时间 / 取消**：编辑弹窗可改内容和重复规则（不动闹钟）；改时间先撤旧闹钟再按新时间重排；取消标记为已取消并撤闹钟与通知
- **最近完成**：列出已触发 / 已完成 / 已取消的最近 5 条，取消或完成不会「凭空消失」；右上角「清空记录」可一键清掉历史（不动待触发）
- **到点通知（仅震动）**：高优先级渠道，只震动不响铃；通知上「10 分钟后再提醒」后提醒回到待触发列表并后移 10 分钟、重新排闹钟，并给界面发事件立刻刷新（提示「已推迟 10 分钟，HH:mm 再提醒」）
- **知道了**：标记为已完成并撤掉闹钟与通知，历史里显示「已完成」
- **重复规则**：按日历计算下一次时间，不因夏令时漂移
- **重启 / 覆盖安装恢复**：BootReceiver 重排未触发提醒
- **无通知权限降级**：仍可正常创建、流转状态，顶部提示条引导开启
- **「1 分钟后测试提醒」**：快速验证震动通知与两个按钮
- **状态栏适配**：edge-to-edge 下按系统栏 / 刘海 / 软键盘高度留白，标题不与状态栏时间重叠

## 环境与构建
- Android Studio 打开本目录（`companion-app`），或命令行：
  ```bash
  ./gradlew :app:assembleDebug
  ```
- JDK 24、Gradle 9.5.0、AGP 9.3.0、compileSdk / targetSdk 37、minSdk 28
- 生成文件：`app/build/outputs/apk/debug/app-debug.apk`
- 单元测试：`./gradlew :app:testDebugUnitTest`（34 条，覆盖重复规则、编解码、状态机、倒计时文案）
- 需要本机安装 Android SDK Platform 37，或在 Android Studio 中按提示安装；`ANDROID_HOME` 可替代 `local.properties`

## 代码结构
```
app/src/main/java/com/example/remindercenter/
├── App.kt                    # 启动时安装提醒模块
├── MainActivity.kt           # 独立版管理界面（edge-to-edge 适配、倒计时、编辑弹窗、最近完成）
├── bus/                      # 进程内事件总线
├── data/                     # 轻量 JSON 与数据分区
└── reminder/                 # 伴生模块核心（11 个文件）
    ├── Reminder.kt           # 数据模型（状态：待触发/已触发/已完成/已取消；重复；通知方式）
    ├── ReminderPort.kt       # 对外七个动作接口
    ├── ReminderCenter.kt     # 状态机与调度中心（含 complete / history）
    ├── ReminderRepository.kt # 存储抽象
    ├── ReminderDb.kt         # SQLite 实现（assistant_reminder_local.db）
    ├── ReminderAlarm.kt      # 精确闹钟、仅震动通知渠道、通知与广播
    ├── ReminderRepeat.kt     # 重复规则下一次时间（按日历）
    ├── ReminderCodec.kt      # 旧 SharedPreferences 数据编解码
    ├── ReminderEvents.kt     # ReminderFired / ReminderChanged 事件
    ├── Countdown.kt          # 「还有多久」纯函数文案
    └── Reminders.kt          # 安装 / 单例门面
```

## 说明
- 独立版不联网、无账号体系，数据库名 `assistant_reminder_local.db`，表结构与主 App 完整版一致。
- 在完整版主 App 中，同一套 `reminder` 代码由 `Reminders.center(context)` 提供给 `ScheduleSupply` 与界面层，共用按账号分库的 `assistant_reminder_账号.db`。
- 通知渠道 id 为 `reminder_vibrate`（旧渠道 `reminder` 会在启动时删除），设置为静音 + 自定义震动节奏，通知权限与震动权限见 AndroidManifest。
