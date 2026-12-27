package com.autobill.app.notification

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.autobill.app.AutoBillApp
import com.autobill.app.R
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.BillSummaryStats
import com.autobill.app.data.DiagnosticEvent
import com.autobill.app.data.formatYuan
import com.autobill.app.ui.QuickPromptActivity
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val paymentScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class BillAlertNotifier(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun createChannels() {
        val capture = NotificationChannel(
            CAPTURE_CHANNEL, context.getString(R.string.capture_channel), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.capture_description)
            enableVibration(true)
        }
        val daily = NotificationChannel(
            DAILY_CHANNEL, context.getString(R.string.daily_channel), NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = context.getString(R.string.daily_description) }
        manager.createNotificationChannels(listOf(capture, daily))
    }

    fun postCaptureAlert(record: BillRecordEntity) {
        val input = RemoteInput.Builder(KEY_PURPOSE_REPLY)
            .setLabel(context.getString(R.string.reply_hint))
            .setAllowFreeFormInput(true)
            .build()
        val reply = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_bill, context.getString(R.string.action_reply),
            receiverIntent(record.id, ACTION_QUICK_REPLY)
        ).addRemoteInput(input)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(false)
            .build()
        val notification = builder(CAPTURE_CHANNEL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentTitle(context.getString(R.string.capture_title, record.channelEnum.label, formatYuan(record.amountCents)))
            .setContentText(context.getString(R.string.capture_body))
            .setContentIntent(openApp(record.id))
            .addAction(reply)
            .addAction(0, context.getString(R.string.action_screenshot), openApp(record.id, MODE_SCREENSHOT_GUIDE))
            .addAction(0, context.getString(R.string.action_defer), receiverIntent(record.id, ACTION_DEFER))
            .build()
        post(record.id.toString(), notification)
    }

    fun schedulePopup(recordId: Long, delaySeconds: Int) {
        val container = (context.applicationContext as AutoBillApp).container
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        fun report(outcome: String, detail: String) {
            container.listenerStatusStore.recordEvent(
                DiagnosticEvent(System.currentTimeMillis(), context.packageName, CAPTURE_CHANNEL, outcome, detail)
            )
        }

        fun screenLocked(): Boolean {
            if (power.isInteractive && !keyguard.isKeyguardLocked) return false
            report("POPUP_SKIPPED_LOCKED", "息屏或锁屏")
            return true
        }

        if (screenLocked()) return
        paymentScope.launch {
            delay(delaySeconds * 1_000L)
            if (container.repository.getById(recordId)?.statusEnum != BillStatus.PENDING) return@launch
            withContext(Dispatchers.Main) {
                if (screenLocked()) return@withContext
                val hasOverlay = Settings.canDrawOverlays(context)
                try {
                    context.startActivity(QuickPromptActivity.createIntent(context, recordId))
                    if (hasOverlay) {
                        report("POPUP_LAUNCHED", "已请求打开快捷记账")
                    } else {
                        report("POPUP_NEEDS_OVERLAY", "未开「显示在其他应用上层」，Android 16 后台启动会被系统拦截")
                    }
                } catch (error: SecurityException) {
                    report("POPUP_BLOCKED", error.javaClass.simpleName)
                } catch (error: ActivityNotFoundException) {
                    report("POPUP_BLOCKED", error.javaClass.simpleName)
                }
            }
        }
    }

    fun postReplyConfirmation(record: BillRecordEntity) {
        val confirmation = builder(CAPTURE_CHANNEL)
            .setContentTitle(context.getString(R.string.reply_saved, record.purpose, formatYuan(record.amountCents)))
            .setContentIntent(openApp(record.id))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setTimeoutAfter(4_000)
            .build()
        post(record.id.toString(), confirmation)
    }

    fun cancelCaptureAlert(recordId: Long) {
        manager.cancel(recordId.toString(), NOTIFICATION_ID)
    }

    fun postDailySummary(summary: BillSummaryStats) {
        val notification = builder(DAILY_CHANNEL)
            .setContentTitle(context.getString(R.string.daily_title, formatYuan(summary.expenseCents)))
            .setContentText(context.getString(
                R.string.daily_body, summary.expenseCount, summary.pendingCount, summary.candidateCount
            ))
            .setContentIntent(openApp())
            .build()
        post(DAILY_CHANNEL, notification)
    }

    private fun builder(channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat_bill)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setAutoCancel(true)

    private fun post(tag: String, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        manager.notify(tag, NOTIFICATION_ID, notification)
    }

    private fun openApp(recordId: Long? = null, mode: String? = null): PendingIntent {
        val intent = Intent(context.packageName + ".OPEN_BILL").apply {
            setClassName(context, "com.autobill.app.MainActivity")
            identifier = "$recordId/$mode"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (recordId != null) putExtra(EXTRA_OPEN_RECORD_ID, recordId)
            if (mode != null) putExtra(EXTRA_OPEN_MODE, mode)
        }
        return PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun receiverIntent(recordId: Long, actionName: String): PendingIntent {
        val intent = Intent(context, QuickReplyReceiver::class.java).apply {
            action = actionName
            identifier = recordId.toString()
            putExtra(EXTRA_OPEN_RECORD_ID, recordId)
        }
        val mutability = if (actionName == ACTION_QUICK_REPLY) PendingIntent.FLAG_MUTABLE
            else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutability)
    }

    companion object {
        const val CAPTURE_CHANNEL = "bill_capture_alerts"
        const val DAILY_CHANNEL = "daily_summary"
        const val KEY_PURPOSE_REPLY = "purpose_reply"
        const val EXTRA_OPEN_RECORD_ID = "open_record_id"
        const val EXTRA_OPEN_MODE = "open_mode"
        const val MODE_SCREENSHOT_GUIDE = "screenshot_guide"
        const val ACTION_QUICK_REPLY = "com.autobill.app.QUICK_REPLY"
        const val ACTION_DEFER = "com.autobill.app.DEFER"
        private const val NOTIFICATION_ID = 1
    }
}

suspend fun simulateWeChatPayment(
    context: Context, amountText: String = "2.50",
    triggerAutoPopup: Boolean = true, overrideDelaySeconds: Int? = null
): BillRecordEntity? {
    val container = (context.applicationContext as AutoBillApp).container
    val input = RawNotificationInput(
        packageName = PaymentNotificationParser.WECHAT_PACKAGE,
        title = "微信支付",
        text = "已支付¥$amountText",
        postTimeMillis = System.currentTimeMillis(),
        notificationKey = "simulation-${UUID.randomUUID()}"
    )
    val event = PaymentNotificationParser.parse(input) ?: return null
    val record = container.repository.recordFromNotification(event, input.postTimeMillis, input.notificationKey)
        ?: return null
    container.alertNotifier.postCaptureAlert(record)
    val settings = container.preferences.state.value
    if (triggerAutoPopup && (settings.autoPopupEnabled || overrideDelaySeconds != null)) {
        container.alertNotifier.schedulePopup(record.id, overrideDelaySeconds ?: settings.autoPopupDelaySeconds)
    }
    return record
}
