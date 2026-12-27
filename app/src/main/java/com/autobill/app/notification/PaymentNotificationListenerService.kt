package com.autobill.app.notification

import android.app.Notification
import android.content.ComponentName
import android.database.sqlite.SQLiteException
import android.os.BadParcelableException
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.autobill.app.AutoBillApp
import com.autobill.app.data.DiagnosticEvent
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
        if (source != PaymentNotificationParser.WECHAT_PACKAGE &&
            source != PaymentNotificationParser.ALIPAY_PACKAGE &&
            source != PaymentNotificationParser.CMB_PACKAGE &&
            source != PaymentNotificationParser.SMS_PACKAGE
        ) return

        val notification = sbn.notification
        val channelId = notification.channelId
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        scope.launch {
            val input = try {
                val extras = notification.extras
                RawNotificationInput(
                    packageName = source,
                    title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                    text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                    bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                    textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                        ?.map { it.toString() }.orEmpty(),
                    postTimeMillis = sbn.postTime,
                    notificationKey = sbn.key
                )
            } catch (error: BadParcelableException) {
                report(source, channelId, "INVALID_EXTRAS", error.javaClass.simpleName)
                return@launch
            }
            if (source == PaymentNotificationParser.SMS_PACKAGE &&
                !PaymentNotificationParser.isCmbSmsCandidate(input)
            ) return@launch
            val event = PaymentNotificationParser.parse(input)
            if (event == null) {
                report(source, channelId, "SKIPPED", "NO_PAYMENT_MATCH")
                return@launch
            }
            val record = try {
                container.repository.recordFromNotification(event, input.postTimeMillis, input.notificationKey)
            } catch (error: SQLiteException) {
                report(source, channelId, "DATABASE_ERROR", error.javaClass.simpleName)
                return@launch
            }
            if (record == null) {
                report(source, channelId, "DUPLICATE", event.rawPatternTag)
                return@launch
            }
            report(source, channelId, "SAVED", event.rawPatternTag)
            container.alertNotifier.postCaptureAlert(record)
            val settings = container.preferences.state.value
            if (settings.autoPopupEnabled) {
                container.alertNotifier.schedulePopup(record.id, settings.autoPopupDelaySeconds)
            }
        }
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
