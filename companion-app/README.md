# 通知提醒中心（伴生模块 P3 · 独立运行版）

Android 课程设计主课题「C3 本地智能语音助手 HardlySeek」的伴生模块。把一条提醒保存在本机 SQLite，通过 AlarmManager 精确调度，到点弹出通知，并在通知上提供「10 分钟后再提醒」「知道了」两个操作。可独立安装运行，也可与主 App 的 reminder 包保持同一套核心实现。

## 功能
- 新建提醒：内容、日期、时间、重复规则（一次 / 每天 / 每周）
- 待触发列表：改时间、取消
- 到点通知：高优先级渠道，「10 分钟后再提醒」「知道了」
- 重复规则：按日历计算下一次时间，不因夏令时漂移
- 重启 / 覆盖安装后由 BootReceiver 重排未触发提醒
- 无通知权限时仍正常保存与流转状态，界面提示去开启
- 「1 分钟后测试提醒」便于快速验证通知与按钮

## 环境与构建
- Android Studio 打开本目录（`companion-app`），或命令行：
  ```bash
  ./gradlew :app:assembleDebug
  ```
- JDK 24、Gradle 9.5.0、AGP 9.3.0、compileSdk / targetSdk 37、minSdk 28
- 生成文件：`app/build/outputs/apk/debug/app-debug.apk`
- 单元测试：`./gradlew :app:testDebugUnitTest`（23 条，覆盖重复规则、编解码与状态机）
- 需要本机安装 Android SDK Platform 37，或在 Android Studio 中按提示安装；`ANDROID_HOME` 可替代 `local.properties`

## 代码结构
```
app/src/main/java/com/example/remindercenter/
├── App.kt                    # 启动时安装提醒模块
├── MainActivity.kt           # 独立版管理界面
├── bus/                      # 进程内事件总线
├── data/                     # 轻量 JSON 与数据分区
└── reminder/                 # 伴生模块核心（10 个文件）
    ├── Reminder.kt           # 数据模型（状态 / 重复 / 通知方式）
    ├── ReminderPort.kt       # 对外六个动作接口
    ├── ReminderCenter.kt     # 状态机与调度中心
    ├── ReminderRepository.kt # 存储抽象
    ├── ReminderDb.kt         # SQLite 实现（assistant_reminder_local.db）
    ├── ReminderAlarm.kt      # 精确闹钟、通知渠道、通知与广播
    ├── ReminderRepeat.kt     # 重复规则下一次时间（按日历）
    ├── ReminderCodec.kt      # 旧 SharedPreferences 数据编解码
    ├── ReminderEvents.kt     # ReminderFired 事件
    └── Reminders.kt          # 安装 / 单例门面
```

## 说明
- 独立版不联网、无账号体系，数据库名 `assistant_reminder_local.db`，表结构与主 App 完整版一致。
- 在完整版主 App 中，同一套 `reminder` 代码由 `Reminders.center(context)` 提供给 `ScheduleSupply` 与界面层，共用按账号分库的 `assistant_reminder_账号.db`。
