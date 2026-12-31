package com.autobill.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.work.ExistingWorkPolicy
import com.autobill.app.data.AppPreferences
import com.autobill.app.data.AutoBillDatabase
import com.autobill.app.data.BillRepository
import com.autobill.app.data.ListenerStatusStore
import com.autobill.app.data.RawNotificationLogger
import com.autobill.app.notification.BillAlertNotifier
import com.autobill.app.worker.DailySummaryWorker

class AutoBillApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.alertNotifier.createChannels()
        DailySummaryWorker.schedule(this, container.preferences.state.value, ExistingWorkPolicy.KEEP)
    }
}

class AppContainer(context: Context) {
    val database = Room.databaseBuilder(context, AutoBillDatabase::class.java, "auto_bill.db").build()
    val repository = BillRepository(database)
    val preferences = AppPreferences(context) { settings ->
        DailySummaryWorker.schedule(context, settings)
    }
    val listenerStatusStore = ListenerStatusStore()
    val rawNotificationLogger = RawNotificationLogger(context)
    val alertNotifier = BillAlertNotifier(context)
}
