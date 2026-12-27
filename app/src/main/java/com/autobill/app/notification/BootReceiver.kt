package com.autobill.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.autobill.app.worker.DailySummaryWorker

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) DailySummaryWorker.schedule(context)
    }
}
