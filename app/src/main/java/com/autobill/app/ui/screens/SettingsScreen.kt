package com.autobill.app.ui.screens

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autobill.app.data.computeSummary
import com.autobill.app.data.formatYuan
import com.autobill.app.notification.BillAlertNotifier
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.Period
import com.autobill.app.ui.components.Choices
import com.autobill.app.ui.components.CungenSettingsGroup
import com.autobill.app.ui.components.Hint
import com.autobill.app.ui.components.PageTitle
import com.autobill.app.ui.components.SettingsRow
import com.autobill.app.ui.stamp
import java.util.Locale

@Composable
fun SettingsScreen(
    model: AutoBillViewModel, export: () -> Unit, exportRawLog: () -> Unit,
    openListener: () -> Unit, notify: () -> Unit
) {
    val context = LocalContext.current
    val settings by model.settings.collectAsStateWithLifecycle()
    val rawStats by model.rawLogStats.collectAsStateWithLifecycle()
    val listener by model.listener.collectAsStateWithLifecycle()
    val enabled = settings.dailySummaryEnabled
    val hour = settings.dailySummaryHour
    val minute = settings.dailySummaryMinute
    val stats = remember(model.ledger) { computeSummary(model.ledger) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        PageTitle("设置")
        CungenSettingsGroup("通知与采集") {
            SettingsRow(
                Icons.Outlined.Notifications, "通知使用权", "支持中/英文微信、支付宝及招行（95555 短信 / 招行 App）",
                when {
                    !model.listenerEnabled -> "未授权"
                    listener.connected -> "已连接"
                    else -> "等待连接"
                }, onClick = openListener
            )
            SettingsRow(
                Icons.Outlined.NotificationsActive, "记账提醒", "在通知栏直接回复用途",
                if (model.notificationsEnabled) "已开启" else "去开启", onClick = notify
            )
            SettingsRow(
                Icons.Outlined.CreditCard, "付款后自动弹出记账", "半屏存根票根，填完用途自动退回原应用",
                divider = !settings.autoPopupEnabled,
                trailing = {
                    Switch(settings.autoPopupEnabled, onCheckedChange = {
                        model.updateAutoPopup(it, settings.autoPopupDelaySeconds)
                    })
                }
            )
            if (settings.autoPopupEnabled) {
                Column(Modifier.padding(start = 50.dp, end = 16.dp, bottom = 14.dp)) {
                    Choices(listOf(0, 2, 4), settings.autoPopupDelaySeconds, {
                        if (it == 0) "立即" else "延迟 $it 秒"
                    }) { model.updateAutoPopup(true, it) }
                }
                HorizontalDivider(Modifier.padding(start = 50.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            SettingsRow(
                Icons.Outlined.Vibration, "悬浮通知渠道设置", "检查记账提醒的悬浮通知与振动"
            ) {
                context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, BillAlertNotifier.CAPTURE_CHANNEL)
                })
            }
            SettingsRow(
                Icons.Outlined.Settings, "显示在其他应用上层（后台弹窗必需）",
                "Android 16 后台自动弹出快捷票根需开启此项（仅用于后台拉起弹窗，不显示常驻悬浮球）",
                if (model.overlayEnabled) "已开启" else "去开启"
            ) {
                context.startActivity(Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")
                ))
            }
            SettingsRow(
                Icons.Outlined.Settings, "HyperOS 后台弹出与应用权限", "检查「其他权限 › 后台弹出界面」与自启动"
            ) {
                context.startActivity(Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")
                ))
            }
            SettingsRow(
                Icons.Outlined.PlayCircle, "立即模拟微信支付 ¥2.50",
                "会新增一笔真实待办，测试完可删除"
            ) {
                if (model.notificationsEnabled) model.runSimulatedWeChat(context) else notify()
            }
            SettingsRow(
                Icons.Outlined.Timer, "3 秒后台模拟付款 ¥2.50",
                "点击后切回桌面，新增一笔待办并测试弹窗与横幅", divider = false
            ) {
                if (model.notificationsEnabled) model.runDelayedBackgroundSimulation(context) else notify()
            }
        }
        CungenSettingsGroup("昨日汇总") {
            SettingsRow(
                Icons.Outlined.Today, "每日提醒", "汇总昨日支出和未完善笔数",
                trailing = {
                    Switch(enabled, onCheckedChange = { model.updateDailySummary(it, hour, minute) })
                }
            )
            SettingsRow(
                Icons.Outlined.AccessTime, "提醒时间", "按设备本地时间安排",
                String.format(Locale.CHINA, "%02d:%02d", hour, minute)
            ) {
                TimePickerDialog(context, { _, h, m ->
                    model.updateDailySummary(enabled, h, m)
                }, hour, minute, true).show()
            }
            SettingsRow(Icons.Outlined.NotificationsActive, "立即测试昨日汇总", "发送一条汇总通知", divider = false) {
                if (model.notificationsEnabled) model.triggerYesterdaySummary(context) else notify()
            }
        }
        CungenSettingsGroup("导出与对账") {
            SettingsRow(
                Icons.Outlined.Download, "导出 CSV",
                "账单页当前筛选 · ${model.ledger.size} 笔\n计入支出 ¥${formatYuan(stats.expenseCents)}",
                "UTF-8 BOM", onClick = export
            )
            SettingsRow(
                Icons.Outlined.CalendarMonth, "与存根核对月度支出",
                "查看本月全部账单，按支出合计与存根逐笔核对。CSV 用于手动对账。", divider = false
            ) { model.openLedger(Period.MONTH) }
        }
        CungenSettingsGroup("全量采集日志（采样调优）") {
            SettingsRow(
                Icons.Outlined.Notifications, "记录全部通知到原始日志",
                "记录本机全部非持续通知（含英文界面）为 JSONL，方便后续筛选补全解析规则",
                trailing = {
                    Switch(settings.rawNotificationLogEnabled, onCheckedChange = model::updateRawNotificationLog)
                }
            )
            SettingsRow(
                Icons.Outlined.Download, "导出原始日志 (JSONL)",
                "已采集 ${rawStats.entryCount} 条 · ${Formatter.formatFileSize(context, rawStats.sizeBytes)}\n" +
                    "最近采集 ${rawStats.lastLoggedMillis?.stamp() ?: "暂无"}",
                "JSONL"
            ) {
                if (rawStats.entryCount > 0) exportRawLog()
                else Toast.makeText(context, "当前暂无原始日志", Toast.LENGTH_SHORT).show()
            }
            SettingsRow(
                Icons.Outlined.Delete, "清空原始日志", "仅清空本机采集日志，不影响已记账单", divider = false
            ) { confirmClear = true }
        }
        CungenSettingsGroup("本机与隐私") {
            SettingsRow(
                Icons.Outlined.Checklist, "监听诊断",
                "上次连接 ${listener.lastConnectedMillis?.stamp() ?: "暂无"}\n最近事件 ${listener.lastEventMillis?.stamp() ?: "暂无"}",
                if (expanded) "收起" else "展开"
            ) { expanded = !expanded }
            if (expanded) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Hint("仅显示最近 20 条事件的来源与处理结果")
                    if (listener.recentEvents.isEmpty()) Hint("暂无监听事件")
                    listener.recentEvents.forEach { event ->
                        Column {
                            Text("${event.timestampMillis.stamp()} · ${event.outcome}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Hint("${event.packageName} · ${event.detail}")
                        }
                    }
                }
            }
            SettingsRow(
                Icons.Outlined.Settings, "HyperOS 后台运行",
                "允许应用自启动，省电策略选择无限制。支付应用需允许通知并显示内容。"
            )
            SettingsRow(
                Icons.Outlined.Lock, "仅在本机处理",
                "零联网权限，不上传任何数据。开启全量采集日志时仅保存在本机私有目录，可随时导出调优或一键清空。",
                divider = false
            )
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空全部原始通知日志？") },
            text = { Text("清空后无法恢复，不影响已记账单。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    model.clearRawNotificationLog()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
        )
    }
}
