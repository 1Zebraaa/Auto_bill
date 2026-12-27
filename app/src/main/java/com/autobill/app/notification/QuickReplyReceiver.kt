package com.autobill.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import androidx.core.app.RemoteInput
import com.autobill.app.AutoBillApp
import com.autobill.app.data.DiagnosticEvent
import com.autobill.app.notification.BillAlertNotifier.Companion.ACTION_DEFER
import com.autobill.app.notification.BillAlertNotifier.Companion.ACTION_QUICK_REPLY
import com.autobill.app.notification.BillAlertNotifier.Companion.EXTRA_OPEN_RECORD_ID
import com.autobill.app.notification.BillAlertNotifier.Companion.KEY_PURPOSE_REPLY
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class QuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as AutoBillApp).container
        val id = intent.getLongExtra(EXTRA_OPEN_RECORD_ID, 0)
        when (intent.action) {
            ACTION_DEFER -> container.alertNotifier.cancelCaptureAlert(id)
            ACTION_QUICK_REPLY -> {
                val purpose = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_PURPOSE_REPLY)?.toString()?.trim().orEmpty()
                if (purpose.isEmpty()) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val record = container.repository.applyQuickReplyPurpose(id, purpose)
                        if (record == null) container.alertNotifier.cancelCaptureAlert(id)
                        else container.alertNotifier.postReplyConfirmation(record)
                    } catch (error: SQLiteException) {
                        container.listenerStatusStore.recordEvent(
                            DiagnosticEvent(
                                System.currentTimeMillis(), context.packageName, BillAlertNotifier.CAPTURE_CHANNEL,
                                "REPLY_SAVE_ERROR", error.javaClass.simpleName
                            )
                        )
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
