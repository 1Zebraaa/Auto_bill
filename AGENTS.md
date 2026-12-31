# AGENTS.md — Auto_Bill 工程维护与排错手册

> 本文档面向后续接手维护、调试真实通知格式、修 Bug 或迭代 V0.2（长截图多行对账）的开发者与 AI Agent（PC 端与移动端均适用）。

## 1. 项目定位与硬性红线

- **包名**：`com.autobill.app`（`minSdk = 29`，`compileSdk = 35`，`targetSdk = 35`，`arm64-v8a`）
- **核心产品原则（不可违背）**：
  1. **先持久化保存，再发提醒**；划掉提醒、点「之后再说」、或提醒权限被关都不能丢待办记录。
  2. **绝不覆盖用户已经手填的 `purpose`**；OCR 补全已有记录时，仅在原 `purpose` 为空时才允许按商品说明预填或由用户点选候选胶囊。
  3. **金额全程使用整数分（`amountCents: Long`）**，严禁使用 `Float`/`Double` 存储或汇总金额。
  4. **零风控 / 零联网红线**：
     - 严禁加入 `INTERNET`、`ACCESS_NETWORK_STATE`、`READ_SMS` 权限（`AndroidManifest.xml` 已用 `tools:node="remove"` 强删 ML Kit 传递网络权限，改完后务必用 `aapt2 dump permissions` 复验）。
     - 严禁引入 Root、Shizuku 注入、无障碍点击微信/支付宝、全相册读写或后台录屏。
     - 严禁保存用户分享的截图原件到磁盘，严禁向 `logcat` 打印原始通知正文或 OCR 识别原文；全量原始通知采集日志仅允许保存在应用私有目录（`filesDir/logs/raw_notifications.jsonl`），由用户在设置页主动控制开关、SAF 导出与一键清空。
  5. **统计口径硬约束**：只有 `direction == EXPENSE && status in {PENDING, COMPLETED}` 计入支出合计；`CANDIDATE`、`IGNORED`、`INCOME`、`REFUND` 均不得混入支出合计；界面总支出与 CSV 导出合计必须共用 `computeSummary(records)` 保持 100% 一致。
  6. **美术风格红线**：界面沿用「存根（Cungen）」设计语言（`CungenTheme` 暖棕渐变页头 + 圆角纸面抽屉 + `TicketStubCard` 左右主副联与上下半圆撕口虚线 + `StubProgressTicket` + `CungenFloatingBottomBar` 液态玻璃胶囊底栏 + 分组白卡设置页），新增页面必须复用 `ui/components/CungenComponents.kt`。

## 2. 目录与模块职责地图

```text
Auto_Bill/
├── README.md                                   # 项目说明、使用与构建指南
├── AGENTS.md                                   # 本维护手册
├── build.gradle.kts / settings.gradle.kts      # AGP 8.7.3 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28
├── gradle.properties / gradlew / gradlew.bat   # Gradle 8.10.2 Wrapper
└── app/src/
    ├── main/AndroidManifest.xml                # 权限白名单、SEND 分享入口、通知监听服务、快捷弹窗与广播接收器
    ├── main/java/com/autobill/app/
    │   ├── AutoBillApp.kt                      # Application + AppContainer 手动依赖注入容器
    │   ├── MainActivity.kt                     # Edge-to-edge 入口、分享 Intent 与通知跳转分发
    │   ├── data/
    │   │   ├── BillModels.kt                   # 枚举（WECHAT/ALIPAY/CMB/MANUAL）、BillRecordEntity、computeSummary、整数分换算
    │   │   ├── BillDao.kt                      # Room DAO（索引、时间窗与跨渠道查重）
    │   │   ├── AutoBillDatabase.kt             # Room DB v1（变更表结构必须写 Migration）
    │   │   ├── BillRepository.kt               # 事务入库、同渠道与跨渠道去重、RemoteInput 写用途、OCR 合并冲突保护
    │   │   ├── AppPreferences.kt               # SharedPreferences + StateFlow（每日汇总、自动弹窗延迟、全量日志开关）
    │   │   ├── RawNotificationLogger.kt        # 本机私有 JSONL 全量通知采集日志（8 MB 自动滚动、SAF 导出、一键清空）
    │   │   └── ListenerStatusStore.kt          # 监听连接状态 + 内存脱敏诊断（最近 20 条，不落盘）
    │   ├── notification/
    │   │   ├── PaymentNotificationParser.kt    # 纯 Kotlin：中/英文微信、支付宝、招行 95555 短信/App 解析与误报过滤
    │   │   ├── PaymentNotificationListenerService.kt # 系统通知监听服务 + 全量 JSONL 采集 + 断线 requestRebind
    │   │   ├── BillAlertNotifier.kt            # 通知渠道、RemoteInput 记用途、自动弹窗调度、simulateWeChatPayment
    │   │   ├── QuickReplyReceiver.kt           # 处理 RemoteInput 回复与「之后再说」
    │   │   └── BootReceiver.kt                 # 开机重排 DailySummaryWorker
    │   ├── ocr/
    │   │   ├── OcrModels.kt                    # ParsedReceipt（含 itemSummary/suggestedNotes）、OcrMatchResult
    │   │   ├── BitmapTileOcrEngine.kt          # 内存解码、长图切片防 OOM、ML Kit 中文离线识别、即时回收
    │   │   ├── ReceiptOcrParser.kt             # 纯 Kotlin：微信/支付宝/招行卡片单笔详情、商品说明与候选摘要、日报汇总拦截
    │   │   └── ReceiptMatcher.kt               # 纯 Kotlin：单号优先 -> 时间金额窗 -> 多笔手选/冲突检测
    │   ├── worker/DailySummaryWorker.kt        # 本地时区昨日汇总定时任务（自调度）
    │   ├── export/CsvExporter.kt               # UTF-8-SIG RFC-4180 CSV 导出
    │   └── ui/
    │       ├── QuickPromptActivity.kt          # 半屏透明存根快捷记用途弹窗（含内嵌选图离线 OCR 与保存秒退）
    │       ├── AutoBillViewModel.kt            # 全站状态、筛选、OCR 队列、编辑、导出与模拟自测
    │       ├── theme/CungenTheme.kt            # 浅/深色存根色板与 tone() 辅助
    │       ├── components/CungenComponents.kt  # 票根卡、撕口进度票条、拆分大小字金额、液态玻璃底栏、分组设置卡
    │       ├── components/BillControls.kt      # 共用筛选胶囊、空态与表单控件
    │       ├── components/RecordEditorSheet.kt # 手动记账 / 编辑详情 / 表单内一键选图 OCR 回填 / 冲突裁决 / 退款关联
    │       └── screens/
    │           ├── PendingScreen.kt            # 待办主页（暖棕渐变顶栏 + 行内快速补用途 + 一键识图补全直达）
    │           ├── LedgerScreen.kt             # 账单表格汇总与筛选页
    │           ├── ImportScreen.kt             # 截图分享 / 零权限选图 OCR 预览与匹配确认页
    │           └── SettingsScreen.kt           # 导出、每日汇总、自动弹窗、自测、诊断与隐私页
    └── test/java/com/autobill/app/
        ├── notification/PaymentNotificationParserTest.kt
        └── ocr/ReceiptOcrAndMatcherTest.kt
```

## 3. 构建、测试与校验命令

在根目录配置 `local.properties`（`sdk.dir=<Android SDK 路径>`），确保 `JAVA_HOME` 指向 JDK 17：

```bash
./gradlew testDebugUnitTest assembleDebug --no-daemon

# 权限红线审计（必须不含 INTERNET / ACCESS_NETWORK_STATE / READ_SMS）
aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk
```

- 若在移动端容器环境维护但缺少 JDK/Android SDK/ARM64 `aapt2`，优先完成代码改动与单元测试编写，待连 PC 环境统一构建打包。
- 在小米 HyperOS 上安装调试包若遇 `INSTALL_FAILED_USER_RESTRICTED`，属系统安全限制，将 APK 推送至下载目录由用户在系统安装界面手动确认即可，严禁尝试绕过系统安全检查。

## 4. 常见排错手册

### 4.1 真实付款后未弹出暂存提醒或快捷弹窗？

按以下顺序排查：
1. 打开 App「设置 › 监听诊断」展开最近 20 条脱敏记录，并核对顶部「通知监听状态」：
   - **完全没有新事件**：
     - 检查系统「通知使用权」是否勾选 `Auto_Bill`；
     - 检查 HyperOS 是否杀后台（自启动 + 省电无限制 + 锁后台）；
     - 确认支付 App 或短信当时是否真的发出了系统状态栏通知，且未被锁屏隐藏正文。
   - **有 `SKIPPED / NO_PAYMENT_MATCH`**：
     - 说明系统送达了通知，但文案未被 `PaymentNotificationParser.kt` 匹配。
     - **正确修法**：收集脱敏后的标题/正文模板，先在 `PaymentNotificationParserTest.kt` 补一条正例和一条普通聊天/预授权反例，再更新 `PaymentNotificationParser.kt`，严禁放宽包名与微信/招行发件人白名单。
   - **有 `DUPLICATE`**：
     - 检查同渠道去重哈希（`notifKey|postTimeMillis|channel|direction|amountCents`）或 `BillRepository.recordFromNotification` 的跨渠道 ±2 分钟绑卡去重逻辑。
   - **有 `SAVED` 但没看到顶部横幅或自动弹窗**：
     - 记录已安全落盘（见「待办」页）；
     - 横幅未弹出：进入「设置 › 悬浮通知渠道设置」，确认 `bill_capture_alerts` 已开启 **悬浮通知**（HyperOS 对新装 App 默认关闭悬浮通知）；
     - 自动弹窗未拉起：查看诊断事件：
       - `POPUP_SKIPPED_LOCKED`：当时处于息屏或锁屏，属正常保护；
       - `POPUP_NEEDS_OVERLAY`：未授予 `SYSTEM_ALERT_WINDOW`（显示在其他应用上层）。在 Android 14–16 上即使开启了小米「后台弹出界面」（`MIUIOP 10021`），AOSP `ActivityTaskManager` 仍会在未授 `SYSTEM_ALERT_WINDOW` 时静默拦截（`BAL_BLOCK, result code=102`），需在「设置 › 显示在其他应用上层（后台弹窗必需）」中开启；
       - `POPUP_BLOCKED`：检查 HyperOS「其他权限 › 后台弹出界面」是否关闭。

### 4.2 截图 OCR 识别偏差怎么修？

- 所有解析规则集中在纯 Kotlin 文件 `ocr/ReceiptOcrParser.kt`，与 Android/ML Kit 完全解耦。
- 拿到脱敏截图文本行样本后，先在 `ReceiptOcrAndMatcherTest.kt` 补单测，再调整 `ReceiptOcrParser.kt` 的字段标签、时间格式、商户清洗或 `suggestedNotes` 过滤词，跑通 `testDebugUnitTest` 回归全部旧样本。
- 超长截图若遇清晰度不足或内存压力，调整 `BitmapTileOcrEngine.kt` 中的 `1440` 宽度上限、`TILE_HEIGHT = 2400`、`OVERLAP = 300`。

## 5. 版本状态与后续路线

- **已验证的通知样本模式**：
  - 微信（`com.tencent.mm`）：标题 `微信支付`，正文 `已支付¥2.50`；
  - 支付宝（`com.eg.android.AlipayGphone`）：标题 `交易提醒`，正文 `你有一笔0.01元的支出...`；
  - 招商银行（`com.android.mms` `95555`/`招商银行` 与 `cmb.pb`）：正式扣款/支出/入账/退款短信与 HyperOS 智能卡片通知（过滤预授权冻结与验证码，跨渠道 ±2 分钟防绑卡重记）。
- **V0.1.4 已完成**：本机全量通知 JSONL 采集日志（默认开启采样调优、过滤常驻与进度条噪音、记录 `locale` 与 `parserOutcome`、8 MB 自动滚动、SAF 一键导出与二次确认清空）、微信/支付宝/招行中英文双语通知识别与英文账单详情 OCR 解析、先存后提醒、半屏存根快捷弹窗、通知栏 `RemoteInput` 回复、全入口一键选图离线 OCR 自动回填、交易单号/时间窗/跨渠道去重与冲突保护、仅汇总日报拦截、存根风格浅/深色 UI、次日定时汇总、标准 CSV 导出。
- **V0.2 计划**：多行账单长截图批量拆单对账与逐行确认 UI（`BitmapTileOcrEngine` 已内置纵向分块与重叠去重基础能力）。
