package com.autobill.app.notification

import android.app.Notification
import android.content.ComponentName
import android.database.sqlite.SQLiteException
import android.os.BadParcelableException
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.autobill.app.AutoBillApp
import com.autobill.app.data.DiagnosticEvent
import com.autobill.app.data.RawNotificationRecord
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PaymentNotificationListenerService : NotificationListenerService() {
    private val container get() = (application as AutoBillApp).container
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        container.listenerStatusStore.onConnected()
    }

    override fun onListenerDisconnected() {
        container.listenerStatusStore.onDisconnected()
        try {
            requestRebind(ComponentName(this, PaymentNotificationListenerService::class.java))
        } catch (error: SecurityException) {
            report(packageName, null, "REBIND_DENIED", error.javaClass.simpleName)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = sbn.packageName
        if (source == packageName) return
        val monitored = when (source) {
            PaymentNotificationParser.WECHAT_PACKAGE, PaymentNotificationParser.ALIPAY_PACKAGE,
            PaymentNotificationParser.CMB_PACKAGE, PaymentNotificationParser.SMS_PACKAGE -> true
            else -> false
        }

        val notification = sbn.notification
        val channelId = notification.channelId
        val summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val noiseFlags = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE
        val collect = container.preferences.state.value.rawNotificationLogEnabled &&
            notification.flags and noiseFlags == 0
        if (!collect && (!monitored || summary)) return
        scope.launch {
            try {
                val extras = notification.extras
                val log = collect && extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) <= 0
                if (!log && (!monitored || summary)) return@launch
                val input = RawNotificationInput(
                    packageName = source,
                    title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                    text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                    bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                    textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                        ?.map { it.toString() }.orEmpty(),
                    postTimeMillis = sbn.postTime,
                    notificationKey = sbn.key
                )
                val outcome = when {
                    !monitored -> "UNMONITORED_PKG"
                    summary -> "GROUP_SUMMARY"
                    source == PaymentNotificationParser.SMS_PACKAGE &&
                        !PaymentNotificationParser.isCmbSmsCandidate(input) -> "SMS_NON_CMB"
                    else -> processPayment(input, channelId)
                }
                if (!log) return@launch
                val raw = RawNotificationRecord(
                    tsIso = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                    postTimeMillis = sbn.postTime,
                    pkg = source,
                    channelId = channelId,
                    category = notification.category,
                    flags = notification.flags,
                    isGroupSummary = summary,
                    notifId = sbn.id,
                    tag = sbn.tag,
                    key = sbn.key,
                    locale = Locale.getDefault().toLanguageTag(),
                    title = input.title,
                    titleBig = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString(),
                    text = input.text,
                    bigText = input.bigText,
                    subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
                    summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString(),
                    infoText = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString(),
                    textLines = input.textLines,
                    ticker = notification.tickerText?.toString(),
                    parserOutcome = outcome
                )
                container.rawNotificationLogger.append(raw)
            } catch (error: BadParcelableException) {
                if (monitored && !summary && source != PaymentNotificationParser.SMS_PACKAGE) {
                    report(source, channelId, "INVALID_EXTRAS", error.javaClass.simpleName)
                }
            } catch (error: IOException) {
                report(packageName, null, "RAW_LOG_ERROR", error.javaClass.simpleName)
            }
        }
    }

    private suspend fun processPayment(input: RawNotificationInput, channelId: String?): String {
        val source = input.packageName
        val event = PaymentNotificationParser.parse(input)
        if (event == null) {
            report(source, channelId, "SKIPPED", "NO_PAYMENT_MATCH")
            return "SKIPPED_NO_MATCH"
        }
        val record = try {
            container.repository.recordFromNotification(event, input.postTimeMillis, input.notificationKey)
        } catch (error: SQLiteException) {
            report(source, channelId, "DATABASE_ERROR", error.javaClass.simpleName)
            return "DATABASE_ERROR"
        }
        val detail = "${event.rawPatternTag}:${event.amountCents}"
        if (record == null) {
            report(source, channelId, "DUPLICATE", event.rawPatternTag)
            return "DUPLICATE:$detail"
        }
        report(source, channelId, "SAVED", event.rawPatternTag)
        container.alertNotifier.postCaptureAlert(record)
        val settings = container.preferences.state.value
        if (settings.autoPopupEnabled) {
            container.alertNotifier.schedulePopup(record.id, settings.autoPopupDelaySeconds)
        }
        return "SAVED:$detail"
    }

    private fun report(source: String, channelId: String?, outcome: String, detail: String) {
        container.listenerStatusStore.recordEvent(
            DiagnosticEvent(System.currentTimeMillis(), source, channelId, outcome, detail)
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
