package com.autobill.app.data

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.autobill.app.notification.PaymentNotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ListenerStatus(
    val connected: Boolean = false,
    val lastConnectedMillis: Long? = null,
    val lastEventMillis: Long? = null,
    val recentEvents: List<DiagnosticEvent> = emptyList()
)

class ListenerStatusStore {
    private val mutableState = MutableStateFlow(ListenerStatus())
    val state = mutableState.asStateFlow()

    fun onConnected() {
        mutableState.update { it.copy(connected = true, lastConnectedMillis = System.currentTimeMillis()) }
    }

    fun onDisconnected() {
        mutableState.update { it.copy(connected = false) }
    }

    fun recordEvent(event: DiagnosticEvent) {
        mutableState.update {
            it.copy(
                lastEventMillis = event.timestampMillis,
                recentEvents = (listOf(event) + it.recentEvents).take(20)
            )
        }
    }
}

fun isNotificationListenerEnabled(context: Context): Boolean {
    val component = ComponentName(context, PaymentNotificationListenerService::class.java)
    val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
}
