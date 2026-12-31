# Auto_Bill — 零风控日常支付捕捉与离线识图记账

`Auto_Bill`（包名 `com.autobill.app`）是一款离线、零风控的 Android 伴生记账工具，界面视觉沿用「存根（Cungen）」的纸质票根、半圆撕口、虚线撕痕与液态玻璃底栏风格。

它专注解决日常消费最容易断掉的一环：**付款当下先落盘、弹出半屏存根票根、3 秒把“这笔钱到底花在哪”记下来**；不方便手打时可直接提交订单/账单截图，由本机离线 OCR 自动补全商户、商品说明、交易时间与单号；月底再导出标准 CSV 配合官方账单做全量对账。

## 核心能力（v0.1.4）

1. **零风控中/英文双语通知捕捉（先存后提醒，划掉不丢）**
   - 通过 Android 标准 `NotificationListenerService` 监听白名单来源：**微信（`com.tencent.mm`）、支付宝（`com.eg.android.AlipayGphone`）、招商银行 App（`cmb.pb`）以及系统短信（`com.android.mms`）中发件人/标题为 `95555` / `招商银行` / `China Merchants Bank` / `CMB` 的正式动账通知**，不申请 `READ_SMS` 权限。
   - **中/英文双语系统界面兼容**：手机切换为英文界面时，自动识别 `WeChat Pay` / `Weixin Pay` / `Alipay` / `China Merchants Bank` 的英文支付、收款与退款通知（如 `Paid ¥2.50`、`You paid CNY 18.50`、`Payment successful`、`Refunded`），同样严格拦截普通聊天、预授权冻结（`Pre-auth` / `Frozen`）、验证码（`OTP` / `Verification code`）、日报/周报汇总与营销推广。
   - **跨渠道绑卡去重**：银行动账与微信/支付宝同金额同方向近时（±2 分钟）同时到达时自动去重，避免绑卡消费重复记两笔。
   - **先写入本机 Room 数据库，提交成功后再发高优先级横幅提醒**；划掉提醒、点击「之后再说」或提醒权限关闭时，待办记录均不会丢失。

2. **付款后半屏存根快捷弹窗 + 通知栏 `RemoteInput` 双链路**
   - 亮屏解锁状态下抓到付款，按设置的延迟（默认 **延迟 2 秒**，支持 `立即 / 延迟 2 秒 / 延迟 4 秒` 或关闭）从底部弹出半透明存根票根弹窗（`QuickPromptActivity`，不留最近任务残影）：
     - 自动聚焦「花在哪了？」并拉起输入法，按回车或点保存立刻落盘并**自动退出回到原应用**；
     - 附带最近 4 个常用手填用途 1 键快捷胶囊；
     - 支持直接点 **`识图补全`** 选图离线 OCR 回填当前交易，或点 `之后再说` / `误报`；息屏与锁屏时自动跳过不强弹。
   - 同时保留高优先级悬浮横幅兜底，支持通知栏内 **`记用途`（`RemoteInput` 直接回复）**、**`现在截图`** 与 **`之后再说`**。

3. **全入口「针对本单」离线中文 OCR 自动补全**
   - 内置离线 `ML Kit Chinese Text Recognition v2`，支持超长截图自动纵向分块防 OOM；**绝不保存截图原件到磁盘，绝不向 `logcat` 输出原文**，使用系统 `PickVisualMedia` 无需全相册权限。
   - **三处入口全打通**：
     - **付款快捷弹窗**：点 **`识图补全`**，识出商户、商品说明、交易时间、交易单号后直接预填进本笔弹窗；
     - **待办卡片**：点 **`识图补全`** 一键打开该单详情并自动拉起选图，识别完直接回填当前表单；
     - **账单详情 / 新建表单 & 通用导入页**：顶部提供 **`提交截图 · 离线 OCR 自动补全本单`**，并支持从系统相册通过「分享」发给 `Auto_Bill`；
   - 智能保护规则：用途为空时按识别出的商品说明预填并提供候选胶囊供一键点选；**绝不覆盖用户已经手填过的用途**；金额冲突时保留原金额并提示手动选择；仅含汇总数字的日报卡只核对合计，绝不伪造单笔交易。

4. **本机全量通知采集日志（采样调优模式）**
   - 「设置 › 全量采集日志（采样调优）」提供开关（默认开启，可随时关闭或一键清空）：将手机上全部非持续/非进度条通知记录为本机私有 `JSONL`（含包名、渠道、语言 `locale`、完整标题/正文/折行字段及 `parserOutcome` 解析结果），超过 `8 MB` 自动滚动裁剪。
   - 通过系统 SAF 一键导出 `auto_bill_raw_log_YYYYMMDD_HHmm.jsonl`，便于线下筛选真实账单特征、持续补全解析规则；全程零联网权限、不写入 `logcat`。

5. **存根风格界面、表格汇总、定时提醒与标准 CSV 导出**
   - 4 个主页面：`待办`（暖棕渐变页头 + 进度票条 + 行内 1 秒补用途）、`账单`（按日/昨/月/全量与渠道/状态/关键词筛选，严格隔离退款/收入/待确认/已忽略）、`导入`、`设置`；同时支持中/英文账单详情截图离线 OCR 识别。
   - 支持配置次日汇总提醒（默认 `10:00`，按设备本地时区统计昨日区间）。
   - 支持通过系统 SAF 导出 **UTF-8 with BOM (RFC-4180)** 标准 CSV，导出支出合计与界面合计严格一致。

## 隐私与权限边界

最终 APK 权限清单（通过 `aapt2 dump permissions` 校验）：
- **零联网权限**：显式通过 `tools:node="remove"` 移除 `INTERNET` 与 `ACCESS_NETWORK_STATE`，100% 本机离线运行。
- **零侵入权限**：不申请 `READ_SMS`、Root、Shizuku、无障碍服务、全相册读写或后台录屏。
- 仅使用：
  - `POST_NOTIFICATIONS`：推送暂存提醒与次日汇总；
  - `RECEIVE_BOOT_COMPLETED`：开机重新调度次日汇总；
  - `SYSTEM_ALERT_WINDOW`：仅用于获得 Android 10–16 官方后台启动 Activity（BAL）豁免以拉起快捷票根弹窗，不绘制常驻悬浮球；
  - `BIND_NOTIFICATION_LISTENER_SERVICE`：由用户在系统界面手动授予的通知使用权。

## 首次使用与小米 HyperOS 配置清单

1. 安装编译生成的 `arm64-v8a` APK（同签名直接覆盖升级，保留全部本机账单数据）。
2. 打开 App，在「设置 › 通知与采集」完成授权：
   - **通知使用权**：系统设置中勾选 `Auto_Bill`；
   - **记账提醒 & 悬浮通知渠道设置**：允许通知，并在 `账单暂存提醒` 渠道中打开 **悬浮通知** 与振动；
   - **显示在其他应用上层（后台弹窗必需）**：Android 10–16 后台自动拉起快捷票根需开启此项；
   - **HyperOS 后台运行**：开启应用 **自启动**、**其他权限 › 后台弹出界面**、省电策略设 **无限制**，并确保支付 App 与短信通知允许显示正文。
3. **30 秒自测**：在「设置」点击 **`3 秒后台模拟付款 ¥2.50`** 后立刻按 Home 切回桌面，3 秒后验证顶部横幅与半屏存根快捷弹窗是否正常弹出并可保存秒退回桌面。

## 导出 CSV 字段契约

UTF-8-SIG 编码，固定表头：

```text
uuid,date,time,time_source,channel,direction,amount_yuan,amount_cents,currency,merchant,purpose,status,platform_txn_id,ocr_conflict,source_flags,notification_posted_at,updated_at
```

- 计入支出口径：`direction == EXPENSE` 且 `status in {PENDING, COMPLETED}`。
- `CANDIDATE`、`IGNORED`、`INCOME`、`REFUND` 均单独保留，不计入支出合计。

## 本地开发与构建

环境要求：JDK 17、Android SDK（API 35 + Build-Tools 35.0.0）、Gradle 8.10.2（工程自带 Wrapper）。

在项目根目录创建 `local.properties` 指向你的 Android SDK：

```properties
sdk.dir=<path-to-android-sdk>
```

运行单元测试与调试包编译：

```bash
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

权限红线复验（确认结果中不含 `INTERNET`、`ACCESS_NETWORK_STATE`、`READ_SMS`）：

```bash
aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk
```

> 详细架构地图、不变量与排错指引见 [`AGENTS.md`](AGENTS.md)。
